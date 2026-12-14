package com.hybridp2p.common.model;

/**
 * HTTP REST JSON DTOs for authentication and profile management.
 */
public final class HttpAuthModels {

    private HttpAuthModels() {
    }

    public static class RegisterRequest {
        private String username;
        private String displayName;
        private String password;

        public RegisterRequest() {
        }

        public RegisterRequest(String username, String displayName, String password) {
            this.username = username;
            this.displayName = displayName;
            this.password = password;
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

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }
    }

    public static class LoginRequest {
        private String username;
        private String password;

        public LoginRequest() {
        }

        public LoginRequest(String username, String password) {
            this.username = username;
            this.password = password;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }
    }

    public static class ProfileUpdateRequest {
        private String sessionToken;
        private String displayName;
        private String avatarColor;

        public ProfileUpdateRequest() {
        }

        public ProfileUpdateRequest(String sessionToken, String displayName, String avatarColor) {
            this.sessionToken = sessionToken;
            this.displayName = displayName;
            this.avatarColor = avatarColor;
        }

        public String getSessionToken() {
            return sessionToken;
        }

        public void setSessionToken(String sessionToken) {
            this.sessionToken = sessionToken;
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
    }

    public static class AuthResponse {
        private boolean success;
        private String message;
        private String sessionToken;
        private String username;
        private String displayName;
        private String avatarColor;
        private String serverLanIp;

        public AuthResponse() {
        }

        public AuthResponse(boolean success, String message) {
            this.success = success;
            this.message = message;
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

        public String getSessionToken() {
            return sessionToken;
        }

        public void setSessionToken(String sessionToken) {
            this.sessionToken = sessionToken;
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

        public String getServerLanIp() {
            return serverLanIp;
        }

        public void setServerLanIp(String serverLanIp) {
            this.serverLanIp = serverLanIp;
        }
    }

    public static class HealthResponse {
        private String status;
        private String service;
        private String lanIp;
        private long timestamp;

        public HealthResponse() {
        }

        public HealthResponse(String status, String service, String lanIp, long timestamp) {
            this.status = status;
            this.service = service;
            this.lanIp = lanIp;
            this.timestamp = timestamp;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }

        public String getService() {
            return service;
        }

        public void setService(String service) {
            this.service = service;
        }

        public String getLanIp() {
            return lanIp;
        }

        public void setLanIp(String lanIp) {
            this.lanIp = lanIp;
        }

        public long getTimestamp() {
            return timestamp;
        }

        public void setTimestamp(long timestamp) {
            this.timestamp = timestamp;
        }
    }
}
