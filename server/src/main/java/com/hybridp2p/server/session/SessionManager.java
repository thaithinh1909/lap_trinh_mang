package com.hybridp2p.server.session;

import com.google.gson.JsonObject;
import com.hybridp2p.common.PacketType;
import com.hybridp2p.common.ProtocolConstants;
import com.hybridp2p.common.model.AdminChatMessage;
import com.hybridp2p.common.model.AdminOnlineUser;
import com.hybridp2p.common.model.GroupInfo;
import com.hybridp2p.common.model.PeerInfo;
import com.hybridp2p.common.model.TcpPacket;
import com.hybridp2p.common.model.UserAccount;
import com.hybridp2p.common.util.GsonUtil;
import com.hybridp2p.server.storage.JsonStorageManager;
import com.hybridp2p.server.tcp.ClientConnectionHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Manages active HTTP session tokens, online peer endpoints, heartbeat timeouts,
 * admin tokens, and asynchronous server push broadcasts.
 */
public class SessionManager {

    public static class ClientSession {
        private final String sessionToken;
        private final String username;
        private volatile String displayName;
        private volatile String avatarColor;
        private volatile String ip;
        private volatile int tcpPort;
        private volatile int udpPort;
        private volatile boolean online;
        private volatile long connectedAt;
        private volatile long lastHeartbeatAt;
        private volatile ClientConnectionHandler handler;

        public ClientSession(String sessionToken, String username, String displayName, String avatarColor) {
            this.sessionToken = sessionToken;
            this.username = username;
            this.displayName = displayName;
            this.avatarColor = avatarColor;
            this.lastHeartbeatAt = System.currentTimeMillis();
        }

        public String getSessionToken() {
            return sessionToken;
        }

        public String getUsername() {
            return username;
        }

        public String getDisplayName() {
            return displayName;
        }

        public void setDisplayName(String displayName) {
            this.displayName = displayName;
        }

        public String getAvatarColor() {
            return avatarColor;
        }

        public void setAvatarColor(String avatarColor) {
            this.avatarColor = avatarColor;
        }

        public String getIp() {
            return ip;
        }

        public void setIp(String ip) {
            this.ip = ip;
        }

        public int getTcpPort() {
            return tcpPort;
        }

        public void setTcpPort(int tcpPort) {
            this.tcpPort = tcpPort;
        }

        public int getUdpPort() {
            return udpPort;
        }

        public void setUdpPort(int udpPort) {
            this.udpPort = udpPort;
        }

        public boolean isOnline() {
            return online;
        }

        public void setOnline(boolean online) {
            this.online = online;
        }

        public long getConnectedAt() {
            return connectedAt;
        }

        public void setConnectedAt(long connectedAt) {
            this.connectedAt = connectedAt;
        }

        public long getLastHeartbeatAt() {
            return lastHeartbeatAt;
        }

        public void setLastHeartbeatAt(long lastHeartbeatAt) {
            this.lastHeartbeatAt = lastHeartbeatAt;
        }

        public ClientConnectionHandler getHandler() {
            return handler;
        }

        public void setHandler(ClientConnectionHandler handler) {
            this.handler = handler;
        }

        public PeerInfo toPeerInfo() {
            return new PeerInfo(username, displayName, avatarColor, ip, tcpPort, udpPort, online);
        }

        public AdminOnlineUser toAdminOnlineUser() {
            return new AdminOnlineUser(username, displayName, ip, tcpPort, udpPort, connectedAt, lastHeartbeatAt);
        }
    }

    private final JsonStorageManager storage;
    private final Map<String, ClientSession> sessionsByToken = new ConcurrentHashMap<>();
    private final Map<String, String> tokenByUsername = new ConcurrentHashMap<>();
    private final Map<String, String> adminSessions = new ConcurrentHashMap<>();
    private final Map<String, java.util.Set<String>> groupVoiceParticipants = new ConcurrentHashMap<>();
    private final AtomicInteger activeTcpConnections = new AtomicInteger(0);

    public SessionManager(JsonStorageManager storage) {
        this.storage = storage;
    }

    public void incrementTcpConnections() {
        activeTcpConnections.incrementAndGet();
    }

    public void decrementTcpConnections() {
        activeTcpConnections.updateAndGet(v -> Math.max(0, v - 1));
    }

    public int getActiveTcpConnectionCount() {
        return activeTcpConnections.get();
    }

