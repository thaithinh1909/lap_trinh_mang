package com.hybridp2p.client;

import com.hybridp2p.client.file.FileTransferManager;
import com.hybridp2p.client.file.FileTransferManager.Status;
import com.hybridp2p.client.file.FileTransferManager.TransferRecord;
import com.hybridp2p.client.net.HttpAuthClient;
import com.hybridp2p.client.net.PeerNetworkManager;
import com.hybridp2p.client.net.ServerControlClient;
import com.hybridp2p.common.ProtocolConstants;
import com.hybridp2p.common.model.ChatMessage;
import com.hybridp2p.common.model.GroupInfo;
import com.hybridp2p.common.model.HttpAuthModels.AuthResponse;
import com.hybridp2p.common.model.PeerInfo;
import com.hybridp2p.common.util.SecurityUtil;
import com.hybridp2p.server.HybridP2PServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class P2PTransferAndChatIntegrationTest {

    @Test
    void testTwoPeersHandshakeChatGroupAndPausedResumedFileTransfer(@TempDir Path tempDir) throws Exception {
        Path serverDataDir = tempDir.resolve("server-data");
        HybridP2PServer server = new HybridP2PServer(
                serverDataDir,
                ProtocolConstants.HTTP_PORT,
                ProtocolConstants.TCP_SERVER_PORT,
                ProtocolConstants.UDP_HEARTBEAT_PORT,
                ProtocolConstants.RMI_REGISTRY_PORT,
                ProtocolConstants.RMI_EXPORT_PORT
        );
        server.start();

        ServerControlClient srvA = null;
        ServerControlClient srvB = null;
        PeerNetworkManager peerNetA = null;
        PeerNetworkManager peerNetB = null;
        FileTransferManager ftA = null;
        FileTransferManager ftB = null;

        try {
            String serverIp = server.getServerLanIp();
            HttpAuthClient http = new HttpAuthClient();
            assertTrue(http.register(serverIp, "peerA", "Peer A", "passA").isSuccess());
            assertTrue(http.register(serverIp, "peerB", "Peer B", "passB").isSuccess());

            AuthResponse authA = http.login(serverIp, "peerA", "passA");
            AuthResponse authB = http.login(serverIp, "peerB", "passB");

            ClientSessionContext ctxA = new ClientSessionContext();
            ctxA.setServerIp(serverIp);
            ctxA.setUsername("peerA");
            ctxA.setDisplayName("Peer A");
            ctxA.setAvatarColor(authA.getAvatarColor());
            ctxA.setSessionToken(authA.getSessionToken());
            ctxA.setPeerUdpPort(52001);

            ClientSessionContext ctxB = new ClientSessionContext();
            ctxB.setServerIp(serverIp);
            ctxB.setDisplayName("Peer B");
            ctxB.setAvatarColor(authB.getAvatarColor());
            ctxB.setSessionToken(authB.getSessionToken());
            ctxB.setPeerUdpPort(52002);
            ctxB.getConfig().setProperty("download.dir", tempDir.resolve("downloads").toString());
            ctxB.setUsername("peerB");

            srvA = new ServerControlClient(ctxA);
            srvB = new ServerControlClient(ctxB);
            peerNetA = new PeerNetworkManager(ctxA, srvA);
            peerNetB = new PeerNetworkManager(ctxB, srvB);
            peerNetA.start();
            peerNetB.start();

            srvA.connectAndRegister();
            srvB.connectAndRegister();

            ftA = new FileTransferManager(ctxA, peerNetA);
            ftB = new FileTransferManager(ctxB, peerNetB);
            peerNetA.setOnFileControl(ftA::handleControlPacket);
            peerNetA.setFileDataStreamHandler(ftA::handleIncomingFileStream);
            peerNetB.setOnFileControl(ftB::handleControlPacket);
            peerNetB.setFileDataStreamHandler(ftB::handleIncomingFileStream);

            CompletableFuture<ChatMessage> receivedPrivateChat = new CompletableFuture<>();
            CompletableFuture<ChatMessage> receivedGroupChat = new CompletableFuture<>();
            peerNetB.setOnChatReceived(msg -> {
                if (msg.getGroupId() != null) {
                    receivedGroupChat.complete(msg);
                } else {
                    receivedPrivateChat.complete(msg);
                }
            });

            PeerInfo targetB = ctxB.toSelfPeerInfo();
            peerNetA.updateKnownPeer(targetB);

            // 1. P2P 1-1 Chat after anti-spoofing Handshake
            ChatMessage msg = new ChatMessage();
            msg.setMessageId(UUID.randomUUID().toString());
            msg.setContent("Hello directly over P2P!");
            msg.setTimestamp(System.currentTimeMillis());
            peerNetA.sendPrivateChat(targetB, msg);

            ChatMessage gotChat = receivedPrivateChat.get(5, TimeUnit.SECONDS);
            assertEquals("Hello directly over P2P!", gotChat.getContent());
            assertEquals("peerA", gotChat.getSender());

            // 2. P2P Group Chat (Server resolves group members, Sender transmits directly P2P)
            GroupInfo group = srvA.createGroup("Team Alpha");
            srvB.joinGroup(group.getGroupId());
            List<PeerInfo> members = srvA.getGroupMembers(group.getGroupId());
            ChatMessage groupMsg = new ChatMessage();
            groupMsg.setMessageId(UUID.randomUUID().toString());
            groupMsg.setContent("Group P2P message");
            groupMsg.setTimestamp(System.currentTimeMillis());
            int sentCount = peerNetA.sendGroupChat(group.getGroupId(), group.getGroupName(), members, groupMsg);
            assertEquals(1, sentCount);
            ChatMessage gotGroupMsg = receivedGroupChat.get(5, TimeUnit.SECONDS);
            assertEquals("Group P2P message", gotGroupMsg.getContent());
            assertEquals(group.getGroupId(), gotGroupMsg.getGroupId());

            // 3. Large File Transfer (16 MB) + Pause/Resume + SHA-256 Verification
            Path sourcePath = tempDir.resolve("large-test.bin");
            byte[] data = new byte[16 * 1024 * 1024];
            new Random(42).nextBytes(data);
            Files.write(sourcePath, data);
            String expectedSha = SecurityUtil.sha256(sourcePath.toFile());

            CompletableFuture<TransferRecord> pausedSignal = new CompletableFuture<>();
            CompletableFuture<TransferRecord> completedReceive = new CompletableFuture<>();
            AtomicBoolean triggeredPause = new AtomicBoolean(false);
            final FileTransferManager senderFtRef = ftA;

            ftB.setOnTransferUpdated(rec -> {
                if (!triggeredPause.get()
                        && rec.getBytesTransferred() >= 1024 * 1024
                        && rec.getBytesTransferred() < data.length
                        && rec.getStatus() == Status.TRANSFERRING
                        && triggeredPause.compareAndSet(false, true)) {
                    senderFtRef.pauseTransfer(rec.getFileId());
                }
                if (rec.getStatus() == Status.PAUSED && !pausedSignal.isDone()) {
                    pausedSignal.complete(rec);
                }
                if (rec.getStatus() == Status.COMPLETED_VERIFIED || rec.getStatus() == Status.FAILED_HASH) {
                    completedReceive.complete(rec);
                }
            });

            ftA.initiateFileSend(targetB, sourcePath.toFile(), null);

            TransferRecord pausedRec = pausedSignal.get(10, TimeUnit.SECONDS);
            assertTrue(pausedRec.getBytesTransferred() > 0 && pausedRec.getBytesTransferred() < data.length);
            ftA.resumeTransfer(pausedRec.getFileId());

            TransferRecord doneRec = completedReceive.get(20, TimeUnit.SECONDS);
            assertEquals(Status.COMPLETED_VERIFIED, doneRec.getStatus());
            File savedFile = doneRec.getLocalFile();
            assertNotNull(savedFile);
            assertTrue(savedFile.exists());
            assertEquals(expectedSha, SecurityUtil.sha256(savedFile));
        } finally {
            if (ftA != null) ftA.stop();
            if (ftB != null) ftB.stop();
            if (peerNetA != null) peerNetA.stop();
            if (peerNetB != null) peerNetB.stop();
            if (srvA != null) srvA.close();
            if (srvB != null) srvB.close();
            server.stop();
        }
    }
}
