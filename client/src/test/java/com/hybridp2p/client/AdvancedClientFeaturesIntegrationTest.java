package com.hybridp2p.client;

import com.hybridp2p.client.history.LocalHistoryManager;
import com.hybridp2p.client.net.ClientUdpService;
import com.hybridp2p.client.net.HttpAuthClient;
import com.hybridp2p.client.net.PeerNetworkManager;
import com.hybridp2p.client.net.ServerControlClient;
import com.hybridp2p.client.video.VideoCallManager;
import com.hybridp2p.common.ProtocolConstants;
import com.hybridp2p.common.model.AdminChatMessage;
import com.hybridp2p.common.model.ChatMessage;
import com.hybridp2p.common.model.GroupInfo;
import com.hybridp2p.common.model.HttpAuthModels.AuthResponse;
import com.hybridp2p.common.model.PeerInfo;
import com.hybridp2p.common.rmi.AdminRmiService;
import com.hybridp2p.server.HybridP2PServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.rmi.registry.LocateRegistry;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end client integration tests covering:
 * - LocalHistoryManager persistence, reload, keyword search, TXT export, and clear
 * - Public channel P2P fan-out (CHAT_PUBLIC), Block/Unblock, Room Join/Leave, Direct Image SHA-256, and Admin Announcement.
 */
class AdvancedClientFeaturesIntegrationTest {

    @Test
    void testLocalHistorySearchExportClearAndReload(@TempDir Path tempDir) throws Exception {
        Path historyDir = tempDir.resolve("client-data");
        LocalHistoryManager mgr = new LocalHistoryManager(historyDir, "alice");
        mgr.awaitLoaded();

        ChatMessage m1 = new ChatMessage();
        m1.setMessageId(UUID.randomUUID().toString());
        m1.setSender("alice");
        m1.setSenderDisplayName("Alice");
        m1.setContent("Xin chao Kênh Chat Chung!");
        m1.setPublicChannel(true);
        m1.setTimestamp(System.currentTimeMillis() - 2000);
        m1.setOutgoing(true);
        mgr.appendMessage(LocalHistoryManager.PUBLIC_CHANNEL_KEY, m1);

        ChatMessage m2 = new ChatMessage();
        m2.setMessageId(UUID.randomUUID().toString());
        m2.setSender("bob");
        m2.setSenderDisplayName("Bob");
        m2.setContent("Bao cao do an P2P xong roi");
        m2.setReplyToId(m1.getMessageId());
        m2.setReplySender("Alice");
        m2.setReplyPreview("Xin chao");
        m2.setImageName("diagram.png");
        m2.setImageSha256("abcdef123456");
        m2.setTimestamp(System.currentTimeMillis());
        m2.setOutgoing(false);
        mgr.appendMessage("peer:bob", m2);

        mgr.shutdown();

        // Reload in fresh instance simulating app restart
        LocalHistoryManager reloaded = new LocalHistoryManager(historyDir, "alice");
        List<ChatMessage> pubLoaded = reloaded.getConversationMessages(LocalHistoryManager.PUBLIC_CHANNEL_KEY);
        assertEquals(1, pubLoaded.size());
        assertTrue(pubLoaded.get(0).isPublicChannel());

        List<ChatMessage> bobLoaded = reloaded.getConversationMessages("peer:bob");
        assertEquals(1, bobLoaded.size());
        assertEquals("diagram.png", bobLoaded.get(0).getImageName());
        assertEquals("Xin chao", bobLoaded.get(0).getReplyPreview());

        List<LocalHistoryManager.HistorySearchHit> hits = reloaded.search(null, "do an P2P");
        assertEquals(1, hits.size());
        assertEquals("peer:bob", hits.get(0).getConversationKey());

        Path exported = tempDir.resolve("export.txt");
        reloaded.exportToTextFile(exported, null, "");
        String exportText = Files.readString(exported);
        assertTrue(exportText.contains("Bao cao do an P2P xong roi"));
        assertTrue(exportText.contains("diagram.png"));

        reloaded.clearConversation("peer:bob");
        assertTrue(reloaded.getConversationMessages("peer:bob").isEmpty());
        assertEquals(1, reloaded.getConversationMessages(LocalHistoryManager.PUBLIC_CHANNEL_KEY).size());
        reloaded.shutdown();
    }

