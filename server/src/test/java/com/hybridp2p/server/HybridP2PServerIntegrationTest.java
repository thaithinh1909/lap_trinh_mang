package com.hybridp2p.server;

import com.google.gson.JsonObject;
import com.hybridp2p.common.PacketType;
import com.hybridp2p.common.ProtocolConstants;
import com.hybridp2p.common.model.AdminLoginResult;
import com.hybridp2p.common.model.AdminOnlineUser;
import com.hybridp2p.common.model.AdminStats;
import com.hybridp2p.common.model.HttpAuthModels.AuthResponse;
import com.hybridp2p.common.model.HttpAuthModels.LoginRequest;
import com.hybridp2p.common.model.HttpAuthModels.RegisterRequest;
import com.hybridp2p.common.model.TcpPacket;
import com.hybridp2p.common.model.UdpSignalPacket;
import com.hybridp2p.common.net.FrameCodec;
import com.hybridp2p.common.rmi.AdminRmiService;
import com.hybridp2p.common.util.GsonUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HybridP2PServerIntegrationTest {

    @Test
    void testAllFourServicesStartAndHandleEndToEndFlow(@TempDir Path tempDataDir) throws Exception {
        HybridP2PServer server = new HybridP2PServer(
                tempDataDir,
                ProtocolConstants.HTTP_PORT,
                ProtocolConstants.TCP_SERVER_PORT,
                ProtocolConstants.UDP_HEARTBEAT_PORT,
                ProtocolConstants.RMI_REGISTRY_PORT,
                ProtocolConstants.RMI_EXPORT_PORT
        );

        server.start();
        try {
            assertTrue(server.isRunning());
            String lanIp = server.getServerLanIp();
            assertNotNull(lanIp);
            assertFalse(lanIp.isBlank());

            // 1. HTTP Health, Register, Login (8080)
            HttpClient http = HttpClient.newHttpClient();
            HttpResponse<String> healthResp = http.send(
                    HttpRequest.newBuilder(URI.create("http://" + lanIp + ":8080/api/health")).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertEquals(200, healthResp.statusCode());
            assertTrue(healthResp.body().contains("HybridP2PServer"));

            HttpResponse<String> regResp = http.send(
                    HttpRequest.newBuilder(URI.create("http://" + lanIp + ":8080/api/register"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(
                                    GsonUtil.toJson(new RegisterRequest("alice", "Alice Nguyen", "pass123"))))
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertEquals(201, regResp.statusCode());

            HttpResponse<String> loginResp = http.send(
                    HttpRequest.newBuilder(URI.create("http://" + lanIp + ":8080/api/login"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(
                                    GsonUtil.toJson(new LoginRequest("alice", "pass123"))))
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertEquals(200, loginResp.statusCode());
            AuthResponse auth = GsonUtil.fromJson(loginResp.body(), AuthResponse.class);
            assertTrue(auth.isSuccess());
            assertNotNull(auth.getSessionToken());

            // 2. TCP Control (8888): Register online, verify token, create group
            try (Socket tcpSocket = new Socket(lanIp, ProtocolConstants.TCP_SERVER_PORT)) {
                DataOutputStream out = new DataOutputStream(new BufferedOutputStream(tcpSocket.getOutputStream()));
                DataInputStream in = new DataInputStream(new BufferedInputStream(tcpSocket.getInputStream()));

                TcpPacket regOnline = TcpPacket.request(PacketType.AUTH_REGISTER_ONLINE);
                regOnline.setSessionToken(auth.getSessionToken());
                JsonObject regData = regOnline.ensureData();
                regData.addProperty("ip", lanIp);
                regData.addProperty("tcpPort", 9001);
                regData.addProperty("udpPort", 51001);
                FrameCodec.sendJsonFrame(out, regOnline);

                TcpPacket regAck = readResponseMatching(in, regOnline.getRequestId());
                assertTrue(regAck.isSuccess());

                TcpPacket verifyReq = TcpPacket.request(PacketType.VERIFY_PEER_TOKEN);
                verifyReq.setSessionToken(auth.getSessionToken());
                verifyReq.ensureData().addProperty("peerUsername", "alice");
                verifyReq.ensureData().addProperty("peerToken", auth.getSessionToken());
                FrameCodec.sendJsonFrame(out, verifyReq);

                TcpPacket verifyAck = readResponseMatching(in, verifyReq.getRequestId());
                assertTrue(verifyAck.isSuccess());
                assertTrue(verifyAck.getData().get("valid").getAsBoolean());

                // 3. UDP Heartbeat (9999)
                try (DatagramSocket udpSock = new DatagramSocket()) {
                    UdpSignalPacket hb = new UdpSignalPacket();
                    hb.setType(UdpSignalPacket.TYPE_HEARTBEAT);
                    hb.setUsername("alice");
                    hb.setSessionToken(auth.getSessionToken());
                    byte[] bytes = GsonUtil.toJson(hb).getBytes(StandardCharsets.UTF_8);
                    udpSock.send(new DatagramPacket(bytes, bytes.length, InetAddress.getByName(lanIp), ProtocolConstants.UDP_HEARTBEAT_PORT));
                }

                // 4. Java RMI (1099 / 1100)
                Registry registry = LocateRegistry.getRegistry(lanIp, ProtocolConstants.RMI_REGISTRY_PORT);
                AdminRmiService rmi = (AdminRmiService) registry.lookup(ProtocolConstants.RMI_SERVICE_NAME);
                assertTrue(rmi.ping());

                AdminLoginResult adminLogin = rmi.login("admin", "admin123");
                assertTrue(adminLogin.isSuccess());
                String adminToken = adminLogin.getToken();

                AdminStats stats = rmi.getStats(adminToken);
                assertEquals(1, stats.getTotalUsers());
                assertEquals(1, stats.getOnlineUsers());

                List<AdminOnlineUser> onlineUsers = rmi.getOnlineUsers(adminToken);
                assertEquals(1, onlineUsers.size());
                assertEquals("alice", onlineUsers.get(0).getUsername());

                assertTrue(rmi.kickUser(adminToken, "alice", "Integration test kick"));
                assertEquals(0, rmi.getOnlineUsers(adminToken).size());
                rmi.logout(adminToken);
            }
        } finally {
            server.stop();
        }
    }

    private TcpPacket readResponseMatching(DataInputStream in, String requestId) throws Exception {
        for (int i = 0; i < 10; i++) {
            FrameCodec.Frame frame = FrameCodec.readFrame(in);
            TcpPacket pkt = FrameCodec.parseJsonPacket(frame);
            if (requestId.equals(pkt.getRequestId())) {
                return pkt;
            }
        }
        fail("Did not receive matching response for requestId " + requestId);
        return null;
    }
}
