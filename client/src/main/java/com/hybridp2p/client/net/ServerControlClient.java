package com.hybridp2p.client.net;

import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import com.hybridp2p.client.ClientSessionContext;
import com.hybridp2p.common.PacketType;
import com.hybridp2p.common.ProtocolConstants;
import com.hybridp2p.common.model.AdminChatMessage;
import com.hybridp2p.common.model.GroupInfo;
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
import java.lang.reflect.Type;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Persistent TCP client connected to Server port 8888.
 * Separates synchronous request-response (matched by requestId via CompletableFuture)
 * from asynchronous server push notifications (ONLINE_LIST_UPDATE, GROUP_LIST_UPDATE, FORCE_KICK, PEER_KICKED_NOTICE).
 */
public class ServerControlClient {

    private static final Type PEER_LIST_TYPE = new TypeToken<List<PeerInfo>>() {}.getType();
    private static final Type GROUP_LIST_TYPE = new TypeToken<List<GroupInfo>>() {}.getType();
    private static final Type STRING_LIST_TYPE = new TypeToken<List<String>>() {}.getType();

    private final ClientSessionContext context;
    private final Map<String, CompletableFuture<TcpPacket>> pendingRequests = new ConcurrentHashMap<>();

    private Socket socket;
    private DataInputStream in;
    private DataOutputStream out;
    private Thread readerThread;
    private volatile boolean running;

    private volatile Consumer<List<PeerInfo>> onOnlineListUpdate;
    private volatile Consumer<List<GroupInfo>> onGroupListUpdate;
    private volatile Consumer<String> onForceKick;
    private volatile BiConsumer<String, String> onPeerKicked;
    private volatile Consumer<String> onConnectionLost;
    private volatile BiConsumer<String, Boolean> onBlockListUpdate;
    private volatile BiConsumer<String, List<PeerInfo>> onGroupVoiceUpdate;
    private volatile BiConsumer<String, Long> onAdminAnnouncement;
    private volatile Consumer<AdminChatMessage> onAdminDirectMessage;

    public ServerControlClient(ClientSessionContext context) {
        this.context = context;
    }

    public void setOnOnlineListUpdate(Consumer<List<PeerInfo>> onOnlineListUpdate) {
        this.onOnlineListUpdate = onOnlineListUpdate;
    }

    public void setOnGroupListUpdate(Consumer<List<GroupInfo>> onGroupListUpdate) {
        this.onGroupListUpdate = onGroupListUpdate;
    }

    public void setOnForceKick(Consumer<String> onForceKick) {
        this.onForceKick = onForceKick;
    }

    public void setOnPeerKicked(BiConsumer<String, String> onPeerKicked) {
        this.onPeerKicked = onPeerKicked;
    }

    public void setOnConnectionLost(Consumer<String> onConnectionLost) {
        this.onConnectionLost = onConnectionLost;
    }

    public void setOnBlockListUpdate(BiConsumer<String, Boolean> onBlockListUpdate) {
        this.onBlockListUpdate = onBlockListUpdate;
    }

    public void setOnGroupVoiceUpdate(BiConsumer<String, List<PeerInfo>> onGroupVoiceUpdate) {
        this.onGroupVoiceUpdate = onGroupVoiceUpdate;
    }

    public void setOnAdminAnnouncement(BiConsumer<String, Long> onAdminAnnouncement) {
        this.onAdminAnnouncement = onAdminAnnouncement;
    }

    public void setOnAdminDirectMessage(Consumer<AdminChatMessage> onAdminDirectMessage) {
        this.onAdminDirectMessage = onAdminDirectMessage;
    }

    public boolean isConnected() {
        return running && socket != null && !socket.isClosed();
    }

    public TcpPacket connectAndRegister() throws IOException {
        socket = new Socket();
        socket.connect(new InetSocketAddress(context.getServerIp(), ProtocolConstants.TCP_SERVER_PORT), 3000);
        socket.setTcpNoDelay(true);
        in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
        running = true;

        readerThread = new Thread(this::readLoop, "client-tcp-server-reader");
        readerThread.setDaemon(true);
        readerThread.start();

        TcpPacket req = TcpPacket.request(PacketType.AUTH_REGISTER_ONLINE);
        req.setSessionToken(context.getSessionToken());
        JsonObject data = req.ensureData();
        data.addProperty("ip", context.getLanIp());
        data.addProperty("tcpPort", context.getPeerTcpPort());
        data.addProperty("udpPort", context.getPeerUdpPort());

        TcpPacket resp = sendRequest(req);
        if (!resp.isSuccess()) {
            close();
            throw new IOException(resp.getMessage() != null ? resp.getMessage() : "Không thể đăng ký online.");
        }
        if (resp.getData() != null && resp.getData().has("blockedUsers")) {
            List<String> blocked = GsonUtil.fromJson(resp.getData().get("blockedUsers"), STRING_LIST_TYPE);
            context.setBlockedUsers(blocked);
        }
        return resp;
    }