    @Test
    void testClientPublicChatBlockUnblockDirectImageRoomAndAnnouncement(@TempDir Path tempDir) throws Exception {
        HybridP2PServer server = new HybridP2PServer(
                tempDir.resolve("server-data"),
                ProtocolConstants.HTTP_PORT,
                ProtocolConstants.TCP_SERVER_PORT,
                ProtocolConstants.UDP_HEARTBEAT_PORT,
                ProtocolConstants.RMI_REGISTRY_PORT,
                ProtocolConstants.RMI_EXPORT_PORT
        );
        server.start();

        ServerControlClient srvA = null, srvB = null, srvC = null;
        PeerNetworkManager peerNetA = null, peerNetB = null, peerNetC = null;
        ClientUdpService udpA = null, udpB = null;
        VideoCallManager videoA = null, videoB = null;

        try {
            String serverIp = server.getServerLanIp();
            HttpAuthClient http = new HttpAuthClient();
            assertTrue(http.register(serverIp, "alice2", "Alice Two", "pass1").isSuccess());
            assertTrue(http.register(serverIp, "bob2", "Bob Two", "pass2").isSuccess());
            assertTrue(http.register(serverIp, "charlie2", "Charlie Two", "pass3").isSuccess());

            AuthResponse authA = http.login(serverIp, "alice2", "pass1");
            AuthResponse authB = http.login(serverIp, "bob2", "pass2");
            AuthResponse authC = http.login(serverIp, "charlie2", "pass3");

            ClientSessionContext ctxA = buildCtx(serverIp, "alice2", "Alice Two", authA, 53001, tempDir.resolve("dlA"));
            ClientSessionContext ctxB = buildCtx(serverIp, "bob2", "Bob Two", authB, 53002, tempDir.resolve("dlB"));
            ClientSessionContext ctxC = buildCtx(serverIp, "charlie2", "Charlie Two", authC, 53003, tempDir.resolve("dlC"));

            udpA = new ClientUdpService(ctxA);
            udpB = new ClientUdpService(ctxB);
            udpA.startDynamicSocket();
            udpB.startDynamicSocket();

            srvA = new ServerControlClient(ctxA);
            srvB = new ServerControlClient(ctxB);
            srvC = new ServerControlClient(ctxC);

            peerNetA = new PeerNetworkManager(ctxA, srvA);
            peerNetB = new PeerNetworkManager(ctxB, srvB);
            peerNetC = new PeerNetworkManager(ctxC, srvC);
            peerNetA.start();
            peerNetB.start();
            peerNetC.start();

            srvA.connectAndRegister();
            srvB.connectAndRegister();
            srvC.connectAndRegister();

            videoA = new VideoCallManager(ctxA, peerNetA, udpA);
            videoB = new VideoCallManager(ctxB, peerNetB, udpB);
            udpA.setOnVideoFragmentReceived(videoA::handleIncomingVideoFragment);
            udpB.setOnVideoFragmentReceived(videoB::handleIncomingVideoFragment);
            peerNetA.setOnVideoCallSignal(videoA::handleCallSignal);
            peerNetB.setOnVideoCallSignal(videoB::handleCallSignal);

            CompletableFuture<ChatMessage> bobPublicFuture = new CompletableFuture<>();
            CompletableFuture<ChatMessage> charliePublicFuture = new CompletableFuture<>();
            CompletableFuture<ChatMessage> bobImageFuture = new CompletableFuture<>();
            CompletableFuture<String> bobAnnouncementFuture = new CompletableFuture<>();

            peerNetB.setOnChatReceived(msg -> {
                if (msg.isPublicChannel()) {
                    bobPublicFuture.complete(msg);
                } else if (msg.getImageLocalPath() != null) {
                    bobImageFuture.complete(msg);
                }
            });
            peerNetC.setOnChatReceived(msg -> {
                if (msg.isPublicChannel()) {
                    charliePublicFuture.complete(msg);
                }
            });
            srvB.setOnAdminAnnouncement((msg, ts) -> bobAnnouncementFuture.complete(msg));

            List<PeerInfo> peers = srvA.getOnlineUsers();
            assertEquals(3, peers.size());

            // 1. Public chat P2P fan-out
            ChatMessage pubMsg = new ChatMessage();
            pubMsg.setMessageId(UUID.randomUUID().toString());
            pubMsg.setContent("Hello public channel!");
            pubMsg.setPublicChannel(true);
            pubMsg.setTimestamp(System.currentTimeMillis());
            int sentCount = peerNetA.sendPublicChat(peers, pubMsg);
            assertEquals(2, sentCount);
            assertEquals("Hello public channel!", bobPublicFuture.get(5, TimeUnit.SECONDS).getContent());
            assertEquals("Hello public channel!", charliePublicFuture.get(5, TimeUnit.SECONDS).getContent());

            // 2. Direct binary image transfer + SHA-256 verification
            File samplePng = tempDir.resolve("sample.png").toFile();
            BufferedImage img = new BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB);
            Graphics2D g2 = img.createGraphics();
            g2.setColor(Color.CYAN);
            g2.fillRect(0, 0, 64, 48);
            g2.dispose();
            ImageIO.write(img, "png", samplePng);
            String expectedSha = PeerNetworkManager.computeSha256Hex(Files.readAllBytes(samplePng.toPath()));

            PeerInfo bobPeer = peers.stream().filter(p -> "bob2".equals(p.getUsername())).findFirst().orElseThrow();
            ChatMessage imgTemplate = new ChatMessage();
            imgTemplate.setMessageId(UUID.randomUUID().toString());
            imgTemplate.setContent("Anh test P2P");
            imgTemplate.setTimestamp(System.currentTimeMillis());

            String returnedSha = peerNetA.sendImageToPeer(bobPeer, samplePng, imgTemplate);
            assertEquals(expectedSha, returnedSha);
            ChatMessage receivedImgMsg = bobImageFuture.get(6, TimeUnit.SECONDS);
            assertEquals(expectedSha, receivedImgMsg.getImageSha256());
            assertTrue(Files.exists(Path.of(receivedImgMsg.getImageLocalPath())));

            // 3. Block & Unblock enforcement
            List<String> blocked = srvB.blockUser("alice2");
            assertTrue(blocked.contains("alice2"));
            peerNetB.closePeerConnections("alice2");
            final PeerNetworkManager senderNetRef = peerNetA;
            IOException blockEx = assertThrows(IOException.class, () -> senderNetRef.openVerifiedSocket(bobPeer, "CONTROL"));
            assertTrue(blockEx.getMessage() != null && blockEx.getMessage().contains("chặn"));

            List<String> afterUnblock = srvB.unblockUser("alice2");
            assertFalse(afterUnblock.contains("alice2"));
            assertTrue(srvB.getBlockedList().isEmpty());

            // 4. Room Create / Join / Leave
            GroupInfo room = srvA.createGroup("Phong P2P Moi");
            assertNotNull(room.getGroupId());
            GroupInfo joinedByBob = srvB.joinGroup(room.getGroupId());
            assertTrue(joinedByBob.getMembers().contains("bob2"));
            GroupInfo leftByBob = srvB.leaveGroup(room.getGroupId());
            assertFalse(leftByBob.getMembers().contains("bob2"));

            // 5. Admin Announcement push over RMI -> TCP Push
            AdminRmiService adminRmi = (AdminRmiService) LocateRegistry
                    .getRegistry(serverIp, ProtocolConstants.RMI_REGISTRY_PORT)
                    .lookup(ProtocolConstants.RMI_SERVICE_NAME);
            var adminLogin = adminRmi.login("admin", "admin123");
            assertTrue(adminLogin.isSuccess());
            adminRmi.broadcastAnnouncement(adminLogin.getToken(), "Chuc mung test thanh cong");
            assertEquals("Chuc mung test thanh cong", bobAnnouncementFuture.get(5, TimeUnit.SECONDS));

            // 6. 2-way Client <-> Admin Support Chat
            CompletableFuture<AdminChatMessage> adminReplyFuture = new CompletableFuture<>();
            srvA.setOnAdminDirectMessage(adminReplyFuture::complete);
            AdminChatMessage sentToAdmin = srvA.sendMessageToAdmin("Hello Admin can ho tro!");
            assertEquals("Hello Admin can ho tro!", sentToAdmin.getContent());

            var adminHistory = adminRmi.getAdminMessages(adminLogin.getToken());
            assertTrue(adminHistory.stream().anyMatch(m -> "alice2".equals(m.getSender()) && !m.isFromAdmin()));

            adminRmi.sendDirectMessageToUser(adminLogin.getToken(), "alice2", "Chao alice2, Admin day!");
            AdminChatMessage gotReply = adminReplyFuture.get(5, TimeUnit.SECONDS);
            assertEquals("Chao alice2, Admin day!", gotReply.getContent());
            assertTrue(gotReply.isFromAdmin());

            // 7. P2P Video Call: Camera default ON, No ScreenShare Auto-Mirror, Live RTT > 0
            CompletableFuture<Void> incomingVideo = new CompletableFuture<>();
            CompletableFuture<Void> connectedVideo = new CompletableFuture<>();
            CompletableFuture<Long> rttFuture = new CompletableFuture<>();
            final VideoCallManager videoBRef = videoB;
            videoB.setUiCallback(new VideoCallManager.VideoCallUiCallback() {
                @Override public void onOutgoingVideoCallStarted(PeerInfo p, String c) {}
                @Override public void onIncomingVideoCall(PeerInfo c, String id) { incomingVideo.complete(null); }
                @Override public void onVideoCallConnected(PeerInfo p, String c, VideoCallManager.VideoSourceMode s) { connectedVideo.complete(null); }
                @Override public void onLocalFrameCaptured(BufferedImage l, VideoCallManager.VideoSourceMode s, boolean on) {}
                @Override public void onRemoteFrameReceived(BufferedImage r, int fps, long lat) {}
                @Override public void onSourceModeChanged(VideoCallManager.VideoSourceMode s, String n) {}
                @Override public void onVideoCallEnded(PeerInfo p, String c, String r, long d) {}
                @Override public void onCallWarning(String w) {}
                @Override public void onLatencyUpdated(int fps, long lat) {
                    if (lat > 0) rttFuture.complete(lat);
                }
            });
            assertTrue(videoA.startOutgoingVideoCall(bobPeer));
            incomingVideo.get(5, TimeUnit.SECONDS);
            videoBRef.acceptIncomingCall();
            connectedVideo.get(5, TimeUnit.SECONDS);
            assertTrue(videoA.isCameraEnabled());
            assertTrue(videoB.isCameraEnabled());
            assertNotEquals(VideoCallManager.VideoSourceMode.SCREEN_SHARE, videoA.getActiveSourceMode());
            assertNotEquals(VideoCallManager.VideoSourceMode.SCREEN_SHARE, videoB.getActiveSourceMode());
            assertTrue(rttFuture.get(5, TimeUnit.SECONDS) > 0);
            videoA.endCall("Test complete", true);

            adminRmi.logout(adminLogin.getToken());
        } finally {
            if (videoA != null) videoA.stop();
            if (videoB != null) videoB.stop();
            if (udpA != null) udpA.stop();
            if (udpB != null) udpB.stop();
            if (peerNetA != null) peerNetA.stop();
            if (peerNetB != null) peerNetB.stop();
            if (peerNetC != null) peerNetC.stop();
            if (srvA != null) srvA.close();
            if (srvB != null) srvB.close();
            if (srvC != null) srvC.close();
            server.stop();
        }
    }

    private ClientSessionContext buildCtx(String ip, String username, String display, AuthResponse auth, int udpPort, Path dlDir) {
        ClientSessionContext ctx = new ClientSessionContext();
        ctx.setServerIp(ip);
        ctx.setDisplayName(display);
        ctx.setAvatarColor(auth.getAvatarColor());
        ctx.setSessionToken(auth.getSessionToken());
        ctx.setPeerUdpPort(udpPort);
        ctx.getConfig().setProperty("download.dir", dlDir.toString());
        ctx.setUsername(username);
        return ctx;
    }
}
