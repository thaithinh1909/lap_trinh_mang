package com.hybridp2p.server.rmi;

import com.hybridp2p.common.model.AdminChatMessage;
import com.hybridp2p.common.model.AdminLoginResult;
import com.hybridp2p.common.model.AdminOnlineUser;
import com.hybridp2p.common.model.AdminStats;
import com.hybridp2p.common.model.GroupInfo;
import com.hybridp2p.common.rmi.AdminRmiService;
import com.hybridp2p.server.session.SessionManager;
import com.hybridp2p.server.storage.JsonStorageManager;

import java.rmi.RemoteException;
import java.util.List;

/**
 * Java RMI service implementation exported on fixed port 1100 for Admin Dashboard.
 */
public class AdminRmiServiceImpl implements AdminRmiService {

    private final JsonStorageManager storage;
    private final SessionManager sessionManager;
    private final String serverLanIp;
    private final long serverStartTime;

    public AdminRmiServiceImpl(JsonStorageManager storage, SessionManager sessionManager,
                               String serverLanIp, long serverStartTime) {
        this.storage = storage;
        this.sessionManager = sessionManager;
        this.serverLanIp = serverLanIp;
        this.serverStartTime = serverStartTime;
    }

    @Override
    public boolean ping() throws RemoteException {
        return true;
    }

    @Override
    public AdminLoginResult login(String username, String password) throws RemoteException {
        if (!storage.authenticateAdmin(username, password)) {
            return new AdminLoginResult(false, null, "Sai tài khoản hoặc mật khẩu quản trị.");
        }
        String token = sessionManager.createAdminToken(username);
        return new AdminLoginResult(true, token, "Đăng nhập quản trị thành công.");
    }

    @Override
    public void logout(String adminToken) throws RemoteException {
        sessionManager.invalidateAdminToken(adminToken);
    }

    @Override
    public AdminStats getStats(String adminToken) throws RemoteException {
        requireAdmin(adminToken);
        List<AdminOnlineUser> onlineUsers = sessionManager.getAdminOnlineUsers();
        long uptimeSeconds = Math.max(0L, (System.currentTimeMillis() - serverStartTime) / 1000L);
        AdminStats stats = new AdminStats(
                storage.getTotalUserCount(),
                onlineUsers.size(),
                storage.getTotalGroupCount(),
                sessionManager.getActiveTcpConnectionCount(),
                serverLanIp,
                serverStartTime,
                uptimeSeconds
        );
        stats.setTotalBlocks(storage.getTotalBlockCount());
        return stats;
    }

    @Override
    public List<AdminOnlineUser> getOnlineUsers(String adminToken) throws RemoteException {
        requireAdmin(adminToken);
        return sessionManager.getAdminOnlineUsers();
    }

    @Override
    public List<GroupInfo> getGroups(String adminToken) throws RemoteException {
        requireAdmin(adminToken);
        return storage.getAllGroups();
    }

    @Override
    public List<String> getAllRegisteredUsernames(String adminToken) throws RemoteException {
        requireAdmin(adminToken);
        return storage.getAllRegisteredUsernames();
    }

    @Override
    public boolean kickUser(String adminToken, String username, String reason) throws RemoteException {
        requireAdmin(adminToken);
        return sessionManager.kickUser(username, reason);
    }

    @Override
    public void broadcastAnnouncement(String adminToken, String message) throws RemoteException {
        requireAdmin(adminToken);
        if (message == null || message.isBlank()) {
            throw new RemoteException("Announcement message must not be empty");
        }
        sessionManager.broadcastAdminAnnouncement(message.trim());
    }

    @Override
    public void sendDirectMessageToUser(String adminSessionToken, String targetUsername, String content) throws RemoteException {
        requireAdmin(adminSessionToken);
        if (targetUsername == null || targetUsername.isBlank() || content == null || content.isBlank()) {
            throw new RemoteException("Target username and content must not be empty");
        }
        try {
            AdminChatMessage saved = storage.saveAdminMessage("admin", targetUsername.trim(), content.trim(), true);
            sessionManager.sendDirectAdminMessageToUser(targetUsername.trim(), saved);
        } catch (Exception e) {
            throw new RemoteException("Failed to send direct message to user: " + e.getMessage(), e);
        }
    }

    @Override
    public List<AdminChatMessage> getAdminMessages(String adminSessionToken) throws RemoteException {
        requireAdmin(adminSessionToken);
        return storage.getAllAdminMessages();
    }

    private void requireAdmin(String adminToken) throws RemoteException {
        if (!sessionManager.isValidAdminToken(adminToken)) {
            throw new RemoteException("Unauthorized or expired admin session token");
        }
    }
}
