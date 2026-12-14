package com.hybridp2p.common.model;

/**
 * Lightweight UDP JSON signaling packet for Heartbeat, Typing indicator, and UDP Benchmark.
 */
public class UdpSignalPacket {
    public static final String TYPE_HEARTBEAT = "HEARTBEAT";
    public static final String TYPE_TYPING = "TYPING";
    public static final String TYPE_BENCHMARK_PING = "BENCHMARK_PING";
    public static final String TYPE_BENCHMARK_PONG = "BENCHMARK_PONG";

    private String type;
    private String username;
    private String sessionToken;
    private String target;
    private String groupId;
    private boolean typing;
    private int seq;
    private long timestamp;
    private int replyPort;
    private String padding;

    public UdpSignalPacket() {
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

    public String getSessionToken() {
        return sessionToken;
    }

    public void setSessionToken(String sessionToken) {
        this.sessionToken = sessionToken;
    }

    public String getTarget() {
        return target;
    }

    public void setTarget(String target) {
        this.target = target;
    }

    public String getGroupId() {
        return groupId;
    }

    public void setGroupId(String groupId) {
        this.groupId = groupId;
    }

    public boolean isTyping() {
        return typing;
    }

    public void setTyping(boolean typing) {
        this.typing = typing;
    }

    public int getSeq() {
        return seq;
    }

    public void setSeq(int seq) {
        this.seq = seq;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }

    public int getReplyPort() {
        return replyPort;
    }

    public void setReplyPort(int replyPort) {
        this.replyPort = replyPort;
    }

    public String getPadding() {
        return padding;
    }

    public void setPadding(String padding) {
        this.padding = padding;
    }
}
