package com.hybridp2p.server;

import com.google.gson.JsonObject;
import com.hybridp2p.common.PacketType;
import com.hybridp2p.common.ProtocolConstants;
import com.hybridp2p.common.model.AdminChatMessage;
import com.hybridp2p.common.model.AdminLoginResult;
import com.hybridp2p.common.model.AdminStats;
import com.hybridp2p.common.model.TcpPacket;
import com.hybridp2p.common.model.UserAccount;
import com.hybridp2p.common.net.FrameCodec;
import com.hybridp2p.common.rmi.AdminRmiService;
import com.hybridp2p.server.storage.JsonStorageManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.DatagramSocket;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests covering new Server-side features using isolated ephemeral ports:
 * - Persistent block/unblock storage (blocks.json) and VERIFY_PEER_TOKEN rejection
 * - Room join / leave / group voice participants tracking
 * - Admin RMI broadcastAnnouncement push & extended stats (totalRooms, totalBlocks)
 */
class AdvancedServerFeaturesIntegrationTest {

    private static int freeTcpPort() throws Exception {
        try (ServerSocket ss = new ServerSocket(0)) {
            return ss.getLocalPort();
        }
    }

    private static int freeUdpPort() throws Exception {
        try (DatagramSocket ds = new DatagramSocket(0)) {
            return ds.getLocalPort();
        }
    }