    public synchronized String createSessionForLogin(UserAccount account) {
        String existingToken = tokenByUsername.remove(account.getUsername().toLowerCase());
        if (existingToken != null) {
            ClientSession oldSession = sessionsByToken.remove(existingToken);
            if (oldSession != null && oldSession.getHandler() != null) {
                TcpPacket kick = TcpPacket.push(PacketType.FORCE_KICK);
                kick.setMessage("Tài khoản đã được đăng nhập từ thiết bị hoặc phiên khác.");
                oldSession.getHandler().sendPacketSafe(kick);
                oldSession.getHandler().closeSilently();
            }
        }

        String token = UUID.randomUUID().toString();
        ClientSession session = new ClientSession(token, account.getUsername(), account.getDisplayName(), account.getAvatarColor());
        sessionsByToken.put(token, session);
        tokenByUsername.put(account.getUsername().toLowerCase(), token);
        return token;
    }

    public ClientSession getSessionByToken(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        return sessionsByToken.get(token);
    }

    public ClientSession getOnlineSessionByUsername(String username) {
        if (username == null) {
            return null;
        }
        String token = tokenByUsername.get(username.toLowerCase());
        if (token == null) {
            return null;
        }
        ClientSession session = sessionsByToken.get(token);
        return (session != null && session.isOnline()) ? session : null;
    }

    public ClientSession registerOnline(String token, String ip, int tcpPort, int udpPort, ClientConnectionHandler handler) {
        ClientSession session = sessionsByToken.get(token);
        if (session == null) {
            return null;
        }
        long now = System.currentTimeMillis();
        session.setIp(ip);
        session.setTcpPort(tcpPort);
        session.setUdpPort(udpPort);
        session.setOnline(true);
        session.setConnectedAt(now);
        session.setLastHeartbeatAt(now);
        session.setHandler(handler);
        broadcastOnlineUsers(null);
        return session;
    }

    public boolean recordHeartbeat(String token) {
        if (token == null || token.isBlank()) {
            return false;
        }
        ClientSession session = sessionsByToken.get(token);
        if (session == null) {
            return false;
        }
        session.setLastHeartbeatAt(System.currentTimeMillis());
        return true;
    }

    public void checkHeartbeatTimeouts() {
        long now = System.currentTimeMillis();
        List<ClientSession> timedOut = new ArrayList<>();
        for (ClientSession session : sessionsByToken.values()) {
            if (session.isOnline() && (now - session.getLastHeartbeatAt() > ProtocolConstants.HEARTBEAT_TIMEOUT_MS)) {
                timedOut.add(session);
            }
        }
        if (timedOut.isEmpty()) {
            return;
        }
        for (ClientSession session : timedOut) {
            System.out.println("[Heartbeat] Session timed out for user: " + session.getUsername());
            invalidateSession(session.getSessionToken(), false, null);
        }
        broadcastOnlineUsers(null);
    }

    public PeerInfo verifyPeerToken(String peerUsername, String peerToken) {
        if (peerUsername == null || peerToken == null) {
            return null;
        }
        ClientSession session = sessionsByToken.get(peerToken);
        if (session == null || !session.isOnline()) {
            return null;
        }
        if (!session.getUsername().equalsIgnoreCase(peerUsername)) {
            return null;
        }
        return session.toPeerInfo();
    }

    public void updateProfileInSession(String token, String displayName, String avatarColor) {
        ClientSession session = sessionsByToken.get(token);
        if (session != null) {
            if (displayName != null && !displayName.isBlank()) {
                session.setDisplayName(displayName);
            }
            if (avatarColor != null && !avatarColor.isBlank()) {
                session.setAvatarColor(avatarColor);
            }
            if (session.isOnline()) {
                broadcastOnlineUsers(null);
            }
        }
    }

    public void disconnectHandler(ClientConnectionHandler handler) {
        if (handler == null) {
            return;
        }
        String token = handler.getSessionToken();
        if (token == null) {
            return;
        }
        ClientSession session = sessionsByToken.get(token);
        if (session != null && session.getHandler() == handler) {
            invalidateSession(token, false, null);
            broadcastOnlineUsers(null);
        }
    }

