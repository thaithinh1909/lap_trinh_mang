package com.hybridp2p.client.net;

import com.google.gson.JsonObject;
import com.hybridp2p.client.ClientSessionContext;
import com.hybridp2p.common.PacketType;
import com.hybridp2p.common.ProtocolConstants;
import com.hybridp2p.common.model.ChatMessage;
import com.hybridp2p.common.model.FileTransferMetadata;
import com.hybridp2p.common.model.PeerInfo;
import com.hybridp2p.common.model.TcpPacket;
import com.hybridp2p.common.net.FrameCodec;
import com.hybridp2p.common.util.GsonUtil;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Manages the P2P TCP listener (dynamic port >= 9000), anti-spoofing PEER_HANDSHAKE verification
 * against Server (8888), peer control connections (chat, file signaling, voice signaling, benchmark),
 * and dedicated verified sockets for binary file transfer and throughput benchmarking.
 */
public class PeerNetworkManager {

    public interface FileDataStreamHandler {
        void handleIncomingFileStream(PeerInfo remotePeer, TcpPacket firstPacket, PeerChannel channel);
    }

    public interface FileControlListener {
        void onFileControlPacket(PeerInfo remotePeer, TcpPacket packet);
    }

    public interface CallSignalListener {
        void onCallSignal(PeerInfo remotePeer, TcpPacket packet);
    }

    public static class PeerChannel {
        private final Socket socket;
        private final DataInputStream in;
        private final DataOutputStream out;
        private final PeerInfo remotePeer;

        public PeerChannel(Socket socket, DataInputStream in, DataOutputStream out, PeerInfo remotePeer) {
            this.socket = socket;
            this.in = in;
            this.out = out;
            this.remotePeer = remotePeer;
        }

        public Socket getSocket() {
            return socket;
        }

        public DataInputStream getIn() {
            return in;
        }

        public DataOutputStream getOut() {
            return out;
        }

        public PeerInfo getRemotePeer() {
            return remotePeer;
        }

        public void sendJson(TcpPacket packet) throws IOException {
            FrameCodec.sendJsonFrame(out, packet);
        }

        public void sendFileChunk(String fileId, long offset, byte[] buffer, int length) throws IOException {
            FrameCodec.sendFileChunk(out, fileId, offset, buffer, length);
        }

        public boolean isClosed() {
            return socket == null || socket.isClosed();
        }

        public void closeSilently() {
            try {
                if (socket != null && !socket.isClosed()) {
                    socket.close();
                }
            } catch (IOException ignored) {
            }
        }
    }

    private final ClientSessionContext context;
    private final ServerControlClient serverClient;
    private final Map<String, PeerChannel> controlChannels = new ConcurrentHashMap<>();
    private final Map<String, Object> peerConnectLocks = new ConcurrentHashMap<>();
    private final Map<String, PeerInfo> knownPeers = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<Long>> tcpPingFutures = new ConcurrentHashMap<>();
    private final Map<String, Long> tcpPingStartNanos = new ConcurrentHashMap<>();

    private ServerSocket serverSocket;
    private ExecutorService executor;
    private Thread acceptThread;
    private volatile boolean running;

    private volatile Consumer<ChatMessage> onChatReceived;
    private volatile FileControlListener onFileControl;
    private volatile FileDataStreamHandler fileDataStreamHandler;
    private volatile CallSignalListener onCallSignal;
    private volatile CallSignalListener onVideoCallSignal;

    public PeerNetworkManager(ClientSessionContext context, ServerControlClient serverClient) {
        this.context = context;
        this.serverClient = serverClient;
    }

    public int start() throws IOException {
        IOException lastError = null;
        for (int port = ProtocolConstants.PEER_TCP_BASE_PORT; port <= ProtocolConstants.PEER_TCP_MAX_PORT; port++) {
            try {
                serverSocket = new ServerSocket(port);
                context.setPeerTcpPort(port);
                break;
            } catch (IOException e) {
                lastError = e;
            }
        }
        if (serverSocket == null) {
            throw new IOException("Không tìm được cổng TCP trống từ 9000 trở lên.", lastError);
        }

        executor = Executors.newCachedThreadPool();
        running = true;
        acceptThread = new Thread(this::acceptLoop, "client-peer-tcp-" + context.getPeerTcpPort());
        acceptThread.setDaemon(true);
        acceptThread.start();
        return context.getPeerTcpPort();
    }

