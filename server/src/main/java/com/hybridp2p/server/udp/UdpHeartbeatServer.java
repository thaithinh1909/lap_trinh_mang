package com.hybridp2p.server.udp;

import com.hybridp2p.common.ProtocolConstants;
import com.hybridp2p.common.model.UdpSignalPacket;
import com.hybridp2p.common.util.GsonUtil;
import com.hybridp2p.server.session.SessionManager;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * UDP Heartbeat listener on port 9999. Identifies sessions via sessionToken
 * and expires sessions missing heartbeats for > 10 seconds.
 */
public class UdpHeartbeatServer {

    private final int port;
    private final SessionManager sessionManager;
    private DatagramSocket socket;
    private Thread listenerThread;
    private ScheduledExecutorService timeoutScheduler;
    private volatile boolean running;

    public UdpHeartbeatServer(int port, SessionManager sessionManager) {
        this.port = port;
        this.sessionManager = sessionManager;
    }

    public void start() throws IOException {
        socket = new DatagramSocket(port);
        running = true;

        listenerThread = new Thread(this::listenLoop, "server-udp-heartbeat");
        listenerThread.start();

        timeoutScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "server-heartbeat-sweeper");
            t.setDaemon(true);
            return t;
        });
        timeoutScheduler.scheduleAtFixedRate(
                sessionManager::checkHeartbeatTimeouts,
                ProtocolConstants.HEARTBEAT_CHECK_INTERVAL_MS,
                ProtocolConstants.HEARTBEAT_CHECK_INTERVAL_MS,
                TimeUnit.MILLISECONDS
        );
        System.out.println("[UDP] Heartbeat listener active on port " + port);
    }

    private void listenLoop() {
        byte[] buffer = new byte[2048];
        while (running && !socket.isClosed()) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                socket.receive(packet);
                String json = new String(packet.getData(), packet.getOffset(), packet.getLength(), StandardCharsets.UTF_8);
                UdpSignalPacket signal = GsonUtil.fromJson(json, UdpSignalPacket.class);
                if (signal != null && UdpSignalPacket.TYPE_HEARTBEAT.equals(signal.getType())) {
                    sessionManager.recordHeartbeat(signal.getSessionToken());
                }
            } catch (IOException e) {
                if (running) {
                    System.err.println("[UDP] Heartbeat receive error: " + e.getMessage());
                }
            } catch (Exception ignored) {
                // Ignore malformed datagrams
            }
        }
    }

    public void stop() {
        running = false;
        if (timeoutScheduler != null) {
            timeoutScheduler.shutdownNow();
        }
        if (socket != null && !socket.isClosed()) {
            socket.close();
        }
    }
}