    public boolean kickUser(String username, String reason) {
        if (username == null || username.isBlank()) {
            return false;
        }
        String token = tokenByUsername.get(username.toLowerCase());
        if (token == null) {
            return false;
        }
        ClientSession session = sessionsByToken.get(token);
        if (session == null) {
            return false;
        }
        String actualUsername = session.getUsername();
        String effectiveReason = (reason != null && !reason.isBlank()) ? reason : "Bị ngắt kết nối bởi quản trị viên.";

        ClientConnectionHandler handler = session.getHandler();
        invalidateSession(token, true, effectiveReason);

        if (handler != null) {
            TcpPacket forceKick = TcpPacket.push(PacketType.FORCE_KICK);
            forceKick.setMessage(effectiveReason);
            handler.sendPacketSafe(forceKick);
            handler.closeSilently();
        }

        // Notify all other online peers so they immediately sever P2P sockets with the kicked peer
        TcpPacket peerNotice = TcpPacket.push(PacketType.PEER_KICKED_NOTICE);
        peerNotice.setTarget(actualUsername);
        peerNotice.setMessage(effectiveReason);
        broadcastToAllOnline(peerNotice);

        broadcastOnlineUsers(actualUsername);
        return true;
    }

    public void logoutSession(String token) {
        if (token == null) {
            return;
        }
        ClientSession session = sessionsByToken.get(token);
        if (session != null) {
            ClientConnectionHandler handler = session.getHandler();
            invalidateSession(token, false, null);
            if (handler != null) {
                handler.closeSilently();
            }
            broadcastOnlineUsers(null);
        }
    }

    private void invalidateSession(String token, boolean closeAfterNotice, String reason) {
        ClientSession session = sessionsByToken.remove(token);
        if (session != null) {
            session.setOnline(false);
            tokenByUsername.remove(session.getUsername().toLowerCase(), token);
            removeFromAllGroupVoiceCalls(session.getUsername());
            if (!closeAfterNotice && session.getHandler() != null) {
                session.getHandler().closeSilently();
            }
        }
    }

    public List<PeerInfo> getOnlinePeers() {
        List<PeerInfo> result = new ArrayList<>();
        for (ClientSession session : sessionsByToken.values()) {
            if (session.isOnline()) {
                result.add(session.toPeerInfo());
            }
        }
        return result;
    }

    public List<AdminOnlineUser> getAdminOnlineUsers() {
        List<AdminOnlineUser> result = new ArrayList<>();
        for (ClientSession session : sessionsByToken.values()) {
            if (session.isOnline()) {
                result.add(session.toAdminOnlineUser());
            }
        }
        return result;
    }

    public List<PeerInfo> buildGroupMemberInfos(GroupInfo group) {
        List<PeerInfo> result = new ArrayList<>();
        if (group == null) {
            return result;
        }
        for (String memberUsername : group.getMembers()) {
            ClientSession online = getOnlineSessionByUsername(memberUsername);
            if (online != null) {
                result.add(online.toPeerInfo());
            } else {
                UserAccount acc = storage.getUser(memberUsername);
                String display = acc != null ? acc.getDisplayName() : memberUsername;
                String color = acc != null ? acc.getAvatarColor() : "#6B7280";
                result.add(new PeerInfo(memberUsername, display, color, null, 0, 0, false));
            }
        }
        return result;
    }

    public void broadcastOnlineUsers(String kickedUsername) {
        TcpPacket push = TcpPacket.push(PacketType.ONLINE_LIST_UPDATE);
        JsonObject data = new JsonObject();
        data.add("users", GsonUtil.gson().toJsonTree(getOnlinePeers()));
        if (kickedUsername != null) {
            data.addProperty("kickedUsername", kickedUsername);
        }
        push.setData(data);
        broadcastToAllOnline(push);
    }

    public void broadcastGroupListUpdate() {
        TcpPacket push = TcpPacket.push(PacketType.GROUP_LIST_UPDATE);
        JsonObject data = new JsonObject();
        data.add("groups", GsonUtil.gson().toJsonTree(storage.getAllGroups()));
        push.setData(data);
        broadcastToAllOnline(push);
    }

    public List<PeerInfo> joinGroupVoice(String groupId, String username) {
        if (groupId == null || groupId.isBlank() || username == null || username.isBlank()) {
            return List.of();
        }
        String normalizedUser = username.toLowerCase();
        ClientSession online = getOnlineSessionByUsername(username);
        if (online == null) {
            return List.of();
        }
        groupVoiceParticipants
                .computeIfAbsent(groupId, k -> ConcurrentHashMap.newKeySet())
                .add(normalizedUser);
        broadcastGroupVoiceUpdate(groupId);
        return getGroupVoiceParticipants(groupId);
    }

