package com.hybridp2p.admin.net;

import com.hybridp2p.common.ProtocolConstants;
import com.hybridp2p.common.model.AdminChatMessage;
import com.hybridp2p.common.model.AdminLoginResult;
import com.hybridp2p.common.model.AdminOnlineUser;
import com.hybridp2p.common.model.AdminStats;
import com.hybridp2p.common.model.GroupInfo;
import com.hybridp2p.common.rmi.AdminRmiService;

import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.util.List;

/**
 * RMI client wrapper communicating with the Server's exported AdminRmiService (1099/1100).
 */
public class AdminRmiClient {

    private String serverIp;
    private String adminToken;
    private String adminUsername;
    private AdminRmiService service;

    public boolean testConnection(String serverIp) throws RemoteException, NotBoundException {
        AdminRmiService remote = lookup(serverIp);
        return remote.ping();
    }

    public AdminLoginResult login(String serverIp, String username, String password)
            throws RemoteException, NotBoundException {
        AdminRmiService remote = lookup(serverIp);
        AdminLoginResult result = remote.login(username, password);
        if (result != null && result.isSuccess()) {
            this.serverIp = serverIp.trim();
            this.service = remote;
            this.adminToken = result.getToken();
            this.adminUsername = username.trim();
        }
        return result;
    }

    public void logout() {
        if (service != null && adminToken != null) {
            try {
                service.logout(adminToken);
            } catch (RemoteException ignored) {
            }
        }
        adminToken = null;
        service = null;
    }

    public AdminStats getStats() throws RemoteException {
        ensureConnected();
        return service.getStats(adminToken);
    }

    public List<AdminOnlineUser> getOnlineUsers() throws RemoteException {
        ensureConnected();
        return service.getOnlineUsers(adminToken);
    }

    public List<GroupInfo> getGroups() throws RemoteException {
        ensureConnected();
        return service.getGroups(adminToken);
    }

    public List<String> getAllRegisteredUsernames() throws RemoteException {
        ensureConnected();
        return service.getAllRegisteredUsernames(adminToken);
    }

    public boolean kickUser(String username, String reason) throws RemoteException {
        ensureConnected();
        return service.kickUser(adminToken, username, reason);
    }

    public void broadcastAnnouncement(String message) throws RemoteException {
        ensureConnected();
        service.broadcastAnnouncement(adminToken, message);
    }

    public void sendDirectMessageToUser(String targetUsername, String content) throws RemoteException {
        ensureConnected();
        service.sendDirectMessageToUser(adminToken, targetUsername, content);
    }

    public List<AdminChatMessage> getAdminMessages() throws RemoteException {
        ensureConnected();
        return service.getAdminMessages(adminToken);
    }

    public String getServerIp() {
        return serverIp;
    }

    public String getAdminUsername() {
        return adminUsername;
    }

    private AdminRmiService lookup(String ip) throws RemoteException, NotBoundException {
        if (ip == null || ip.isBlank()) {
            throw new RemoteException("Vui lòng nhập địa chỉ IP Server.");
        }
        Registry registry = LocateRegistry.getRegistry(ip.trim(), ProtocolConstants.RMI_REGISTRY_PORT);
        return (AdminRmiService) registry.lookup(ProtocolConstants.RMI_SERVICE_NAME);
    }

    private void ensureConnected() throws RemoteException {
        if (service == null || adminToken == null) {
            throw new RemoteException("Chưa kết nối hoặc phiên quản trị đã hết hạn.");
        }
    }
}