    public void updateKnownPeers(List<PeerInfo> peers) {
        for (PeerInfo p : peers) {
            if (p != null && p.getUsername() != null) {
                knownPeers.put(p.getUsername().toLowerCase(), p);
            }
        }
    }

    public void updateKnownPeer(PeerInfo peer) {
        if (peer != null && peer.getUsername() != null) {
            knownPeers.put(peer.getUsername().toLowerCase(), peer);
        }
    }

    public PeerInfo getKnownPeer(String username) {
        if (username == null) {
            return null;
        }
        return knownPeers.get(username.toLowerCase());
    }

    private void acceptLoop() {
        while (running && serverSocket != null && !serverSocket.isClosed()) {
            try {
                Socket socket = serverSocket.accept();
                executor.submit(() -> handleIncomingConnection(socket));
            } catch (IOException e) {
                if (running) {
                    System.err.println("[PeerTCP] Accept error: " + e.getMessage());
                }
            }
        }
    }

    private void handleIncomingConnection(Socket socket) {
        PeerChannel channel = null;
        String purpose = "CONTROL";
        try {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout((int) ProtocolConstants.HANDSHAKE_TIMEOUT_MS);
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));

            FrameCodec.Frame firstFrame = FrameCodec.readFrame(in);
            TcpPacket handshake = FrameCodec.parseJsonPacket(firstFrame);
            if (handshake == null || !PacketType.PEER_HANDSHAKE.equals(handshake.getType())) {
                sendHandshakeAck(out, false, "Gói đầu tiên bắt buộc phải là PEER_HANDSHAKE.");
                socket.close();
                return;
            }

            String claimedUser = handshake.getSender();
            String claimedToken = handshake.getSessionToken();
            PeerInfo verifiedPeer;
            if (serverClient.isConnected()) {
                ServerControlClient.PeerVerificationResult ver =
                        serverClient.verifyPeerTokenDetailed(claimedUser, claimedToken);
                if (ver == null || ver.getPeer() == null) {
                    String rejectMsg = (ver != null && ver.isBlocked() && ver.getMessage() != null)
                            ? ver.getMessage()
                            : "Xác thực sessionToken peer thất bại.";
                    sendHandshakeAck(out, false, rejectMsg);
                    socket.close();
                    return;
                }
                verifiedPeer = ver.getPeer();
            } else {
                verifiedPeer = claimedToken != null && !claimedToken.isBlank()
                        ? getKnownPeer(claimedUser)
                        : null;
                if (verifiedPeer == null) {
                    sendHandshakeAck(out, false, "Không thể xác thực peer khi Server ngoại tuyến.");
                    socket.close();
                    return;
                }
            }
            if (context.isBlockedEitherWayLocal(verifiedPeer.getUsername())) {
                sendHandshakeAck(out, false, "Bạn đã bị người này chặn hoặc đang chặn người này");
                socket.close();
                return;
            }

            // Enrich peer info with reported port if present
            if (handshake.getData() != null) {
                JsonObject d = handshake.getData();
                if (d.has("purpose")) {
                    purpose = d.get("purpose").getAsString();
                }
                if (verifiedPeer.getIp() == null || verifiedPeer.getIp().isBlank()) {
                    verifiedPeer.setIp(socket.getInetAddress().getHostAddress());
                }
            }
            knownPeers.put(verifiedPeer.getUsername().toLowerCase(), verifiedPeer);

            sendHandshakeAck(out, true, "Handshake verified.");
            socket.setSoTimeout(0);

            channel = new PeerChannel(socket, in, out, verifiedPeer);

            if ("FILE".equalsIgnoreCase(purpose)) {
                FrameCodec.Frame reqFrame = FrameCodec.readFrame(in);
                TcpPacket firstFilePkt = FrameCodec.parseJsonPacket(reqFrame);
                if (fileDataStreamHandler != null) {
                    fileDataStreamHandler.handleIncomingFileStream(verifiedPeer, firstFilePkt, channel);
                }
                return;
            }

