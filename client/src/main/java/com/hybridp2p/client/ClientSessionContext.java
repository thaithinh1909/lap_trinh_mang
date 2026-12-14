package com.hybridp2p.client;

import com.hybridp2p.common.model.PeerInfo;
import com.hybridp2p.common.util.ConfigUtil;
import com.hybridp2p.common.util.NetworkUtil;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * Holds authenticated user state, dynamic P2P ports, and persisted client configuration.
 */
public class ClientSessionContext {

    public static final String CONFIG_FILE = "client-config.properties";

    private String serverIp;
    private String username;
    private volatile String displayName;
    private volatile String avatarColor;
    private String sessionToken;
    private String lanIp;
    private int peerTcpPort;
    private int peerUdpPort;
    private Path downloadDir;
    private final Properties config;
    private final java.util.Set<String> blockedUsers = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.Set<String> blockedByUsers = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public ClientSessionContext() {
        this.config = ConfigUtil.load(CONFIG_FILE);
        this.lanIp = NetworkUtil.detectLanIp();
    }

    public String getServerIp() {
        return serverIp;
    }

    public void setServerIp(String serverIp) {
        this.serverIp = serverIp;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
        String customDir = config.getProperty("download.dir", "").trim();
        if (!customDir.isEmpty()) {
            this.downloadDir = Paths.get(customDir, username);
        } else {
            this.downloadDir = Paths.get("downloads", username);
        }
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

    public String getSessionToken() {
        return sessionToken;
    }

    public void setSessionToken(String sessionToken) {
        this.sessionToken = sessionToken;
    }

    public String getLanIp() {
        return lanIp;
    }

    public void setLanIp(String lanIp) {
        this.lanIp = lanIp;
    }

    public int getPeerTcpPort() {
        return peerTcpPort;
    }

    public void setPeerTcpPort(int peerTcpPort) {
        this.peerTcpPort = peerTcpPort;
    }

    public int getPeerUdpPort() {
        return peerUdpPort;
    }

    public void setPeerUdpPort(int peerUdpPort) {
        this.peerUdpPort = peerUdpPort;
    }

    public Path getDownloadDir() {
        if (downloadDir == null) {
            return Paths.get("downloads", username != null ? username : "default");
        }
        return downloadDir;
    }

    public Path getImagesDir() {
        return getDownloadDir().resolve("images");
    }

    public Path getHistoryDir() {
        return Paths.get("client-data");
    }

    public void setBlockedUsers(java.util.Collection<String> list) {
        blockedUsers.clear();
        if (list != null) {
            for (String u : list) {
                if (u != null && !u.isBlank()) {
                    blockedUsers.add(u.trim().toLowerCase());
                }
            }
        }
    }

    public void addBlockedUser(String username) {
        if (username != null && !username.isBlank()) {
            blockedUsers.add(username.trim().toLowerCase());
        }
    }

    public void removeBlockedUser(String username) {
        if (username != null && !username.isBlank()) {
            blockedUsers.remove(username.trim().toLowerCase());
        }
    }

    public boolean isBlocked(String username) {
        return username != null && blockedUsers.contains(username.trim().toLowerCase());
    }

    public void setBlockedByUser(String username, boolean blocked) {
        if (username == null || username.isBlank()) {
            return;
        }
        String key = username.trim().toLowerCase();
        if (blocked) {
            blockedByUsers.add(key);
        } else {
            blockedByUsers.remove(key);
        }
    }

    public boolean isBlockedEitherWayLocal(String username) {
        if (username == null || username.isBlank()) {
            return false;
        }
        String key = username.trim().toLowerCase();
        return blockedUsers.contains(key) || blockedByUsers.contains(key);
    }

    public java.util.Set<String> getBlockedUsersSnapshot() {
        return new java.util.LinkedHashSet<>(blockedUsers);
    }

    public Properties getConfig() {
        return config;
    }

    public void saveConfig() {
        if (serverIp != null) {
            config.setProperty("server.ip", serverIp);
        }
        if (username != null) {
            config.setProperty("last.username", username);
        }
        ConfigUtil.save(CONFIG_FILE, config, "Hybrid P2P Client Configuration");
    }

    public PeerInfo toSelfPeerInfo() {
        return new PeerInfo(username, displayName, avatarColor, lanIp, peerTcpPort, peerUdpPort, true);
    }
}
