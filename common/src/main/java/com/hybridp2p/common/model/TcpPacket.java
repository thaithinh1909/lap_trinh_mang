package com.hybridp2p.common.model;

import com.google.gson.JsonObject;

import java.util.UUID;

/**
 * Unified JSON control envelope transmitted over TCP framing type 0x01.
 * Request/response correlation uses requestId; asynchronous server pushes leave requestId null.
 */
public class TcpPacket {
    private String type;
    private String requestId;
    private boolean success = true;
    private String message;
    private String sender;
    private String target;
    private String groupId;
    private String sessionToken;
    private long timestamp;
    private JsonObject data;

    public TcpPacket() {
        this.timestamp = System.currentTimeMillis();
    }

    public TcpPacket(String type) {
        this.type = type;
        this.timestamp = System.currentTimeMillis();
    }

    public static TcpPacket request(String type) {
        TcpPacket packet = new TcpPacket(type);
        packet.setRequestId(UUID.randomUUID().toString());
        return packet;
    }

    public static TcpPacket response(String requestId, boolean success, String message) {
        TcpPacket packet = new TcpPacket("RESPONSE");
        packet.setRequestId(requestId);
        packet.setSuccess(success);
        packet.setMessage(message);
        return packet;
    }

    public static TcpPacket push(String type) {
        TcpPacket packet = new TcpPacket(type);
        packet.setRequestId(null);
        packet.setSuccess(true);
        return packet;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public String getSender() {
        return sender;
    }

    public void setSender(String sender) {
        this.sender = sender;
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

    public String getSessionToken() {
        return sessionToken;
    }

    public void setSessionToken(String sessionToken) {
        this.sessionToken = sessionToken;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }

    public JsonObject getData() {
        return data;
    }

    public void setData(JsonObject data) {
        this.data = data;
    }

    public JsonObject ensureData() {
        if (this.data == null) {
            this.data = new JsonObject();
        }
        return this.data;
    }
}