    private void readLoop() {
        try {
            while (running && socket != null && !socket.isClosed()) {
                FrameCodec.Frame frame = FrameCodec.readFrame(in);
                TcpPacket packet = FrameCodec.parseJsonPacket(frame);
                if (packet == null) {
                    continue;
                }
                String reqId = packet.getRequestId();
                if (reqId != null && !reqId.isBlank()) {
                    CompletableFuture<TcpPacket> future = pendingRequests.remove(reqId);
                    if (future != null) {
                        future.complete(packet);
                        continue;
                    }
                }
                handleAsyncPush(packet);
            }
        } catch (EOFException ignored) {
            if (running && onConnectionLost != null) {
                onConnectionLost.accept("Mất kết nối tới Server (EOF).");
            }
        } catch (IOException e) {
            if (running && onConnectionLost != null) {
                onConnectionLost.accept("Mất kết nối tới Server: " + e.getMessage());
            }
        } finally {
            running = false;
            failAllPending(new IOException("Server control connection closed"));
        }
    }

    private void handleAsyncPush(TcpPacket packet) {
        String type = packet.getType();
        if (type == null) {
            return;
        }
        switch (type) {
            case PacketType.ONLINE_LIST_UPDATE -> {
                if (packet.getData() != null && packet.getData().has("users")) {
                    List<PeerInfo> users = GsonUtil.fromJson(packet.getData().get("users"), PEER_LIST_TYPE);
                    if (onOnlineListUpdate != null && users != null) {
                        onOnlineListUpdate.accept(users);
                    }
                }
            }
            case PacketType.GROUP_LIST_UPDATE -> {
                if (packet.getData() != null && packet.getData().has("groups")) {
                    List<GroupInfo> groups = GsonUtil.fromJson(packet.getData().get("groups"), GROUP_LIST_TYPE);
                    if (onGroupListUpdate != null && groups != null) {
                        onGroupListUpdate.accept(groups);
                    }
                }
            }
            case PacketType.FORCE_KICK -> {
                running = false;
                String reason = packet.getMessage() != null ? packet.getMessage() : "Bạn đã bị Admin ngắt kết nối.";
                if (onForceKick != null) {
                    onForceKick.accept(reason);
                }
            }
            case PacketType.PEER_KICKED_NOTICE -> {
                if (onPeerKicked != null && packet.getTarget() != null) {
                    onPeerKicked.accept(packet.getTarget(), packet.getMessage());
                }
            }
            case PacketType.BLOCK_LIST_UPDATE -> {
                if (packet.getData() != null && packet.getData().has("byUser")) {
                    String byUser = packet.getData().get("byUser").getAsString();
                    boolean blocked = packet.getData().has("blocked") && packet.getData().get("blocked").getAsBoolean();
                    context.setBlockedByUser(byUser, blocked);
                    if (onBlockListUpdate != null) {
                        onBlockListUpdate.accept(byUser, blocked);
                    }
                }
            }
            case PacketType.GROUP_VOICE_UPDATE -> {
                if (packet.getData() != null && packet.getData().has("groupId")) {
                    String groupId = packet.getData().get("groupId").getAsString();
                    List<PeerInfo> participants = packet.getData().has("participants")
                            ? GsonUtil.fromJson(packet.getData().get("participants"), PEER_LIST_TYPE)
                            : Collections.emptyList();
                    if (onGroupVoiceUpdate != null) {
                        onGroupVoiceUpdate.accept(groupId, participants != null ? participants : Collections.emptyList());
                    }
                }
            }
            case PacketType.ADMIN_ANNOUNCEMENT -> {
                String msg = packet.getMessage();
                long ts = packet.getTimestamp();
                if (packet.getData() != null) {
                    if (packet.getData().has("message")) {
                        msg = packet.getData().get("message").getAsString();
                    }
                    if (packet.getData().has("timestamp")) {
                        ts = packet.getData().get("timestamp").getAsLong();
                    }
                }
                if (onAdminAnnouncement != null && msg != null && !msg.isBlank()) {
                    onAdminAnnouncement.accept(msg, ts);
                }
            }
            case PacketType.ADMIN_DIRECT_MSG -> {
                AdminChatMessage msg = null;
                if (packet.getData() != null && packet.getData().has("adminMessage")) {
                    msg = GsonUtil.fromJson(packet.getData().get("adminMessage"), AdminChatMessage.class);
                }
                if (msg == null && packet.getMessage() != null && !packet.getMessage().isBlank()) {
                    msg = new AdminChatMessage(
                            java.util.UUID.randomUUID().toString(),
                            "admin",
                            context.getUsername(),
                            packet.getMessage(),
                            packet.getTimestamp() > 0 ? packet.getTimestamp() : System.currentTimeMillis(),
                            true
                    );
                }
                if (onAdminDirectMessage != null && msg != null) {
                    onAdminDirectMessage.accept(msg);
                }
            }
            default -> {
            }
        }
    }

