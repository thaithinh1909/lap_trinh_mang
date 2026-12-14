package com.hybridp2p.common.model;

import java.io.Serializable;

/**
 * Online user view returned to the Admin client over Java RMI.
 */
public class AdminOnlineUser implements Serializable {
    private static final long serialVersionUID = 1L;

    private String username;
    private String displayName;
    private String ip;
    private int tcpPort;
    private int udpPort;
    private long connectedAt;
    private long lastHeartbeatAt;

    public AdminOnlineUser() {
    }

    public AdminOnlineUser(String username, String displayName, String ip, int tcpPort, int udpPort,
                           long connectedAt, long lastHeartbeatAt) {
        this.username = username;
        this.displayName = displayName;
        this.ip = ip;
        this.tcpPort = tcpPort;
        this.udpPort = udpPort;
        this.connectedAt = connectedAt;
        this.lastHeartbeatAt = lastHeartbeatAt;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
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
}
