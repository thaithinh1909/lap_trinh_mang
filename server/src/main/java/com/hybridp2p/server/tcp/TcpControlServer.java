package com.hybridp2p.server.tcp;

import com.hybridp2p.server.session.SessionManager;
import com.hybridp2p.server.storage.JsonStorageManager;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Central TCP control server listening on port 8888.
 */
public class TcpControlServer {

    private final int port;
    private final JsonStorageManager storage;
    private final SessionManager sessionManager;
    private final String serverLanIp;

    private ServerSocket serverSocket;
    private ExecutorService clientPool;
    private Thread acceptThread;
    private volatile boolean running;

    public TcpControlServer(int port, JsonStorageManager storage, SessionManager sessionManager, String serverLanIp) {
        this.port = port;
        this.storage = storage;
        this.sessionManager = sessionManager;
        this.serverLanIp = serverLanIp;
    }

    public void start() throws IOException {
        serverSocket = new ServerSocket(port);
        clientPool = Executors.newCachedThreadPool();
        running = true;

        acceptThread = new Thread(this::acceptLoop, "server-tcp-8888");
        acceptThread.start();
        System.out.println("[TCP] Control server listening on port " + port);
    }

    private void acceptLoop() {
        while (running && !serverSocket.isClosed()) {
            try {
                Socket clientSocket = serverSocket.accept();
                ClientConnectionHandler handler = new ClientConnectionHandler(
                        clientSocket, storage, sessionManager, serverLanIp);
                clientPool.submit(handler);
            } catch (IOException e) {
                if (running) {
                    System.err.println("[TCP] Accept error: " + e.getMessage());
                }
            }
        }
    }

    public void stop() {
        running = false;
        if (serverSocket != null && !serverSocket.isClosed()) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
        }
        if (clientPool != null) {
            clientPool.shutdownNow();
        }
    }
}