            if ("IMAGE".equalsIgnoreCase(purpose)) {
                handleIncomingImageStream(verifiedPeer, channel);
                return;
            }

            if ("BENCHMARK".equalsIgnoreCase(purpose)) {
                handleIncomingBenchmarkStream(channel);
                return;
            }

            String key = verifiedPeer.getUsername().toLowerCase();
            controlChannels.putIfAbsent(key, channel);
            readControlLoop(channel);
        } catch (Exception e) {
            if (channel != null) {
                channel.closeSilently();
            } else {
                try {
                    socket.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private void handleIncomingBenchmarkStream(PeerChannel channel) throws IOException {
        FrameCodec.Frame startFrame = FrameCodec.readFrame(channel.getIn());
        TcpPacket startPkt = FrameCodec.parseJsonPacket(startFrame);
        if (startPkt == null || !PacketType.BENCHMARK_THROUGHPUT_START.equals(startPkt.getType())) {
            channel.closeSilently();
            return;
        }
        long receivedBytes = 0;
        while (running && !channel.isClosed()) {
            FrameCodec.Frame frame = FrameCodec.readFrame(channel.getIn());
            if (frame.getType() == ProtocolConstants.FRAME_BINARY_CHUNK) {
                FrameCodec.FileChunkData chunk = FrameCodec.decodeFileChunk(frame.getPayload());
                receivedBytes += chunk.getData().length;
            } else if (frame.getType() == ProtocolConstants.FRAME_JSON) {
                TcpPacket pkt = FrameCodec.parseJsonPacket(frame);
                if (pkt != null && PacketType.BENCHMARK_THROUGHPUT_END.equals(pkt.getType())) {
                    TcpPacket ack = TcpPacket.response(pkt.getRequestId(), true, "OK");
                    ack.setType(PacketType.BENCHMARK_THROUGHPUT_ACK);
                    ack.ensureData().addProperty("receivedBytes", receivedBytes);
                    channel.sendJson(ack);
                    break;
                }
            }
        }
        channel.closeSilently();
    }

    private void readControlLoop(PeerChannel channel) {
        PeerInfo remotePeer = channel.getRemotePeer();
        String key = remotePeer.getUsername().toLowerCase();
        try {
            while (running && !channel.isClosed()) {
                FrameCodec.Frame frame = FrameCodec.readFrame(channel.getIn());
                if (frame.getType() == ProtocolConstants.FRAME_JSON) {
                    TcpPacket pkt = FrameCodec.parseJsonPacket(frame);
                    if (pkt != null) {
                        dispatchControlPacket(channel, remotePeer, pkt);
                    }
                }
            }
        } catch (EOFException ignored) {
        } catch (IOException ignored) {
        } finally {
            controlChannels.remove(key, channel);
            channel.closeSilently();
        }
    }

    private void dispatchControlPacket(PeerChannel channel, PeerInfo remotePeer, TcpPacket pkt) {
        if (context.isBlockedEitherWayLocal(remotePeer.getUsername())) {
            channel.closeSilently();
            return;
        }
        String type = pkt.getType();
        if (type == null) {
            return;
        }
        switch (type) {
            case PacketType.CHAT_PRIVATE, PacketType.CHAT_GROUP, PacketType.CHAT_PUBLIC -> {
                ChatMessage msg = extractChatMessage(pkt, remotePeer);
                if (PacketType.CHAT_PUBLIC.equals(type)) {
                    msg.setPublicChannel(true);
                    msg.setGroupId(null);
                }
                if (onChatReceived != null) {
                    onChatReceived.accept(msg);
                }
            }
            case PacketType.FILE_OFFER, PacketType.FILE_ACCEPT, PacketType.FILE_REJECT,
                 PacketType.FILE_PAUSE, PacketType.FILE_RESUME, PacketType.FILE_CANCEL,
                 PacketType.FILE_VERIFY_RESULT -> {
                if (onFileControl != null) {
                    onFileControl.onFileControlPacket(remotePeer, pkt);
                }
            }
            case PacketType.CALL_INVITE, PacketType.CALL_ACCEPT, PacketType.CALL_REJECT, PacketType.CALL_END -> {
                if (onCallSignal != null) {
                    onCallSignal.onCallSignal(remotePeer, pkt);
                }
            }
            case PacketType.VIDEO_CALL_INVITE, PacketType.VIDEO_CALL_ACCEPT,
                 PacketType.VIDEO_CALL_REJECT, PacketType.VIDEO_CALL_END -> {
                if (onVideoCallSignal != null) {
                    onVideoCallSignal.onCallSignal(remotePeer, pkt);
                }
            }
            case PacketType.BENCHMARK_PING -> {
                TcpPacket pong = TcpPacket.response(pkt.getRequestId(), true, "PONG");
                pong.setType(PacketType.BENCHMARK_PONG);
                pong.setSender(context.getUsername());
                try {
                    channel.sendJson(pong);
                } catch (IOException ignored) {
                }
            }
            case PacketType.BENCHMARK_PONG -> {
                String reqId = pkt.getRequestId();
                if (reqId != null) {
                    Long startNano = tcpPingStartNanos.remove(reqId);
                    CompletableFuture<Long> fut = tcpPingFutures.remove(reqId);
                    if (fut != null && startNano != null) {
                        fut.complete(System.nanoTime() - startNano);
                    }
                }
            }
            default -> {
            }
        }
    }

    private ChatMessage extractChatMessage(TcpPacket pkt, PeerInfo remotePeer) {
        ChatMessage msg = null;
        if (pkt.getData() != null && pkt.getData().has("chat")) {
            msg = GsonUtil.fromJson(pkt.getData().get("chat"), ChatMessage.class);
        }
        if (msg == null) {
            msg = new ChatMessage();
            msg.setMessageId(UUID.randomUUID().toString());
            msg.setContent(pkt.getMessage());
            msg.setTimestamp(pkt.getTimestamp());
        }
        msg.setSender(remotePeer.getUsername());
        msg.setSenderDisplayName(remotePeer.getEffectiveDisplayName());
        msg.setSenderAvatarColor(remotePeer.getAvatarColor());
        msg.setGroupId(pkt.getGroupId());
        msg.setOutgoing(false);
        return msg;
    }

    public PeerChannel openVerifiedSocket(PeerInfo target, String purpose) throws IOException {
        if (target == null || target.getIp() == null || target.getTcpPort() <= 0) {
            throw new IOException("Peer không có địa chỉ TCP hợp lệ.");
        }
        if (context.isBlockedEitherWayLocal(target.getUsername())) {
            throw new IOException("Bạn đã bị người này chặn hoặc đang chặn người này");
        }
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress(target.getIp(), target.getTcpPort()), ProtocolConstants.PEER_CONNECT_TIMEOUT_MS);
        socket.setTcpNoDelay(true);
        socket.setSoTimeout((int) ProtocolConstants.HANDSHAKE_TIMEOUT_MS);

        DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));

        TcpPacket handshake = TcpPacket.request(PacketType.PEER_HANDSHAKE);
        handshake.setSender(context.getUsername());
        handshake.setSessionToken(context.getSessionToken());
        JsonObject data = handshake.ensureData();
        data.addProperty("purpose", purpose);
        data.addProperty("displayName", context.getDisplayName());
        data.addProperty("avatarColor", context.getAvatarColor());
        data.addProperty("tcpPort", context.getPeerTcpPort());
        data.addProperty("udpPort", context.getPeerUdpPort());

        FrameCodec.sendJsonFrame(out, handshake);
        FrameCodec.Frame ackFrame = FrameCodec.readFrame(in);
        TcpPacket ack = FrameCodec.parseJsonPacket(ackFrame);
        if (ack == null || !ack.isSuccess()) {
            socket.close();
            throw new IOException(ack != null && ack.getMessage() != null
                    ? ack.getMessage()
                    : "Peer từ chối handshake.");
        }
        socket.setSoTimeout(0);
        return new PeerChannel(socket, in, out, target);
    }

    private PeerChannel getOrCreateControlChannel(PeerInfo target) throws IOException {
        String key = target.getUsername().toLowerCase();
        PeerChannel existing = controlChannels.get(key);
        if (existing != null && !existing.isClosed()) {
            return existing;
        }
        Object lock = peerConnectLocks.computeIfAbsent(key, k -> new Object());
        synchronized (lock) {
            existing = controlChannels.get(key);
            if (existing != null && !existing.isClosed()) {
                return existing;
            }
            PeerChannel fresh = openVerifiedSocket(target, "CONTROL");
            controlChannels.put(key, fresh);
            executor.submit(() -> readControlLoop(fresh));
            return fresh;
        }
    }

    public void sendControlPacket(PeerInfo target, TcpPacket packet) throws IOException {
        packet.setSender(context.getUsername());
        packet.setTarget(target.getUsername());
        try {
            PeerChannel ch = getOrCreateControlChannel(target);
            ch.sendJson(packet);
        } catch (IOException firstFail) {
            PeerChannel removed = controlChannels.remove(target.getUsername().toLowerCase());
            if (removed != null) {
                removed.closeSilently();
            }
            PeerChannel fresh = getOrCreateControlChannel(target);
            fresh.sendJson(packet);
        }
    }

    public void sendPrivateChat(PeerInfo target, ChatMessage chatMessage) throws IOException {
        TcpPacket pkt = new TcpPacket(PacketType.CHAT_PRIVATE);
        pkt.ensureData().add("chat", GsonUtil.gson().toJsonTree(chatMessage));
        sendControlPacket(target, pkt);
    }

    public int sendGroupChat(String groupId, String groupName, List<PeerInfo> members, ChatMessage chatMessage) {
        int deliveredCount = 0;
        for (PeerInfo member : members) {
            if (!member.isOnline()
                    || member.getUsername().equalsIgnoreCase(context.getUsername())
                    || context.isBlockedEitherWayLocal(member.getUsername())) {
                continue;
            }
            knownPeers.put(member.getUsername().toLowerCase(), member);
            TcpPacket pkt = new TcpPacket(PacketType.CHAT_GROUP);
            pkt.setGroupId(groupId);
            chatMessage.setGroupId(groupId);
            chatMessage.setGroupName(groupName);
            pkt.ensureData().add("chat", GsonUtil.gson().toJsonTree(chatMessage));
            try {
                sendControlPacket(member, pkt);
                deliveredCount++;
            } catch (IOException ignored) {
            }
        }
        return deliveredCount;
    }

    public int sendPublicChat(List<PeerInfo> onlinePeers, ChatMessage chatMessage) {
        int deliveredCount = 0;
        chatMessage.setPublicChannel(true);
        chatMessage.setGroupId(null);
        for (PeerInfo peer : onlinePeers) {
            if (!peer.isOnline()
                    || peer.getUsername().equalsIgnoreCase(context.getUsername())
                    || context.isBlockedEitherWayLocal(peer.getUsername())) {
                continue;
            }
            knownPeers.put(peer.getUsername().toLowerCase(), peer);
            TcpPacket pkt = new TcpPacket(PacketType.CHAT_PUBLIC);
            pkt.ensureData().add("chat", GsonUtil.gson().toJsonTree(chatMessage));
            try {
                sendControlPacket(peer, pkt);
                deliveredCount++;
            } catch (IOException ignored) {
            }
        }
        return deliveredCount;
    }

    public String sendImageToPeer(PeerInfo target, java.io.File imageFile, ChatMessage templateMsg) throws IOException {
        validateImageFile(imageFile);
        byte[] fileBytes = java.nio.file.Files.readAllBytes(imageFile.toPath());
        String sha256 = computeSha256Hex(fileBytes);
        String imageId = templateMsg.getImageId() != null ? templateMsg.getImageId() : UUID.randomUUID().toString();

        ChatMessage wireMsg = copyChatTemplate(templateMsg);
        wireMsg.setImageId(imageId);
        wireMsg.setImageName(imageFile.getName());
        wireMsg.setImageSize(fileBytes.length);
        wireMsg.setImageSha256(sha256);
        wireMsg.setImageLocalPath(null);

        PeerChannel channel = openVerifiedSocket(target, "IMAGE");
        try {
            TcpPacket offer = new TcpPacket(PacketType.IMAGE_OFFER);
            offer.setSender(context.getUsername());
            offer.setTarget(target.getUsername());
            offer.setGroupId(wireMsg.getGroupId());
            offer.ensureData().add("chat", GsonUtil.gson().toJsonTree(wireMsg));
            channel.sendJson(offer);

            int chunkSize = ProtocolConstants.FILE_CHUNK_SIZE;
            int offset = 0;
            while (offset < fileBytes.length) {
                int len = Math.min(chunkSize, fileBytes.length - offset);
                byte[] slice = new byte[len];
                System.arraycopy(fileBytes, offset, slice, 0, len);
                channel.sendFileChunk(imageId, offset, slice, len);
                offset += len;
            }

            TcpPacket complete = new TcpPacket(PacketType.IMAGE_COMPLETE);
            complete.ensureData().addProperty("imageId", imageId);
            complete.ensureData().addProperty("sha256", sha256);
            channel.sendJson(complete);

            channel.getSocket().setSoTimeout(8000);
            FrameCodec.Frame verifyFrame = FrameCodec.readFrame(channel.getIn());
            TcpPacket verifyPkt = FrameCodec.parseJsonPacket(verifyFrame);
            if (verifyPkt == null || !verifyPkt.isSuccess()) {
                throw new IOException(verifyPkt != null && verifyPkt.getMessage() != null
                        ? verifyPkt.getMessage()
                        : "Peer từ chối hoặc xác minh SHA-256 ảnh thất bại.");
            }
            return sha256;
        } finally {
            channel.closeSilently();
        }
    }

    public int sendImageToPeers(List<PeerInfo> peers, java.io.File imageFile, ChatMessage templateMsg) throws IOException {
        validateImageFile(imageFile);
        int delivered = 0;
        for (PeerInfo peer : peers) {
            if (!peer.isOnline()
                    || peer.getUsername().equalsIgnoreCase(context.getUsername())
                    || context.isBlockedEitherWayLocal(peer.getUsername())) {
                continue;
            }
            try {
                sendImageToPeer(peer, imageFile, templateMsg);
                delivered++;
            } catch (IOException ignored) {
            }
        }
        return delivered;
    }

    private void handleIncomingImageStream(PeerInfo remotePeer, PeerChannel channel) {
        try {
            channel.getSocket().setSoTimeout(15000);
            FrameCodec.Frame offerFrame = FrameCodec.readFrame(channel.getIn());
            TcpPacket offerPkt = FrameCodec.parseJsonPacket(offerFrame);
            if (offerPkt == null || !PacketType.IMAGE_OFFER.equals(offerPkt.getType())) {
                channel.closeSilently();
                return;
            }
            ChatMessage msg = extractChatMessage(offerPkt, remotePeer);
            if (msg.getImageSize() <= 0 || msg.getImageSize() > ProtocolConstants.MAX_IMAGE_SIZE_BYTES || !isAllowedImageFilename(msg.getImageName())) {
                TcpPacket fail = TcpPacket.response(offerPkt.getRequestId(), false, "Định dạng hoặc dung lượng ảnh không hợp lệ (tối đa 15MB).");
                fail.setType(PacketType.IMAGE_VERIFY_RESULT);
                channel.sendJson(fail);
                channel.closeSilently();
                return;
            }

            java.nio.file.Path imagesDir = context.getImagesDir();
            java.nio.file.Files.createDirectories(imagesDir);
            String cleanName = (msg.getImageName() != null ? msg.getImageName() : "image.png").replaceAll("[^a-zA-Z0-9._-]", "_");
            java.nio.file.Path dest = imagesDir.resolve(System.currentTimeMillis() + "_" + cleanName);
            java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream((int) Math.min(msg.getImageSize(), 1024 * 1024));
            String completeSha = msg.getImageSha256();

            while (running && !channel.isClosed()) {
                FrameCodec.Frame frame = FrameCodec.readFrame(channel.getIn());
                if (frame.getType() == ProtocolConstants.FRAME_BINARY_CHUNK) {
                    FrameCodec.FileChunkData chunk = FrameCodec.decodeFileChunk(frame.getPayload());
                    baos.write(chunk.getData());
                    if (baos.size() > ProtocolConstants.MAX_IMAGE_SIZE_BYTES) {
                        throw new IOException("Ảnh vượt quá giới hạn 15MB.");
                    }
                } else if (frame.getType() == ProtocolConstants.FRAME_JSON) {
                    TcpPacket pkt = FrameCodec.parseJsonPacket(frame);
                    if (pkt != null && PacketType.IMAGE_COMPLETE.equals(pkt.getType())) {
                        if (pkt.getData() != null && pkt.getData().has("sha256")) {
                            completeSha = pkt.getData().get("sha256").getAsString();
                        }
                        break;
                    }
                }
            }

            byte[] receivedBytes = baos.toByteArray();
            String actualSha = computeSha256Hex(receivedBytes);
            boolean verified = completeSha != null && completeSha.equalsIgnoreCase(actualSha);
            TcpPacket ack = TcpPacket.response(offerPkt.getRequestId(), verified, verified ? "SHA-256 Verified" : "SHA-256 Mismatch");
            ack.setType(PacketType.IMAGE_VERIFY_RESULT);
            channel.sendJson(ack);

            if (verified) {
                java.nio.file.Files.write(dest, receivedBytes);
                msg.setImageLocalPath(dest.toAbsolutePath().toString());
                msg.setImageSha256(actualSha);
                msg.setImageSize(receivedBytes.length);
                if (onChatReceived != null) {
                    onChatReceived.accept(msg);
                }
            }
        } catch (Exception ignored) {
        } finally {
            channel.closeSilently();
        }
    }

    public static boolean isAllowedImageFilename(String name) {
        if (name == null) {
            return false;
        }
        String lower = name.toLowerCase();
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".gif");
    }

    public static void validateImageFile(java.io.File file) throws IOException {
        if (file == null || !file.exists() || !file.isFile()) {
            throw new IOException("Tệp ảnh không tồn tại.");
        }
        if (!isAllowedImageFilename(file.getName())) {
            throw new IOException("Chỉ hỗ trợ ảnh .png, .jpg, .jpeg, .gif.");
        }
        if (file.length() <= 0 || file.length() > ProtocolConstants.MAX_IMAGE_SIZE_BYTES) {
            throw new IOException("Dung lượng ảnh phải từ 1 byte đến tối đa 15MB.");
        }
    }

    public static String computeSha256Hex(byte[] data) throws IOException {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(data);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 unavailable", e);
        }
    }

    private ChatMessage copyChatTemplate(ChatMessage src) {
        ChatMessage copy = new ChatMessage();
        copy.setMessageId(src.getMessageId() != null ? src.getMessageId() : UUID.randomUUID().toString());
        copy.setSender(context.getUsername());
        copy.setSenderDisplayName(context.getDisplayName());
        copy.setSenderAvatarColor(context.getAvatarColor());
        copy.setTarget(src.getTarget());
        copy.setGroupId(src.getGroupId());
        copy.setGroupName(src.getGroupName());
        copy.setContent(src.getContent());
        copy.setTimestamp(src.getTimestamp() > 0 ? src.getTimestamp() : System.currentTimeMillis());
        copy.setPublicChannel(src.isPublicChannel());
        copy.setReplyToId(src.getReplyToId());
        copy.setReplySender(src.getReplySender());
        copy.setReplyPreview(src.getReplyPreview());
        copy.setImageId(src.getImageId());
        copy.setImageName(src.getImageName());
        copy.setImageSha256(src.getImageSha256());
        copy.setImageSize(src.getImageSize());
        return copy;
    }

    public void sendFileControl(PeerInfo target, String type, FileTransferMetadata meta) throws IOException {
        TcpPacket pkt = new TcpPacket(type);
        pkt.setGroupId(meta.getGroupId());
        pkt.ensureData().add("file", GsonUtil.gson().toJsonTree(meta));
        sendControlPacket(target, pkt);
    }

    public void sendCallSignal(PeerInfo target, String type, String callId, String reason) throws IOException {
        TcpPacket pkt = new TcpPacket(type);
        pkt.setMessage(reason);
        JsonObject d = pkt.ensureData();
        d.addProperty("callId", callId);
        d.addProperty("udpPort", context.getPeerUdpPort());
        d.addProperty("ip", context.getLanIp());
        d.addProperty("displayName", context.getDisplayName());
        d.addProperty("avatarColor", context.getAvatarColor());
        sendControlPacket(target, pkt);
    }

    public long measureTcpPingNanos(PeerInfo target, int paddingBytes) throws IOException {
        String reqId = UUID.randomUUID().toString();
        CompletableFuture<Long> fut = new CompletableFuture<>();
        tcpPingFutures.put(reqId, fut);

        TcpPacket ping = new TcpPacket(PacketType.BENCHMARK_PING);
        ping.setRequestId(reqId);
        if (paddingBytes > 0) {
            ping.ensureData().addProperty("padding", "X".repeat(Math.min(paddingBytes, 1024)));
        }
        tcpPingStartNanos.put(reqId, System.nanoTime());
        sendControlPacket(target, ping);
        try {
            return fut.get(3, TimeUnit.SECONDS);
        } catch (Exception e) {
            tcpPingFutures.remove(reqId);
            tcpPingStartNanos.remove(reqId);
            throw new IOException("TCP ping timeout/error: " + e.getMessage(), e);
        }
    }

    public long runTcpThroughputBenchmark(PeerInfo target, int totalBytes) throws IOException {
        PeerChannel channel = openVerifiedSocket(target, "BENCHMARK");
        try {
            long start = System.nanoTime();
            TcpPacket startPkt = TcpPacket.request(PacketType.BENCHMARK_THROUGHPUT_START);
            startPkt.ensureData().addProperty("totalBytes", totalBytes);
            channel.sendJson(startPkt);

            byte[] chunk = new byte[ProtocolConstants.FILE_CHUNK_SIZE];
            for (int i = 0; i < chunk.length; i++) {
                chunk[i] = (byte) (i & 0xFF);
            }
            int remaining = totalBytes;
            long offset = 0;
            while (remaining > 0) {
                int len = Math.min(chunk.length, remaining);
                channel.sendFileChunk("benchmark", offset, chunk, len);
                offset += len;
                remaining -= len;
            }

            TcpPacket endPkt = TcpPacket.request(PacketType.BENCHMARK_THROUGHPUT_END);
            channel.sendJson(endPkt);

            FrameCodec.Frame ackFrame = FrameCodec.readFrame(channel.getIn());
            TcpPacket ack = FrameCodec.parseJsonPacket(ackFrame);
            if (ack == null || !ack.isSuccess()) {
                throw new IOException("Benchmark ack failed");
            }
            return System.nanoTime() - start;
        } finally {
            channel.closeSilently();
        }
    }

    public void closePeerConnections(String username) {
        if (username == null) {
            return;
        }
        PeerChannel removed = controlChannels.remove(username.toLowerCase());
        if (removed != null) {
            removed.closeSilently();
        }
    }

    private void sendHandshakeAck(DataOutputStream out, boolean success, String message) throws IOException {
        TcpPacket ack = new TcpPacket(PacketType.PEER_HANDSHAKE_ACK);
        ack.setSuccess(success);
        ack.setMessage(message);
        FrameCodec.sendJsonFrame(out, ack);
    }

    public void setOnChatReceived(Consumer<ChatMessage> onChatReceived) {
        this.onChatReceived = onChatReceived;
    }

    public void setOnFileControl(FileControlListener onFileControl) {
        this.onFileControl = onFileControl;
    }

    public void setFileDataStreamHandler(FileDataStreamHandler fileDataStreamHandler) {
        this.fileDataStreamHandler = fileDataStreamHandler;
    }

    public void setOnCallSignal(CallSignalListener onCallSignal) {
        this.onCallSignal = onCallSignal;
    }

    public void setOnVideoCallSignal(CallSignalListener onVideoCallSignal) {
        this.onVideoCallSignal = onVideoCallSignal;
    }

    public void stop() {
        running = false;
        for (PeerChannel ch : controlChannels.values()) {
            ch.closeSilently();
        }
        controlChannels.clear();
        if (serverSocket != null && !serverSocket.isClosed()) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }
}