    public TcpPacket sendRequest(TcpPacket req) throws IOException {
        if (!running || out == null || socket == null || socket.isClosed()) {
            throw new IOException("Chưa kết nối tới TCP Server.");
        }
        if (req.getRequestId() == null || req.getRequestId().isBlank()) {
            req.setRequestId(java.util.UUID.randomUUID().toString());
        }
        if (req.getSessionToken() == null) {
            req.setSessionToken(context.getSessionToken());
        }
        CompletableFuture<TcpPacket> future = new CompletableFuture<>();
        pendingRequests.put(req.getRequestId(), future);
        try {
            FrameCodec.sendJsonFrame(out, req);
            return future.get(ProtocolConstants.REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            pendingRequests.remove(req.getRequestId());
            throw new IOException("Server không phản hồi trong thời gian quy định.");
        } catch (InterruptedException e) {
            pendingRequests.remove(req.getRequestId());
            Thread.currentThread().interrupt();
            throw new IOException("Yêu cầu bị gián đoạn.", e);
        } catch (ExecutionException e) {
            pendingRequests.remove(req.getRequestId());
            Throwable cause = e.getCause();
            throw new IOException(cause != null ? cause.getMessage() : "Lỗi thực thi yêu cầu.", cause);
        }
    }

    public PeerInfo verifyPeerToken(String peerUsername, String peerToken) throws IOException {
        TcpPacket req = TcpPacket.request(PacketType.VERIFY_PEER_TOKEN);
        JsonObject data = req.ensureData();
        data.addProperty("peerUsername", peerUsername);
        data.addProperty("peerToken", peerToken);
        TcpPacket resp = sendRequest(req);
        if (!resp.isSuccess() || resp.getData() == null) {
            return null;
        }
        boolean valid = resp.getData().has("valid") && resp.getData().get("valid").getAsBoolean();
        if (!valid || !resp.getData().has("peer")) {
            return null;
        }
        return GsonUtil.fromJson(resp.getData().get("peer"), PeerInfo.class);
    }

    public List<PeerInfo> getOnlineUsers() throws IOException {
        TcpPacket resp = sendRequest(TcpPacket.request(PacketType.GET_ONLINE_USERS));
        if (!resp.isSuccess() || resp.getData() == null || !resp.getData().has("users")) {
            return Collections.emptyList();
        }
        List<PeerInfo> list = GsonUtil.fromJson(resp.getData().get("users"), PEER_LIST_TYPE);
        return list != null ? list : Collections.emptyList();
    }

    public double measureServerControlRttMs() throws IOException {
        long start = System.nanoTime();
        TcpPacket resp = sendRequest(TcpPacket.request(PacketType.GET_ONLINE_USERS));
        long elapsed = System.nanoTime() - start;
        if (!resp.isSuccess()) {
            throw new IOException(resp.getMessage());
        }
        return elapsed / 1_000_000.0;
    }

    public GroupInfo createGroup(String groupName) throws IOException {
        TcpPacket req = TcpPacket.request(PacketType.CREATE_GROUP);
        req.ensureData().addProperty("groupName", groupName);
        TcpPacket resp = sendRequest(req);
        if (!resp.isSuccess()) {
            throw new IOException(resp.getMessage());
        }
        return GsonUtil.fromJson(resp.getData().get("group"), GroupInfo.class);
    }

    public GroupInfo joinGroup(String groupId) throws IOException {
        TcpPacket req = TcpPacket.request(PacketType.JOIN_GROUP);
        req.setGroupId(groupId);
        TcpPacket resp = sendRequest(req);
        if (!resp.isSuccess()) {
            throw new IOException(resp.getMessage());
        }
        return GsonUtil.fromJson(resp.getData().get("group"), GroupInfo.class);
    }

    public GroupInfo leaveGroup(String groupId) throws IOException {
        TcpPacket req = TcpPacket.request(PacketType.LEAVE_GROUP);
        req.setGroupId(groupId);
        TcpPacket resp = sendRequest(req);
        if (!resp.isSuccess()) {
            throw new IOException(resp.getMessage());
        }
        return GsonUtil.fromJson(resp.getData().get("group"), GroupInfo.class);
    }

    public List<GroupInfo> getGroups() throws IOException {
        TcpPacket resp = sendRequest(TcpPacket.request(PacketType.GET_GROUPS));
        if (!resp.isSuccess() || resp.getData() == null || !resp.getData().has("groups")) {
            return Collections.emptyList();
        }
        List<GroupInfo> groups = GsonUtil.fromJson(resp.getData().get("groups"), GROUP_LIST_TYPE);
        return groups != null ? groups : Collections.emptyList();
    }

    public List<PeerInfo> getGroupMembers(String groupId) throws IOException {
        TcpPacket req = TcpPacket.request(PacketType.GET_GROUP_MEMBERS);
        req.setGroupId(groupId);
        TcpPacket resp = sendRequest(req);
        if (!resp.isSuccess() || resp.getData() == null || !resp.getData().has("members")) {
            throw new IOException(resp.getMessage() != null ? resp.getMessage() : "Không thể lấy thành viên nhóm.");
        }
        List<PeerInfo> members = GsonUtil.fromJson(resp.getData().get("members"), PEER_LIST_TYPE);
        return members != null ? members : Collections.emptyList();
    }

    public PeerVerificationResult verifyPeerTokenDetailed(String peerUsername, String peerToken) throws IOException {
        TcpPacket req = TcpPacket.request(PacketType.VERIFY_PEER_TOKEN);
        JsonObject data = req.ensureData();
        data.addProperty("peerUsername", peerUsername);
        data.addProperty("peerToken", peerToken);
        TcpPacket resp = sendRequest(req);
        if (!resp.isSuccess() || resp.getData() == null) {
            boolean blocked = resp.getData() != null && resp.getData().has("blocked") && resp.getData().get("blocked").getAsBoolean();
            return new PeerVerificationResult(null, blocked, resp.getMessage());
        }
        boolean valid = resp.getData().has("valid") && resp.getData().get("valid").getAsBoolean();
        if (!valid || !resp.getData().has("peer")) {
            return new PeerVerificationResult(null, false, resp.getMessage());
        }
        return new PeerVerificationResult(GsonUtil.fromJson(resp.getData().get("peer"), PeerInfo.class), false, resp.getMessage());
    }

    public static class PeerVerificationResult {
        private final PeerInfo peer;
        private final boolean blocked;
        private final String message;

        public PeerVerificationResult(PeerInfo peer, boolean blocked, String message) {
            this.peer = peer;
            this.blocked = blocked;
            this.message = message;
        }

        public PeerInfo getPeer() {
            return peer;
        }

        public boolean isBlocked() {
            return blocked;
        }

        public String getMessage() {
            return message;
        }
    }

    public List<String> blockUser(String targetUsername) throws IOException {
        TcpPacket req = TcpPacket.request(PacketType.BLOCK_USER);
        req.ensureData().addProperty("target", targetUsername);
        TcpPacket resp = sendRequest(req);
        if (!resp.isSuccess()) {
            throw new IOException(resp.getMessage() != null ? resp.getMessage() : "Không thể chặn người dùng.");
        }
        List<String> list = resp.getData() != null && resp.getData().has("blockedUsers")
                ? GsonUtil.fromJson(resp.getData().get("blockedUsers"), STRING_LIST_TYPE)
                : Collections.emptyList();
        context.setBlockedUsers(list);
        return list != null ? list : Collections.emptyList();
    }

    public List<String> unblockUser(String targetUsername) throws IOException {
        TcpPacket req = TcpPacket.request(PacketType.UNBLOCK_USER);
        req.ensureData().addProperty("target", targetUsername);
        TcpPacket resp = sendRequest(req);
        if (!resp.isSuccess()) {
            throw new IOException(resp.getMessage() != null ? resp.getMessage() : "Không thể bỏ chặn người dùng.");
        }
        List<String> list = resp.getData() != null && resp.getData().has("blockedUsers")
                ? GsonUtil.fromJson(resp.getData().get("blockedUsers"), STRING_LIST_TYPE)
                : Collections.emptyList();
        context.setBlockedUsers(list);
        return list != null ? list : Collections.emptyList();
    }

    public List<String> getBlockedList() throws IOException {
        TcpPacket resp = sendRequest(TcpPacket.request(PacketType.GET_BLOCKED_LIST));
        if (!resp.isSuccess() || resp.getData() == null || !resp.getData().has("blockedUsers")) {
            return Collections.emptyList();
        }
        List<String> list = GsonUtil.fromJson(resp.getData().get("blockedUsers"), STRING_LIST_TYPE);
        context.setBlockedUsers(list);
        return list != null ? list : Collections.emptyList();
    }

    public List<PeerInfo> joinGroupVoice(String groupId) throws IOException {
        TcpPacket req = TcpPacket.request(PacketType.GROUP_VOICE_JOIN);
        req.setGroupId(groupId);
        req.ensureData().addProperty("groupId", groupId);
        TcpPacket resp = sendRequest(req);
        if (!resp.isSuccess()) {
            throw new IOException(resp.getMessage() != null ? resp.getMessage() : "Không thể tham gia gọi nhóm.");
        }
        List<PeerInfo> list = resp.getData() != null && resp.getData().has("participants")
                ? GsonUtil.fromJson(resp.getData().get("participants"), PEER_LIST_TYPE)
                : Collections.emptyList();
        return list != null ? list : Collections.emptyList();
    }

    public List<PeerInfo> leaveGroupVoice(String groupId) throws IOException {
        TcpPacket req = TcpPacket.request(PacketType.GROUP_VOICE_LEAVE);
        req.setGroupId(groupId);
        req.ensureData().addProperty("groupId", groupId);
        TcpPacket resp = sendRequest(req);
        if (!resp.isSuccess()) {
            throw new IOException(resp.getMessage() != null ? resp.getMessage() : "Không thể rời gọi nhóm.");
        }
        List<PeerInfo> list = resp.getData() != null && resp.getData().has("participants")
                ? GsonUtil.fromJson(resp.getData().get("participants"), PEER_LIST_TYPE)
                : Collections.emptyList();
        return list != null ? list : Collections.emptyList();
    }

    public List<PeerInfo> getGroupVoiceParticipants(String groupId) throws IOException {
        TcpPacket req = TcpPacket.request(PacketType.GET_GROUP_VOICE_PARTICIPANTS);
        req.setGroupId(groupId);
        req.ensureData().addProperty("groupId", groupId);
        TcpPacket resp = sendRequest(req);
        if (!resp.isSuccess() || resp.getData() == null || !resp.getData().has("participants")) {
            return Collections.emptyList();
        }
        List<PeerInfo> list = GsonUtil.fromJson(resp.getData().get("participants"), PEER_LIST_TYPE);
        return list != null ? list : Collections.emptyList();
    }

    public AdminChatMessage sendMessageToAdmin(String content) throws IOException {
        if (content == null || content.isBlank()) {
            throw new IOException("Nội dung gửi Admin không được để trống.");
        }
        TcpPacket req = TcpPacket.request(PacketType.CLIENT_TO_ADMIN_MSG);
        req.setMessage(content.trim());
        req.ensureData().addProperty("content", content.trim());
        TcpPacket resp = sendRequest(req);
        if (!resp.isSuccess()) {
            throw new IOException(resp.getMessage() != null ? resp.getMessage() : "Không thể gửi tin nhắn tới Admin.");
        }
        if (resp.getData() != null && resp.getData().has("adminMessage")) {
            return GsonUtil.fromJson(resp.getData().get("adminMessage"), AdminChatMessage.class);
        }
        return new AdminChatMessage(java.util.UUID.randomUUID().toString(),
                context.getUsername(), "admin", content.trim(), System.currentTimeMillis(), false);
    }

    public void logout() {
        if (running) {
            try {
                sendRequest(TcpPacket.request(PacketType.LOGOUT));
            } catch (IOException ignored) {
            }
        }
        close();
    }

    public void close() {
        running = false;
        if (socket != null && !socket.isClosed()) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
        failAllPending(new IOException("Disconnected"));
    }

    private void failAllPending(Exception ex) {
        for (Map.Entry<String, CompletableFuture<TcpPacket>> entry : pendingRequests.entrySet()) {
            entry.getValue().completeExceptionally(ex);
        }
        pendingRequests.clear();
    }
}
