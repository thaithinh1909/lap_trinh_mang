package com.hybridp2p.server.http;

import com.hybridp2p.common.model.HttpAuthModels.AuthResponse;
import com.hybridp2p.common.model.HttpAuthModels.HealthResponse;
import com.hybridp2p.common.model.HttpAuthModels.LoginRequest;
import com.hybridp2p.common.model.HttpAuthModels.ProfileUpdateRequest;
import com.hybridp2p.common.model.HttpAuthModels.RegisterRequest;
import com.hybridp2p.common.model.UserAccount;
import com.hybridp2p.common.util.GsonUtil;
import com.hybridp2p.server.session.SessionManager;
import com.hybridp2p.server.storage.JsonStorageManager;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight HTTP REST server (port 8080) handling health checks, registration, login, and profile updates.
 */
public class HttpAuthServer {

    private final int port;
    private final String serverLanIp;
    private final JsonStorageManager storage;
    private final SessionManager sessionManager;
    private HttpServer server;
    private ExecutorService executor;

    public HttpAuthServer(int port, String serverLanIp, JsonStorageManager storage, SessionManager sessionManager) {
        this.port = port;
        this.serverLanIp = serverLanIp;
        this.storage = storage;
        this.sessionManager = sessionManager;
    }

    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);
        executor = Executors.newFixedThreadPool(16);
        server.setExecutor(executor);

        server.createContext("/api/health", this::handleHealth);
        server.createContext("/api/register", this::handleRegister);
        server.createContext("/api/login", this::handleLogin);
        server.createContext("/api/profile", this::handleProfile);

        server.start();
        System.out.println("[HTTP] Auth server listening on port " + port);
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    private void handleHealth(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, new AuthResponse(false, "Method not allowed"));
            return;
        }
        HealthResponse health = new HealthResponse("OK", "HybridP2PServer", serverLanIp, System.currentTimeMillis());
        sendJson(exchange, 200, health);
    }

    private void handleRegister(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, new AuthResponse(false, "Method not allowed"));
            return;
        }
        try {
            String body = readBody(exchange);
            RegisterRequest req = GsonUtil.fromJson(body, RegisterRequest.class);
            if (req == null || req.getUsername() == null || req.getUsername().isBlank()
                    || req.getPassword() == null || req.getPassword().isBlank()) {
                sendJson(exchange, 400, new AuthResponse(false, "Tên đăng nhập và mật khẩu không được để trống."));
                return;
            }
            UserAccount created = storage.registerUser(req.getUsername(), req.getDisplayName(), req.getPassword());
            if (created == null) {
                sendJson(exchange, 409, new AuthResponse(false, "Tên đăng nhập đã tồn tại."));
                return;
            }
            AuthResponse res = new AuthResponse(true, "Đăng ký tài khoản thành công.");
            res.setUsername(created.getUsername());
            res.setDisplayName(created.getDisplayName());
            res.setAvatarColor(created.getAvatarColor());
            res.setServerLanIp(serverLanIp);
            sendJson(exchange, 201, res);
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, new AuthResponse(false, e.getMessage()));
        } catch (Exception e) {
            sendJson(exchange, 500, new AuthResponse(false, "Lỗi máy chủ: " + e.getMessage()));
        }
    }

    private void handleLogin(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, new AuthResponse(false, "Method not allowed"));
            return;
        }
        try {
            String body = readBody(exchange);
            LoginRequest req = GsonUtil.fromJson(body, LoginRequest.class);
            if (req == null || req.getUsername() == null || req.getPassword() == null) {
                sendJson(exchange, 400, new AuthResponse(false, "Thiếu thông tin đăng nhập."));
                return;
            }
            UserAccount account = storage.authenticateUser(req.getUsername(), req.getPassword());
            if (account == null) {
                sendJson(exchange, 401, new AuthResponse(false, "Sai tên đăng nhập hoặc mật khẩu."));
                return;
            }
            String token = sessionManager.createSessionForLogin(account);
            AuthResponse res = new AuthResponse(true, "Đăng nhập thành công.");
            res.setSessionToken(token);
            res.setUsername(account.getUsername());
            res.setDisplayName(account.getDisplayName());
            res.setAvatarColor(account.getAvatarColor());
            res.setServerLanIp(serverLanIp);
            sendJson(exchange, 200, res);
        } catch (Exception e) {
            sendJson(exchange, 500, new AuthResponse(false, "Lỗi đăng nhập: " + e.getMessage()));
        }
    }

    private void handleProfile(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, new AuthResponse(false, "Method not allowed"));
            return;
        }
        try {
            String body = readBody(exchange);
            ProfileUpdateRequest req = GsonUtil.fromJson(body, ProfileUpdateRequest.class);
            String token = req != null ? req.getSessionToken() : null;
            if (token == null || token.isBlank()) {
                String authHeader = exchange.getRequestHeaders().getFirst("Authorization");
                if (authHeader != null && authHeader.startsWith("Bearer ")) {
                    token = authHeader.substring(7).trim();
                }
            }
            SessionManager.ClientSession session = sessionManager.getSessionByToken(token);
            if (session == null) {
                sendJson(exchange, 401, new AuthResponse(false, "Session token không hợp lệ hoặc đã hết hạn."));
                return;
            }
            UserAccount updated = storage.updateUserProfile(session.getUsername(),
                    req != null ? req.getDisplayName() : null,
                    req != null ? req.getAvatarColor() : null);
            if (updated == null) {
                sendJson(exchange, 404, new AuthResponse(false, "Không tìm thấy tài khoản."));
                return;
            }
            sessionManager.updateProfileInSession(token, updated.getDisplayName(), updated.getAvatarColor());
            AuthResponse res = new AuthResponse(true, "Cập nhật hồ sơ thành công.");
            res.setSessionToken(token);
            res.setUsername(updated.getUsername());
            res.setDisplayName(updated.getDisplayName());
            res.setAvatarColor(updated.getAvatarColor());
            res.setServerLanIp(serverLanIp);
            sendJson(exchange, 200, res);
        } catch (Exception e) {
            sendJson(exchange, 500, new AuthResponse(false, "Lỗi cập nhật hồ sơ: " + e.getMessage()));
        }
    }

    private String readBody(HttpExchange exchange) throws IOException {
        try (InputStream is = exchange.getRequestBody()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void sendJson(HttpExchange exchange, int statusCode, Object payload) throws IOException {
        byte[] bytes = GsonUtil.toJson(payload).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
