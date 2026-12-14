package com.hybridp2p.common.model;

/**
 * UDP LAN broadcast discovery request/response packet.
 * Reply is always sent unicast back to replyPort on the requester's dynamic UDP port.
 */
public class UdpDiscoveryPacket {
    public static final String TYPE_REQUEST = "DISCOVER_REQUEST";
    public static final String TYPE_RESPONSE = "DISCOVER_RESPONSE";

    private String type;
    private String username;
    private String displayName;
    private String avatarColor;
    private String ip;
    private int tcpPort;
    private int udpPort;
    private int replyPort;
    private long timestamp;

    public UdpDiscoveryPacket() {
        this.timestamp = System.currentTimeMillis();
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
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

    public int getReplyPort() {
        return replyPort;
    }

    public void setReplyPort(int replyPort) {
        this.replyPort = replyPort;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }
}
