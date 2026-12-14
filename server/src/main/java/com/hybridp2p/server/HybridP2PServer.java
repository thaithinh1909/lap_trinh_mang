package com.hybridp2p.server;

import com.hybridp2p.common.ProtocolConstants;
import com.hybridp2p.common.rmi.AdminRmiService;
import com.hybridp2p.common.util.ConfigUtil;
import com.hybridp2p.common.util.NetworkUtil;
import com.hybridp2p.server.http.HttpAuthServer;
import com.hybridp2p.server.rmi.AdminRmiServiceImpl;
import com.hybridp2p.server.session.SessionManager;
import com.hybridp2p.server.storage.JsonStorageManager;
import com.hybridp2p.server.tcp.TcpControlServer;
import com.hybridp2p.server.udp.UdpHeartbeatServer;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.rmi.NoSuchObjectException;
import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.Properties;

/**
 * Coordinates lifecycle of HTTP (8080), TCP Control (8888), UDP Heartbeat (9999),
 * and Java RMI (Registry 1099, Export 1100) services.
 */
public class HybridP2PServer {

    private final Path dataDir;
    private final int httpPort;
    private final int tcpPort;
    private final int udpHeartbeatPort;
    private final int rmiRegistryPort;
    private final int rmiExportPort;

    private String serverLanIp;
    private JsonStorageManager storage;
    private SessionManager sessionManager;
    private HttpAuthServer httpServer;
    private TcpControlServer tcpServer;
    private UdpHeartbeatServer udpHeartbeatServer;
    private Registry rmiRegistry;
    private AdminRmiServiceImpl rmiServiceImpl;
    private volatile boolean running;

    public HybridP2PServer() {
        this(Paths.get("data"),
                ProtocolConstants.HTTP_PORT,
                ProtocolConstants.TCP_SERVER_PORT,
                ProtocolConstants.UDP_HEARTBEAT_PORT,
                ProtocolConstants.RMI_REGISTRY_PORT,
                ProtocolConstants.RMI_EXPORT_PORT);
    }

    public HybridP2PServer(Path dataDir, int httpPort, int tcpPort, int udpHeartbeatPort,
                           int rmiRegistryPort, int rmiExportPort) {
        this.dataDir = dataDir;
        this.httpPort = httpPort;
        this.tcpPort = tcpPort;
        this.udpHeartbeatPort = udpHeartbeatPort;
        this.rmiRegistryPort = rmiRegistryPort;
        this.rmiExportPort = rmiExportPort;
    }

    public synchronized void start() throws IOException {
        if (running) {
            return;
        }
        Properties props = ConfigUtil.load("server.properties");
        String configuredIp = props.getProperty("server.ip", "").trim();
        if (configuredIp.isEmpty() || "auto".equalsIgnoreCase(configuredIp)) {
            serverLanIp = NetworkUtil.detectLanIp();
        } else {
            serverLanIp = configuredIp;
        }

        // Must set java.rmi.server.hostname BEFORE creating RMI Registry / exporting objects
        System.setProperty("java.rmi.server.hostname", serverLanIp);

        long startTime = System.currentTimeMillis();
        storage = new JsonStorageManager(dataDir);
        sessionManager = new SessionManager(storage);

        httpServer = new HttpAuthServer(httpPort, serverLanIp, storage, sessionManager);
        httpServer.start();

        tcpServer = new TcpControlServer(tcpPort, storage, sessionManager, serverLanIp);
        tcpServer.start();

        udpHeartbeatServer = new UdpHeartbeatServer(udpHeartbeatPort, sessionManager);
        udpHeartbeatServer.start();

        startRmi(startTime);

        running = true;
        System.out.println("============================================================");
        System.out.println("  HYBRID P2P SERVER STARTED SUCCESSFULLY");
        System.out.println("  LAN IP            : " + serverLanIp);
        System.out.println("  HTTP Auth API     : http://" + serverLanIp + ":" + httpPort);
        System.out.println("  TCP Control       : " + serverLanIp + ":" + tcpPort);
        System.out.println("  UDP Heartbeat     : " + serverLanIp + ":" + udpHeartbeatPort);
        System.out.println("  RMI Registry/Obj  : " + serverLanIp + ":" + rmiRegistryPort + " / export=" + rmiExportPort);
        System.out.println("  Data Directory    : " + dataDir.toAbsolutePath());
        System.out.println("============================================================");
    }

    private void startRmi(long startTime) throws RemoteException {
        rmiServiceImpl = new AdminRmiServiceImpl(storage, sessionManager, serverLanIp, startTime);
        AdminRmiService stub = (AdminRmiService) UnicastRemoteObject.exportObject(rmiServiceImpl, rmiExportPort);
        try {
            rmiRegistry = LocateRegistry.createRegistry(rmiRegistryPort);
        } catch (RemoteException e) {
            // Reuse existing registry in same JVM (e.g. during tests) if port is already open locally
            rmiRegistry = LocateRegistry.getRegistry(rmiRegistryPort);
        }
        rmiRegistry.rebind(ProtocolConstants.RMI_SERVICE_NAME, stub);
        System.out.println("[RMI] Registry on port " + rmiRegistryPort + ", object exported on port "
                + rmiExportPort + " with hostname=" + serverLanIp);
    }

    public synchronized void stop() {
        if (!running) {
            return;
        }
        running = false;
        if (udpHeartbeatServer != null) {
            udpHeartbeatServer.stop();
        }
        if (tcpServer != null) {
            tcpServer.stop();
        }
        if (httpServer != null) {
            httpServer.stop();
        }
        if (rmiRegistry != null) {
            try {
                rmiRegistry.unbind(ProtocolConstants.RMI_SERVICE_NAME);
            } catch (RemoteException | NotBoundException ignored) {
            }
        }
        if (rmiServiceImpl != null) {
            try {
                UnicastRemoteObject.unexportObject(rmiServiceImpl, true);
            } catch (NoSuchObjectException ignored) {
            }
        }
        if (rmiRegistry != null) {
            try {
                UnicastRemoteObject.unexportObject(rmiRegistry, true);
            } catch (NoSuchObjectException ignored) {
            }
        }
        System.out.println("[Server] Stopped cleanly.");
    }

    public String getServerLanIp() {
        return serverLanIp;
    }

    public JsonStorageManager getStorage() {
        return storage;
    }

    public SessionManager getSessionManager() {
        return sessionManager;
    }

    public boolean isRunning() {
        return running;
    }
}
