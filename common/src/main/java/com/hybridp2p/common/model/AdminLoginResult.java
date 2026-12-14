package com.hybridp2p.common.model;

import java.io.Serializable;

/**
 * Result of an Admin login call over Java RMI.
 */
public class AdminLoginResult implements Serializable {
    private static final long serialVersionUID = 1L;

    private boolean success;
    private String token;
    private String message;

    public AdminLoginResult() {
    }

    public AdminLoginResult(boolean success, String token, String message) {
        this.success = success;
        this.token = token;
        this.message = message;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
