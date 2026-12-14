package com.hybridp2p.common.model;

import java.io.Serializable;

/**
 * Direct bidirectional support message exchanged between a Client and Administrator
 * (Client <-> TCP Server 8888 <-> Java RMI <-> Admin Dashboard).
 */
public class AdminChatMessage implements Serializable {

    private static final long serialVersionUID = 1L;

    private String id;
    private String sender;
    private String receiver;
    private String content;
    private long timestamp;
    private boolean fromAdmin;

    public AdminChatMessage() {
    }

    public AdminChatMessage(String id, String sender, String receiver, String content, long timestamp, boolean fromAdmin) {
        this.id = id;
        this.sender = sender;
        this.receiver = receiver;
        this.content = content;
        this.timestamp = timestamp;
        this.fromAdmin = fromAdmin;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getSender() {
        return sender;
    }

    public void setSender(String sender) {
        this.sender = sender;
    }

    public String getReceiver() {
        return receiver;
    }

    public void setReceiver(String receiver) {
        this.receiver = receiver;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }

    public boolean isFromAdmin() {
        return fromAdmin;
    }

    public void setFromAdmin(boolean fromAdmin) {
        this.fromAdmin = fromAdmin;
    }
}
