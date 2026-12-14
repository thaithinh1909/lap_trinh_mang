package com.hybridp2p.common.model;

import java.io.Serializable;

/**
 * Persistent user account record stored in data/users.json.
 */
public class UserAccount implements Serializable {
    private static final long serialVersionUID = 1L;

    private String username;
    private String displayName;
    private String avatarColor;
    private String passwordHash;
    private String salt;

    public UserAccount() {
    }

    public UserAccount(String username, String displayName, String avatarColor, String passwordHash, String salt) {
        this.username = username;
        this.displayName = displayName;
        this.avatarColor = avatarColor;
        this.passwordHash = passwordHash;
        this.salt = salt;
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

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public String getSalt() {
        return salt;
    }

    public void setSalt(String salt) {
        this.salt = salt;
    }
}