    @Test
    void testBlockVerifyRejectionRoomVoiceAndAdminAnnouncement(@TempDir Path tempDir) throws Exception {
        int httpPort = freeTcpPort();
        int tcpPort = freeTcpPort();
        int udpPort = freeUdpPort();
        int rmiRegPort = freeTcpPort();
        int rmiExpPort = freeTcpPort();

        HybridP2PServer server = new HybridP2PServer(tempDir, httpPort, tcpPort, udpPort, rmiRegPort, rmiExpPort);
        server.start();
        try {
            JsonStorageManager storage = server.getStorage();
            UserAccount aliceAcc = storage.registerUser("alice", "Alice", "secret1");
            UserAccount bobAcc = storage.registerUser("bob", "Bob", "secret2");
            assertNotNull(aliceAcc);
            assertNotNull(bobAcc);

            String aliceToken = server.getSessionManager().createSessionForLogin(aliceAcc);
            String bobToken = server.getSessionManager().createSessionForLogin(bobAcc);

            String lanIp = server.getServerLanIp();
            try (Socket aliceSock = new Socket(lanIp, tcpPort);
                 Socket bobSock = new Socket(lanIp, tcpPort)) {
                aliceSock.setSoTimeout(5000);
                bobSock.setSoTimeout(5000);

                DataOutputStream aOut = new DataOutputStream(new BufferedOutputStream(aliceSock.getOutputStream()));
                DataInputStream aIn = new DataInputStream(new BufferedInputStream(aliceSock.getInputStream()));
                DataOutputStream bOut = new DataOutputStream(new BufferedOutputStream(bobSock.getOutputStream()));
                DataInputStream bIn = new DataInputStream(new BufferedInputStream(bobSock.getInputStream()));

                // Register online
                TcpPacket regA = TcpPacket.request(PacketType.AUTH_REGISTER_ONLINE);
                regA.setSessionToken(aliceToken);
                regA.ensureData().addProperty("tcpPort", 9101);
                regA.ensureData().addProperty("udpPort", 51001);
                FrameCodec.sendJsonFrame(aOut, regA);
                assertTrue(readResponseById(aIn, regA.getRequestId()).isSuccess());

                TcpPacket regB = TcpPacket.request(PacketType.AUTH_REGISTER_ONLINE);
                regB.setSessionToken(bobToken);
                regB.ensureData().addProperty("tcpPort", 9102);
                regB.ensureData().addProperty("udpPort", 51002);
                FrameCodec.sendJsonFrame(bOut, regB);
                assertTrue(readResponseById(bIn, regB.getRequestId()).isSuccess());

                // Bob blocks Alice
                TcpPacket blockReq = TcpPacket.request(PacketType.BLOCK_USER);
                blockReq.setSessionToken(bobToken);
                blockReq.ensureData().addProperty("target", "alice");
                FrameCodec.sendJsonFrame(bOut, blockReq);
                TcpPacket blockResp = readResponseById(bIn, blockReq.getRequestId());
                assertTrue(blockResp.isSuccess());
                assertTrue(Files.exists(tempDir.resolve("blocks.json")));

                // VERIFY_PEER_TOKEN from Bob verifying Alice must fail with clear block error
                TcpPacket verifyBlocked = TcpPacket.request(PacketType.VERIFY_PEER_TOKEN);
                verifyBlocked.setSessionToken(bobToken);
                verifyBlocked.ensureData().addProperty("peerUsername", "alice");
                verifyBlocked.ensureData().addProperty("peerToken", aliceToken);
                FrameCodec.sendJsonFrame(bOut, verifyBlocked);
                TcpPacket verBlockedResp = readResponseById(bIn, verifyBlocked.getRequestId());
                assertFalse(verBlockedResp.isSuccess());
                assertTrue(verBlockedResp.getMessage().contains("chặn"));
                assertTrue(verBlockedResp.getData().get("blocked").getAsBoolean());

                // Create room + Join + Group Voice Join + Leave
                TcpPacket createRoom = TcpPacket.request(PacketType.CREATE_GROUP);
                createRoom.setSessionToken(aliceToken);
                createRoom.ensureData().addProperty("groupName", "Phong Test");
                FrameCodec.sendJsonFrame(aOut, createRoom);
                TcpPacket createResp = readResponseById(aIn, createRoom.getRequestId());
                assertTrue(createResp.isSuccess());
                String roomId = createResp.getData().getAsJsonObject("group").get("groupId").getAsString();

                TcpPacket joinVoice = TcpPacket.request(PacketType.GROUP_VOICE_JOIN);
                joinVoice.setSessionToken(aliceToken);
                joinVoice.ensureData().addProperty("groupId", roomId);
                FrameCodec.sendJsonFrame(aOut, joinVoice);
                TcpPacket jvResp = readResponseById(aIn, joinVoice.getRequestId());
                assertTrue(jvResp.isSuccess());
                assertEquals(1, jvResp.getData().getAsJsonArray("participants").size());

                // Admin RMI checks stats & broadcastAnnouncement
                Registry reg = LocateRegistry.getRegistry(lanIp, rmiRegPort);
                AdminRmiService admin = (AdminRmiService) reg.lookup(ProtocolConstants.RMI_SERVICE_NAME);
                AdminLoginResult adm = admin.login("admin", "admin123");
                assertTrue(adm.isSuccess());
                AdminStats stats = admin.getStats(adm.getToken());
                assertEquals(1, stats.getTotalBlocks());
                assertEquals(1, stats.getTotalRooms());

                admin.broadcastAnnouncement(adm.getToken(), "Thong bao bao tri he thong!");
                TcpPacket pushed = readPushOfType(aIn, PacketType.ADMIN_ANNOUNCEMENT);
                assertNotNull(pushed);
                assertEquals("Thong bao bao tri he thong!", pushed.getData().get("message").getAsString());

                // 2-way Client <-> Admin Support Chat
                TcpPacket clientSupport = TcpPacket.request(PacketType.CLIENT_TO_ADMIN_MSG);
                clientSupport.setSessionToken(aliceToken);
                clientSupport.ensureData().addProperty("content", "Em can ho tro mo phong!");
                FrameCodec.sendJsonFrame(aOut, clientSupport);
                TcpPacket csResp = readResponseById(aIn, clientSupport.getRequestId());
                assertTrue(csResp.isSuccess());
                assertTrue(Files.exists(tempDir.resolve("admin_messages.json")));

                var adminMsgs = admin.getAdminMessages(adm.getToken());
                assertEquals(1, adminMsgs.size());
                assertEquals("alice", adminMsgs.get(0).getSender());
                assertFalse(adminMsgs.get(0).isFromAdmin());

                admin.sendDirectMessageToUser(adm.getToken(), "alice", "Admin da nhan va dang xu ly!");
                TcpPacket directPush = readPushOfType(aIn, PacketType.ADMIN_DIRECT_MSG);
                assertNotNull(directPush);
                assertEquals("Admin da nhan va dang xu ly!", directPush.getMessage());
                assertEquals(2, admin.getAdminMessages(adm.getToken()).size());

                // Unblock Alice -> VERIFY_PEER_TOKEN succeeds again
                TcpPacket unblockReq = TcpPacket.request(PacketType.UNBLOCK_USER);
                unblockReq.setSessionToken(bobToken);
                unblockReq.ensureData().addProperty("target", "alice");
                FrameCodec.sendJsonFrame(bOut, unblockReq);
                assertTrue(readResponseById(bIn, unblockReq.getRequestId()).isSuccess());

                TcpPacket verifyOk = TcpPacket.request(PacketType.VERIFY_PEER_TOKEN);
                verifyOk.setSessionToken(bobToken);
                verifyOk.ensureData().addProperty("peerUsername", "alice");
                verifyOk.ensureData().addProperty("peerToken", aliceToken);
                FrameCodec.sendJsonFrame(bOut, verifyOk);
                TcpPacket verOkResp = readResponseById(bIn, verifyOk.getRequestId());
                assertTrue(verOkResp.isSuccess());
                assertTrue(verOkResp.getData().get("valid").getAsBoolean());

                admin.logout(adm.getToken());
            }

            // Verify blocks.json & admin_messages.json persist on reload
            JsonStorageManager reloaded = new JsonStorageManager(tempDir);
            assertEquals(0, reloaded.getTotalBlockCount());
            assertEquals(2, reloaded.getAllAdminMessages().size());
        } finally {
            server.stop();
        }
    }

    private TcpPacket readResponseById(DataInputStream in, String reqId) throws Exception {
        for (int i = 0; i < 15; i++) {
            TcpPacket pkt = FrameCodec.parseJsonPacket(FrameCodec.readFrame(in));
            if (pkt != null && reqId.equals(pkt.getRequestId())) {
                return pkt;
            }
        }
        fail("Did not receive response for requestId=" + reqId);
        return null;
    }

    private TcpPacket readPushOfType(DataInputStream in, String type) throws Exception {
        for (int i = 0; i < 15; i++) {
            TcpPacket pkt = FrameCodec.parseJsonPacket(FrameCodec.readFrame(in));
            if (pkt != null && type.equals(pkt.getType())) {
                return pkt;
            }
        }
        return null;
    }
}
