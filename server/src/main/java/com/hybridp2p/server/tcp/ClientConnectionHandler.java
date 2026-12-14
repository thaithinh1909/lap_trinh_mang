package com.hybridp2p.server.tcp;

import com.google.gson.JsonObject;
import com.hybridp2p.common.PacketType;
import com.hybridp2p.common.model.AdminChatMessage;
import com.hybridp2p.common.model.GroupInfo;
import com.hybridp2p.common.model.PeerInfo;
import com.hybridp2p.common.model.TcpPacket;
import com.hybridp2p.common.net.FrameCodec;
import com.hybridp2p.common.util.GsonUtil;
import com.hybridp2p.server.session.SessionManager;
import com.hybridp2p.server.storage.JsonStorageManager;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;
import java.util.List;

/**
 * Handles a single client's persistent TCP control connection on port 8888.
 * Echoes requestId on every request-response while remaining thread-safe for async server pushes.
 */
public class ClientConnectionHandler implements Runnable {

    private final Socket socket;
    private final JsonStorageManager storage;
    private final SessionManager sessionManager;
    private final String serverLanIp;

    private DataInputStream in;
    private DataOutputStream out;
    private volatile boolean running = true;
    private volatile String sessionToken;
    private volatile String username;

    public ClientConnectionHandler(Socket socket, JsonStorageManager storage, SessionManager sessionManager, String serverLanIp) {
        this.socket = socket;
        this.storage = storage;
        this.sessionManager = sessionManager;
        this.serverLanIp = serverLanIp;
    }

    public String getSessionToken() {
        return sessionToken;
    }

    public String getUsername() {
        return username;
    }

    @Override
    public void run() {
        sessionManager.incrementTcpConnections();
        try {
            socket.setTcpNoDelay(true);
            in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));

