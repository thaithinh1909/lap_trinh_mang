package com.hybridp2p.client.net;

import com.hybridp2p.common.ProtocolConstants;
import com.hybridp2p.common.model.HttpAuthModels.AuthResponse;
import com.hybridp2p.common.model.HttpAuthModels.HealthResponse;
import com.hybridp2p.common.model.HttpAuthModels.LoginRequest;
import com.hybridp2p.common.model.HttpAuthModels.ProfileUpdateRequest;
import com.hybridp2p.common.model.HttpAuthModels.RegisterRequest;
import com.hybridp2p.common.util.GsonUtil;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * HTTP REST client communicating with Server port 8080 for health check, registration, login, and profile update.
 */
public class HttpAuthClient {

    private final HttpClient httpClient;

    public HttpAuthClient() {
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    public HealthResponse checkHealth(String serverIp) throws IOException, InterruptedException {
        String url = buildUrl(serverIp, "/api/health");
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() != 200) {
            throw new IOException("HTTP " + resp.statusCode() + ": " + resp.body());
        }
        return GsonUtil.fromJson(resp.body(), HealthResponse.class);
    }

    public AuthResponse register(String serverIp, String username, String displayName, String password)
            throws IOException, InterruptedException {
        String url = buildUrl(serverIp, "/api/register");
        String body = GsonUtil.toJson(new RegisterRequest(username, displayName, password));
        return postJson(url, body);
    }

    public AuthResponse login(String serverIp, String username, String password)
            throws IOException, InterruptedException {
        String url = buildUrl(serverIp, "/api/login");
        String body = GsonUtil.toJson(new LoginRequest(username, password));
        return postJson(url, body);
    }

    public AuthResponse updateProfile(String serverIp, String sessionToken, String displayName, String avatarColor)
            throws IOException, InterruptedException {
        String url = buildUrl(serverIp, "/api/profile");
        String body = GsonUtil.toJson(new ProfileUpdateRequest(sessionToken, displayName, avatarColor));
        return postJson(url, body);
    }

    private AuthResponse postJson(String url, String jsonBody) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/json; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        AuthResponse parsed = GsonUtil.fromJson(resp.body(), AuthResponse.class);
        if (parsed == null) {
            throw new IOException("Server returned empty response (HTTP " + resp.statusCode() + ")");
        }
        return parsed;
    }

    private String buildUrl(String serverIp, String path) {
        if (serverIp == null || serverIp.isBlank()) {
            throw new IllegalArgumentException("Địa chỉ IP Server không được để trống.");
        }
        return "http://" + serverIp.trim() + ":" + ProtocolConstants.HTTP_PORT + path;
    }
}