    public List<PeerInfo> leaveGroupVoice(String groupId, String username) {
        if (groupId == null || groupId.isBlank() || username == null || username.isBlank()) {
            return List.of();
        }
        java.util.Set<String> set = groupVoiceParticipants.get(groupId);
        if (set != null) {
            set.remove(username.toLowerCase());
            if (set.isEmpty()) {
                groupVoiceParticipants.remove(groupId, set);
            }
            broadcastGroupVoiceUpdate(groupId);
        }
        return getGroupVoiceParticipants(groupId);
    }

    public List<PeerInfo> getGroupVoiceParticipants(String groupId) {
        if (groupId == null || groupId.isBlank()) {
            return List.of();
        }
        java.util.Set<String> set = groupVoiceParticipants.get(groupId);
        if (set == null || set.isEmpty()) {
            return List.of();
        }
        List<PeerInfo> result = new ArrayList<>();
        for (String uname : new ArrayList<>(set)) {
            ClientSession s = getOnlineSessionByUsername(uname);
            if (s != null) {
                result.add(s.toPeerInfo());
            } else {
                set.remove(uname);
            }
        }
        return result;
    }

    private void removeFromAllGroupVoiceCalls(String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        String key = username.toLowerCase();
        for (Map.Entry<String, java.util.Set<String>> entry : groupVoiceParticipants.entrySet()) {
            if (entry.getValue().remove(key)) {
                if (entry.getValue().isEmpty()) {
                    groupVoiceParticipants.remove(entry.getKey(), entry.getValue());
                }
                broadcastGroupVoiceUpdate(entry.getKey());
            }
        }
    }

    private void broadcastGroupVoiceUpdate(String groupId) {
        TcpPacket push = TcpPacket.push(PacketType.GROUP_VOICE_UPDATE);
        JsonObject data = new JsonObject();
        data.addProperty("groupId", groupId);
        data.add("participants", GsonUtil.gson().toJsonTree(getGroupVoiceParticipants(groupId)));
        push.setData(data);
        broadcastToAllOnline(push);
    }

    public int broadcastAdminAnnouncement(String message) {
        TcpPacket push = TcpPacket.push(PacketType.ADMIN_ANNOUNCEMENT);
        push.setMessage(message);
        JsonObject data = new JsonObject();
        data.addProperty("sender", "Administrator");
        data.addProperty("message", message);
        data.addProperty("timestamp", System.currentTimeMillis());
        push.setData(data);
        int delivered = 0;
        for (ClientSession session : sessionsByToken.values()) {
            if (session.isOnline() && session.getHandler() != null && session.getHandler().sendPacketSafe(push)) {
                delivered++;
            }
        }
        return delivered;
    }

    public boolean sendPushToUsername(String username, TcpPacket packet) {
        ClientSession session = getOnlineSessionByUsername(username);
        if (session != null && session.getHandler() != null) {
            return session.getHandler().sendPacketSafe(packet);
        }
        return false;
    }

    public boolean sendDirectAdminMessageToUser(String targetUsername, AdminChatMessage msg) {
        if (targetUsername == null || targetUsername.isBlank() || msg == null) {
            return false;
        }
        TcpPacket push = TcpPacket.push(PacketType.ADMIN_DIRECT_MSG);
        push.setSender("admin");
        push.setTarget(targetUsername.trim());
        push.setMessage(msg.getContent());
        push.setTimestamp(msg.getTimestamp());
        JsonObject data = push.ensureData();
        data.add("adminMessage", GsonUtil.gson().toJsonTree(msg));
        return sendPushToUsername(targetUsername.trim(), push);
    }

    private void broadcastToAllOnline(TcpPacket packet) {
        for (ClientSession session : sessionsByToken.values()) {
            if (session.isOnline() && session.getHandler() != null) {
                session.getHandler().sendPacketSafe(packet);
            }
        }
    }

    public String createAdminToken(String username) {
        String token = UUID.randomUUID().toString();
        adminSessions.put(token, username);
        return token;
    }

    public boolean isValidAdminToken(String token) {
        return token != null && adminSessions.containsKey(token);
    }

    public void invalidateAdminToken(String token) {
        if (token != null) {
            adminSessions.remove(token);
        }
    }
}