            while (running && !socket.isClosed()) {
                FrameCodec.Frame frame = FrameCodec.readFrame(in);
                TcpPacket request = FrameCodec.parseJsonPacket(frame);
                if (request != null) {
                    handlePacket(request);
                }
            }
        } catch (EOFException ignored) {
            // Normal client socket close
        } catch (IOException e) {
            if (running) {
                System.out.println("[TCP-8888] Connection closed for "
                        + (username != null ? username : socket.getRemoteSocketAddress()) + ": " + e.getMessage());
            }
        } finally {
            running = false;
            sessionManager.disconnectHandler(this);
            sessionManager.decrementTcpConnections();
            closeSilently();
        }
    }

    private void handlePacket(TcpPacket req) {
        String reqId = req.getRequestId();
        String type = req.getType();
        if (type == null) {
            sendResponse(reqId, false, "Missing packet type", null);
            return;
        }

        try {
            switch (type) {
                case PacketType.AUTH_REGISTER_ONLINE -> handleRegisterOnline(req);
                case PacketType.GET_ONLINE_USERS -> handleGetOnlineUsers(req);
                case PacketType.VERIFY_PEER_TOKEN -> handleVerifyPeerToken(req);
                case PacketType.CREATE_GROUP -> handleCreateGroup(req);
                case PacketType.JOIN_GROUP -> handleJoinGroup(req);
                case PacketType.LEAVE_GROUP -> handleLeaveGroup(req);
                case PacketType.GET_GROUPS -> handleGetGroups(req);
                case PacketType.GET_GROUP_MEMBERS -> handleGetGroupMembers(req);
                case PacketType.BLOCK_USER -> handleBlockUser(req);
                case PacketType.UNBLOCK_USER -> handleUnblockUser(req);
                case PacketType.GET_BLOCKED_LIST -> handleGetBlockedList(req);
                case PacketType.GROUP_VOICE_JOIN -> handleGroupVoiceJoin(req);
                case PacketType.GROUP_VOICE_LEAVE -> handleGroupVoiceLeave(req);
                case PacketType.GET_GROUP_VOICE_PARTICIPANTS -> handleGetGroupVoiceParticipants(req);
                case PacketType.CLIENT_TO_ADMIN_MSG -> handleClientToAdminMsg(req);
                case PacketType.LOGOUT -> handleLogout(req);
                default -> sendResponse(reqId, false, "Unknown server command: " + type, null);
            }
        } catch (Exception e) {
            sendResponse(reqId, false, "Server error: " + e.getMessage(), null);
        }
    }

    private void handleRegisterOnline(TcpPacket req) {
        String token = req.getSessionToken();
        JsonObject data = req.getData();
        if (token == null || data == null) {
            sendResponse(req.getRequestId(), false, "Thiếu sessionToken hoặc thông tin cổng.", null);
            return;
        }
        int tcpPort = data.has("tcpPort") ? data.get("tcpPort").getAsInt() : 0;
        int udpPort = data.has("udpPort") ? data.get("udpPort").getAsInt() : 0;
        String reportedIp = data.has("ip") && !data.get("ip").isJsonNull() ? data.get("ip").getAsString() : null;

        String remoteIp = socket.getInetAddress().getHostAddress();
        String effectiveIp;
        if (socket.getInetAddress().isLoopbackAddress()) {
            effectiveIp = (reportedIp != null && !reportedIp.isBlank()) ? reportedIp : serverLanIp;
        } else {
            effectiveIp = remoteIp;
        }

        SessionManager.ClientSession session = sessionManager.registerOnline(token, effectiveIp, tcpPort, udpPort, this);
        if (session == null) {
            sendResponse(req.getRequestId(), false, "Session token không hợp lệ hoặc đã hết hạn.", null);
            return;
        }
        this.sessionToken = token;
        this.username = session.getUsername();

        JsonObject respData = new JsonObject();
        respData.add("self", GsonUtil.gson().toJsonTree(session.toPeerInfo()));
        respData.add("users", GsonUtil.gson().toJsonTree(sessionManager.getOnlinePeers()));
        respData.add("groups", GsonUtil.gson().toJsonTree(storage.getAllGroups()));
        respData.add("blockedUsers", GsonUtil.gson().toJsonTree(storage.getBlockedUsers(this.username)));
        sendResponse(req.getRequestId(), true, "Đăng ký online thành công.", respData);
    }

    private void handleGetOnlineUsers(TcpPacket req) {
        if (!isAuthenticated(req)) {
            sendResponse(req.getRequestId(), false, "Chưa xác thực phiên.", null);
            return;
        }
        JsonObject respData = new JsonObject();
        respData.add("users", GsonUtil.gson().toJsonTree(sessionManager.getOnlinePeers()));
        sendResponse(req.getRequestId(), true, "OK", respData);
    }

    private void handleVerifyPeerToken(TcpPacket req) {
        if (!isAuthenticated(req)) {
            sendResponse(req.getRequestId(), false, "Chưa xác thực phiên.", null);
            return;
        }
        JsonObject data = req.getData();
        String peerUsername = (data != null && data.has("peerUsername")) ? data.get("peerUsername").getAsString() : null;
        String peerToken = (data != null && data.has("peerToken")) ? data.get("peerToken").getAsString() : null;

        if (storage.isBlockedEitherWay(this.username, peerUsername)) {
            JsonObject blockedData = new JsonObject();
            blockedData.addProperty("valid", false);
            blockedData.addProperty("blocked", true);
            sendResponse(req.getRequestId(), false, "Bạn đã bị người này chặn hoặc đang chặn người này", blockedData);
            return;
        }
        PeerInfo verifiedPeer = sessionManager.verifyPeerToken(peerUsername, peerToken);
        JsonObject respData = new JsonObject();
        respData.addProperty("valid", verifiedPeer != null);
        if (verifiedPeer != null) {
            respData.add("peer", GsonUtil.gson().toJsonTree(verifiedPeer));
            sendResponse(req.getRequestId(), true, "Token hợp lệ.", respData);
        } else {
            sendResponse(req.getRequestId(), false, "Token peer không hợp lệ hoặc đã offline.", respData);
        }
    }

    private void handleCreateGroup(TcpPacket req) throws IOException {
        if (!isAuthenticated(req)) {
            sendResponse(req.getRequestId(), false, "Chưa xác thực phiên.", null);
            return;
        }
        JsonObject data = req.getData();
        String groupName = (data != null && data.has("groupName")) ? data.get("groupName").getAsString() : null;
        if (groupName == null || groupName.isBlank()) {
            sendResponse(req.getRequestId(), false, "Tên nhóm không được để trống.", null);
            return;
        }
        GroupInfo group = storage.createGroup(groupName, username);
        JsonObject respData = new JsonObject();
        respData.add("group", GsonUtil.gson().toJsonTree(group));
        sendResponse(req.getRequestId(), true, "Tạo nhóm thành công.", respData);
        sessionManager.broadcastGroupListUpdate();
    }

    private void handleJoinGroup(TcpPacket req) throws IOException {
        if (!isAuthenticated(req)) {
            sendResponse(req.getRequestId(), false, "Chưa xác thực phiên.", null);
            return;
        }
        String groupId = req.getGroupId();
        if (groupId == null && req.getData() != null && req.getData().has("groupId")) {
            groupId = req.getData().get("groupId").getAsString();
        }
        GroupInfo group = storage.joinGroup(groupId, username);
        if (group == null) {
            sendResponse(req.getRequestId(), false, "Không tìm thấy nhóm.", null);
            return;
        }
        JsonObject respData = new JsonObject();
        respData.add("group", GsonUtil.gson().toJsonTree(group));
        sendResponse(req.getRequestId(), true, "Tham gia nhóm thành công.", respData);
        sessionManager.broadcastGroupListUpdate();
    }

    private void handleLeaveGroup(TcpPacket req) throws IOException {
        if (!isAuthenticated(req)) {
            sendResponse(req.getRequestId(), false, "Chưa xác thực phiên.", null);
            return;
        }
        String groupId = req.getGroupId();
        if (groupId == null && req.getData() != null && req.getData().has("groupId")) {
            groupId = req.getData().get("groupId").getAsString();
        }
        GroupInfo group = storage.leaveGroup(groupId, username);
        if (group == null) {
            sendResponse(req.getRequestId(), false, "Không tìm thấy nhóm.", null);
            return;
        }
        JsonObject respData = new JsonObject();
        respData.add("group", GsonUtil.gson().toJsonTree(group));
        sendResponse(req.getRequestId(), true, "Đã rời nhóm.", respData);
        sessionManager.leaveGroupVoice(groupId, username);
        sessionManager.broadcastGroupListUpdate();
    }

    private void handleGetGroups(TcpPacket req) {
        if (!isAuthenticated(req)) {
            sendResponse(req.getRequestId(), false, "Chưa xác thực phiên.", null);
            return;
        }
        JsonObject respData = new JsonObject();
        respData.add("groups", GsonUtil.gson().toJsonTree(storage.getAllGroups()));
        sendResponse(req.getRequestId(), true, "OK", respData);
    }

    private void handleGetGroupMembers(TcpPacket req) {
        if (!isAuthenticated(req)) {
            sendResponse(req.getRequestId(), false, "Chưa xác thực phiên.", null);
            return;
        }
        String groupId = req.getGroupId();
        if (groupId == null && req.getData() != null && req.getData().has("groupId")) {
            groupId = req.getData().get("groupId").getAsString();
        }
        GroupInfo group = storage.getGroup(groupId);
        if (group == null) {
            sendResponse(req.getRequestId(), false, "Nhóm không tồn tại.", null);
            return;
        }
        List<PeerInfo> members = sessionManager.buildGroupMemberInfos(group);
        JsonObject respData = new JsonObject();
        respData.add("group", GsonUtil.gson().toJsonTree(group));
        respData.add("members", GsonUtil.gson().toJsonTree(members));
        sendResponse(req.getRequestId(), true, "OK", respData);
    }

    private void handleBlockUser(TcpPacket req) throws IOException {
        if (!isAuthenticated(req)) {
            sendResponse(req.getRequestId(), false, "Chưa xác thực phiên.", null);
            return;
        }
        JsonObject data = req.getData();
        String target = (data != null && data.has("target")) ? data.get("target").getAsString() : req.getTarget();
        if (target == null || target.isBlank()) {
            sendResponse(req.getRequestId(), false, "Thiếu tên người dùng cần chặn.", null);
            return;
        }
        if (target.trim().equalsIgnoreCase(this.username)) {
            sendResponse(req.getRequestId(), false, "Không thể tự chặn chính mình.", null);
            return;
        }
        storage.blockUser(this.username, target);
        notifyBlockStateToPeer(target.trim(), true);
        JsonObject respData = new JsonObject();
        respData.add("blockedUsers", GsonUtil.gson().toJsonTree(storage.getBlockedUsers(this.username)));
        sendResponse(req.getRequestId(), true, "Đã chặn người dùng " + target.trim(), respData);
    }

    private void handleUnblockUser(TcpPacket req) throws IOException {
        if (!isAuthenticated(req)) {
            sendResponse(req.getRequestId(), false, "Chưa xác thực phiên.", null);
            return;
        }
        JsonObject data = req.getData();
        String target = (data != null && data.has("target")) ? data.get("target").getAsString() : req.getTarget();
        if (target == null || target.isBlank()) {
            sendResponse(req.getRequestId(), false, "Thiếu tên người dùng cần bỏ chặn.", null);
            return;
        }
        storage.unblockUser(this.username, target);
        notifyBlockStateToPeer(target.trim(), false);
        JsonObject respData = new JsonObject();
        respData.add("blockedUsers", GsonUtil.gson().toJsonTree(storage.getBlockedUsers(this.username)));
        sendResponse(req.getRequestId(), true, "Đã bỏ chặn người dùng " + target.trim(), respData);
    }

    private void handleGetBlockedList(TcpPacket req) {
        if (!isAuthenticated(req)) {
            sendResponse(req.getRequestId(), false, "Chưa xác thực phiên.", null);
            return;
        }
        JsonObject respData = new JsonObject();
        respData.add("blockedUsers", GsonUtil.gson().toJsonTree(storage.getBlockedUsers(this.username)));
        sendResponse(req.getRequestId(), true, "OK", respData);
    }

    private void handleGroupVoiceJoin(TcpPacket req) {
        if (!isAuthenticated(req)) {
            sendResponse(req.getRequestId(), false, "Chưa xác thực phiên.", null);
            return;
        }
        JsonObject data = req.getData();
        String groupId = (data != null && data.has("groupId")) ? data.get("groupId").getAsString() : req.getGroupId();
        if (groupId == null || groupId.isBlank()) {
            sendResponse(req.getRequestId(), false, "Thiếu groupId.", null);
            return;
        }
        GroupInfo group = storage.getGroup(groupId);
        if (group == null) {
            sendResponse(req.getRequestId(), false, "Phòng không tồn tại.", null);
            return;
        }
        if (!group.getMembers().contains(this.username) && !group.getOwner().equalsIgnoreCase(this.username)) {
            try {
                storage.joinGroup(groupId, this.username);
                sessionManager.broadcastGroupListUpdate();
            } catch (IOException e) {
                sendResponse(req.getRequestId(), false, "Không thể tham gia phòng: " + e.getMessage(), null);
                return;
            }
        }
        List<PeerInfo> participants = filterUnblockedParticipants(sessionManager.joinGroupVoice(groupId, this.username));
        JsonObject respData = new JsonObject();
        respData.addProperty("groupId", groupId);
        respData.add("participants", GsonUtil.gson().toJsonTree(participants));
        sendResponse(req.getRequestId(), true, "Đã tham gia gọi thoại nhóm.", respData);
    }

    private void handleGroupVoiceLeave(TcpPacket req) {
        if (!isAuthenticated(req)) {
            sendResponse(req.getRequestId(), false, "Chưa xác thực phiên.", null);
            return;
        }
        JsonObject data = req.getData();
        String groupId = (data != null && data.has("groupId")) ? data.get("groupId").getAsString() : req.getGroupId();
        if (groupId == null || groupId.isBlank()) {
            sendResponse(req.getRequestId(), false, "Thiếu groupId.", null);
            return;
        }
        List<PeerInfo> participants = filterUnblockedParticipants(sessionManager.leaveGroupVoice(groupId, this.username));
        JsonObject respData = new JsonObject();
        respData.addProperty("groupId", groupId);
        respData.add("participants", GsonUtil.gson().toJsonTree(participants));
        sendResponse(req.getRequestId(), true, "Đã rời cuộc gọi nhóm.", respData);
    }

    private void handleGetGroupVoiceParticipants(TcpPacket req) {
        if (!isAuthenticated(req)) {
            sendResponse(req.getRequestId(), false, "Chưa xác thực phiên.", null);
            return;
        }
        JsonObject data = req.getData();
        String groupId = (data != null && data.has("groupId")) ? data.get("groupId").getAsString() : req.getGroupId();
        if (groupId == null || groupId.isBlank()) {
            sendResponse(req.getRequestId(), false, "Thiếu groupId.", null);
            return;
        }
        List<PeerInfo> participants = filterUnblockedParticipants(sessionManager.getGroupVoiceParticipants(groupId));
        JsonObject respData = new JsonObject();
        respData.addProperty("groupId", groupId);
        respData.add("participants", GsonUtil.gson().toJsonTree(participants));
        sendResponse(req.getRequestId(), true, "OK", respData);
    }

    private List<PeerInfo> filterUnblockedParticipants(List<PeerInfo> list) {
        if (list == null || list.isEmpty()) {
            return List.of();
        }
        List<PeerInfo> filtered = new java.util.ArrayList<>(list.size());
        for (PeerInfo peer : list) {
            if (peer != null && !storage.isBlockedEitherWay(this.username, peer.getUsername())) {
                filtered.add(peer);
            }
        }
        return filtered;
    }

    private void notifyBlockStateToPeer(String targetUsername, boolean blocked) {
        TcpPacket push = TcpPacket.push(PacketType.BLOCK_LIST_UPDATE);
        JsonObject data = new JsonObject();
        data.addProperty("byUser", this.username);
        data.addProperty("blocked", blocked);
        push.setData(data);
        sessionManager.sendPushToUsername(targetUsername, push);
    }

    private void handleClientToAdminMsg(TcpPacket req) throws IOException {
        if (!isAuthenticated(req)) {
            sendResponse(req.getRequestId(), false, "Chưa xác thực phiên.", null);
            return;
        }
        JsonObject data = req.getData();
        String content = null;
        if (data != null && data.has("content") && !data.get("content").isJsonNull()) {
            content = data.get("content").getAsString();
        } else if (req.getMessage() != null) {
            content = req.getMessage();
        }
        if (content == null || content.isBlank()) {
            sendResponse(req.getRequestId(), false, "Nội dung tin nhắn gửi Admin không được để trống.", null);
            return;
        }
        AdminChatMessage saved = storage.saveAdminMessage(this.username, "admin", content.trim(), false);
        JsonObject respData = new JsonObject();
        respData.add("adminMessage", GsonUtil.gson().toJsonTree(saved));
        sendResponse(req.getRequestId(), true, "Đã gửi tin nhắn tới Admin.", respData);
    }

    private void handleLogout(TcpPacket req) {
        String token = sessionToken != null ? sessionToken : req.getSessionToken();
        sendResponse(req.getRequestId(), true, "Đăng xuất thành công.", null);
        running = false;
        sessionManager.logoutSession(token);
    }

    private boolean isAuthenticated(TcpPacket req) {
        String token = sessionToken != null ? sessionToken : req.getSessionToken();
        SessionManager.ClientSession session = sessionManager.getSessionByToken(token);
        if (session == null || !session.isOnline()) {
            return false;
        }
        if (this.sessionToken == null) {
            this.sessionToken = token;
            this.username = session.getUsername();
        }
        return true;
    }

    private void sendResponse(String requestId, boolean success, String message, JsonObject data) {
        TcpPacket response = TcpPacket.response(requestId, success, message);
        response.setData(data);
        sendPacketSafe(response);
    }

    public boolean sendPacketSafe(TcpPacket packet) {
        if (out == null || socket.isClosed()) {
            return false;
        }
        try {
            FrameCodec.sendJsonFrame(out, packet);
            return true;
        } catch (IOException e) {
            closeSilently();
            return false;
        }
    }

    public void closeSilently() {
        running = false;
        try {
            if (!socket.isClosed()) {
                socket.close();
            }
        } catch (IOException ignored) {
        }
    }
}
