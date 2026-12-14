package com.hybridp2p.common.model;

import java.io.Serializable;
import java.util.Objects;

/**
 * Public peer metadata shared between Server and Clients (never contains session tokens).
 */
public class PeerInfo implements Serializable {
    private static final long serialVersionUID = 1L;

    private String username;
    private String displayName;
    private String avatarColor;
    private String ip;
    private int tcpPort;
    private int udpPort;
    private boolean online;
    private boolean lanDiscovered;

    public PeerInfo() {
    }

    public PeerInfo(String username, String displayName, String avatarColor, String ip, int tcpPort, int udpPort, boolean online) {
        this.username = username;
        this.displayName = displayName;
        this.avatarColor = avatarColor;
        this.ip = ip;
        this.tcpPort = tcpPort;
        this.udpPort = udpPort;
        this.online = online;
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

    public boolean isLanDiscovered() {
        return lanDiscovered;
    }

    public void setLanDiscovered(boolean lanDiscovered) {
        this.lanDiscovered = lanDiscovered;
    }

    public String getEffectiveDisplayName() {
        return (displayName != null && !displayName.isBlank()) ? displayName : username;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PeerInfo peerInfo)) return false;
        return Objects.equals(username, peerInfo.username);
    }

    @Override
    public int hashCode() {
        return Objects.hash(username);
    }

    @Override
    public String toString() {
        return getEffectiveDisplayName() + " (@" + username + ")";
    }
}
