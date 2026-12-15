package com.hybridp2p.client.net;

import com.hybridp2p.client.ClientSessionContext;
import com.hybridp2p.common.ProtocolConstants;
import com.hybridp2p.common.model.PeerInfo;
import com.hybridp2p.common.model.UdpDiscoveryPacket;
import com.hybridp2p.common.model.UdpSignalPacket;
import com.hybridp2p.common.util.GsonUtil;
import com.hybridp2p.common.util.NetworkUtil;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Manages client UDP channels:
 * 1) Dynamic UDP socket: sends heartbeats to Server:9999, receives unicast LAN discovery replies,
 *    receives/sends typing indicators, UDP benchmark pings/pongs, and real-time 652-byte PCM voice frames.
 * 2) Shared discovery socket on port 9998 (setReuseAddress(true)): listens for LAN broadcast discovery requests
 *    and replies directly (unicast) to the requester's dynamic replyPort.
 */
public class ClientUdpService {

    @FunctionalInterface
    public interface VoicePacketListener {
        void onVoicePacket(int seq, long timestamp, byte[] pcmData, InetAddress senderAddress, int senderPort);
    }

    @FunctionalInterface
    public interface GroupVoicePacketListener {
        void onGroupVoicePacket(String groupId, String senderUsername, int seq, long timestamp, byte[] pcmData);
    }

    @FunctionalInterface
    public interface VideoFragmentListener {
        void onVideoFragment(int frameId, int chunkIndex, int totalChunks,
                             byte[] payload, InetAddress senderAddress, int senderPort);
    }

    @FunctionalInterface
    public interface TypingListener {
        void onTyping(String username, String groupId, boolean typing);
    }

    private final ClientSessionContext context;
    private DatagramSocket dynamicSocket;
    private DatagramSocket discoveryListenerSocket;
    private Thread dynamicListenerThread;
    private Thread discoveryListenerThread;
    private ScheduledExecutorService heartbeatScheduler;
    private volatile boolean running;

    private volatile Consumer<PeerInfo> onLanPeerDiscovered;
    private volatile Consumer<String> onLanPeerOffline;
    private volatile TypingListener onTypingReceived;
    private volatile VoicePacketListener onVoicePacketReceived;
    private volatile GroupVoicePacketListener onGroupVoicePacketReceived;
    private volatile VideoFragmentListener onVideoFragmentReceived;

    private final Map<Integer, CompletableFuture<Long>> benchmarkPingFutures = new ConcurrentHashMap<>();
    private final Map<Integer, Long> benchmarkPingStartNanos = new ConcurrentHashMap<>();

    public ClientUdpService(ClientSessionContext context) {
        this.context = context;
    }

    public int startDynamicSocket() throws IOException {
        dynamicSocket = new DatagramSocket(0);
        dynamicSocket.setBroadcast(true);
        int localPort = dynamicSocket.getLocalPort();
        context.setPeerUdpPort(localPort);
        running = true;

        dynamicListenerThread = new Thread(this::dynamicListenLoop, "client-udp-dynamic-" + localPort);
        dynamicListenerThread.setDaemon(true);
        dynamicListenerThread.start();

        startDiscoveryListener();
        return localPort;
    }

    public void startHeartbeat() {
        if (heartbeatScheduler != null) {
            return;
        }
        heartbeatScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "client-udp-heartbeat");
            t.setDaemon(true);
            return t;
        });
        heartbeatScheduler.scheduleAtFixedRate(this::sendHeartbeat,
                0,
                ProtocolConstants.HEARTBEAT_INTERVAL_MS,
                TimeUnit.MILLISECONDS);
    }

    private void startDiscoveryListener() {
        try {
            DatagramSocket sock = new DatagramSocket(null);
            sock.setReuseAddress(true);
            sock.setBroadcast(true);
            sock.bind(new InetSocketAddress(ProtocolConstants.UDP_DISCOVERY_PORT));
            discoveryListenerSocket = sock;

            discoveryListenerThread = new Thread(this::discoveryListenLoop, "client-udp-discovery-9998");
            discoveryListenerThread.setDaemon(true);
            discoveryListenerThread.start();
        } catch (IOException e) {
            System.err.println("[UDP-9998] Warning: could not bind discovery listener port 9998: " + e.getMessage());
        }
    }

    private void dynamicListenLoop() {
        byte[] buffer = new byte[4096];
        while (running && dynamicSocket != null && !dynamicSocket.isClosed()) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                dynamicSocket.receive(packet);
                int len = packet.getLength();
                byte[] data = packet.getData();
                int offset = packet.getOffset();

                // 1) Group Voice UDP frame (GVC\1 + u16 groupIdLen + groupId + u16 senderLen + sender + 4B seq + 8B ts + 640B PCM)
                if (hasMagic(data, offset, len, ProtocolConstants.GROUP_VOICE_UDP_MAGIC)) {
                    try {
                        ByteBuffer bb = ByteBuffer.wrap(data, offset + 4, len - 4);
                        int gidLen = Short.toUnsignedInt(bb.getShort());
                        if (gidLen > 0 && gidLen <= bb.remaining()) {
                            byte[] gidBytes = new byte[gidLen];
                            bb.get(gidBytes);
                            int senderLen = Short.toUnsignedInt(bb.getShort());
                            if (senderLen > 0 && senderLen <= bb.remaining()) {
                                byte[] senderBytes = new byte[senderLen];
                                bb.get(senderBytes);
                                if (bb.remaining() >= 4 + 8 + ProtocolConstants.VOICE_PCM_BYTES) {
                                    int seq = bb.getInt();
                                    long ts = bb.getLong();
                                    byte[] pcm = new byte[ProtocolConstants.VOICE_PCM_BYTES];
                                    bb.get(pcm);
                                    if (onGroupVoicePacketReceived != null) {
                                        onGroupVoicePacketReceived.onGroupVoicePacket(
                                                new String(gidBytes, StandardCharsets.UTF_8),
                                                new String(senderBytes, StandardCharsets.UTF_8),
                                                seq, ts, pcm);
                                    }
                                }
                            }
                        }
                    } catch (Exception ignored) {
                    }
                    continue;
                }

                // 2) Video UDP Fragment (VID\1 + 4B frameId + 2B chunkIndex + 2B totalChunks + payload)
                if (len >= ProtocolConstants.VIDEO_UDP_HEADER_BYTES
                        && hasMagic(data, offset, len, ProtocolConstants.VIDEO_UDP_MAGIC)) {
                    ByteBuffer bb = ByteBuffer.wrap(data, offset + 4, len - 4);
                    int frameId = bb.getInt();
                    int chunkIndex = Short.toUnsignedInt(bb.getShort());
                    int totalChunks = Short.toUnsignedInt(bb.getShort());
                    int payloadLen = bb.remaining();
                    if (payloadLen > 0) {
                        byte[] payload = new byte[payloadLen];
                        bb.get(payload);
                        if (onVideoFragmentReceived != null) {
                            onVideoFragmentReceived.onVideoFragment(
                                    frameId, chunkIndex, totalChunks, payload, packet.getAddress(), packet.getPort());
                        }
                    }
                    continue;
                }

                // 3) 1-1 Voice frame layout: exact 652 bytes (4-byte seq + 8-byte timestamp + 640-byte PCM)
                if (len == ProtocolConstants.VOICE_PACKET_BYTES
                        && !(data[offset] == '{' && data[offset + len - 1] == '}')) {
                    ByteBuffer bb = ByteBuffer.wrap(data, offset, len);
                    int seq = bb.getInt();
                    long ts = bb.getLong();
                    byte[] pcm = new byte[ProtocolConstants.VOICE_PCM_BYTES];
                    bb.get(pcm);
                    if (onVoicePacketReceived != null) {
                        onVoicePacketReceived.onVoicePacket(seq, ts, pcm, packet.getAddress(), packet.getPort());
                    }
                    continue;
                }

                String json = new String(data, offset, len, StandardCharsets.UTF_8);
                if (json.contains(UdpDiscoveryPacket.TYPE_RESPONSE)) {
                    UdpDiscoveryPacket resp = GsonUtil.fromJson(json, UdpDiscoveryPacket.class);
                    if (resp != null && UdpDiscoveryPacket.TYPE_RESPONSE.equals(resp.getType())) {
                        PeerInfo peer = new PeerInfo(
                                resp.getUsername(),
                                resp.getDisplayName(),
                                resp.getAvatarColor(),
                                packet.getAddress().getHostAddress(),
                                resp.getTcpPort(),
                                resp.getUdpPort(),
                                true
                        );
                        peer.setLanDiscovered(true);
                        if (onLanPeerDiscovered != null && !peer.getUsername().equalsIgnoreCase(context.getUsername())) {
                            onLanPeerDiscovered.accept(peer);
                        }
                    }
                    continue;
                }

                UdpSignalPacket signal = GsonUtil.fromJson(json, UdpSignalPacket.class);
                if (signal == null || signal.getType() == null) {
                    continue;
                }
                switch (signal.getType()) {
                    case UdpSignalPacket.TYPE_TYPING -> {
                        if (onTypingReceived != null && signal.getUsername() != null) {
                            onTypingReceived.onTyping(signal.getUsername(), signal.getGroupId(), signal.isTyping());
                        }
                    }
                    case UdpSignalPacket.TYPE_BENCHMARK_PING -> {
                        UdpSignalPacket pong = new UdpSignalPacket();
                        pong.setType(UdpSignalPacket.TYPE_BENCHMARK_PONG);
                        pong.setUsername(context.getUsername());
                        pong.setSeq(signal.getSeq());
                        pong.setTimestamp(signal.getTimestamp());
                        pong.setPadding(signal.getPadding());
                        int replyPort = signal.getReplyPort() > 0 ? signal.getReplyPort() : packet.getPort();
                        sendJson(pong, packet.getAddress(), replyPort);
                    }
                    case UdpSignalPacket.TYPE_BENCHMARK_PONG -> {
                        Long startNano = benchmarkPingStartNanos.remove(signal.getSeq());
                        CompletableFuture<Long> future = benchmarkPingFutures.remove(signal.getSeq());
                        if (future != null && startNano != null) {
                            future.complete(System.nanoTime() - startNano);
                        }
                    }
                    default -> {
                    }
                }
            } catch (IOException e) {
                if (running) {
                    System.err.println("[UDP-Dynamic] Receive error: " + e.getMessage());
                }
            } catch (Exception ignored) {
            }
        }
    }

    private void discoveryListenLoop() {
        byte[] buffer = new byte[2048];
        while (running && discoveryListenerSocket != null && !discoveryListenerSocket.isClosed()) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                discoveryListenerSocket.receive(packet);
                String json = new String(packet.getData(), packet.getOffset(), packet.getLength(), StandardCharsets.UTF_8);
                UdpDiscoveryPacket req = GsonUtil.fromJson(json, UdpDiscoveryPacket.class);
                if (req == null) {
                    continue;
                }
                if ("OFFLINE".equals(req.getType())) {
                    if (onLanPeerOffline != null && req.getUsername() != null && !req.getUsername().isBlank()) {
                        onLanPeerOffline.accept(req.getUsername());
                    }
                    continue;
                }
                if (!UdpDiscoveryPacket.TYPE_REQUEST.equals(req.getType())) {
                    continue;
                }
                // Ignore self broadcast
                if (context.getUsername() != null
                        && context.getUsername().equalsIgnoreCase(req.getUsername())
                        && req.getTcpPort() == context.getPeerTcpPort()) {
                    continue;
                }
                if (req.getReplyPort() <= 0) {
                    continue;
                }
                UdpDiscoveryPacket reply = new UdpDiscoveryPacket();
                reply.setType(UdpDiscoveryPacket.TYPE_RESPONSE);
                reply.setUsername(context.getUsername());
                reply.setDisplayName(context.getDisplayName());
                reply.setAvatarColor(context.getAvatarColor());
                reply.setIp(context.getLanIp());
                reply.setTcpPort(context.getPeerTcpPort());
                reply.setUdpPort(context.getPeerUdpPort());

                // Reply unicast directly to requester's dynamic UDP port
                sendJson(reply, packet.getAddress(), req.getReplyPort());
            } catch (IOException e) {
                if (running) {
                    System.err.println("[UDP-9998] Discovery error: " + e.getMessage());
                }
            } catch (Exception ignored) {
            }
        }
    }

    private void sendHeartbeat() {
        if (!running || dynamicSocket == null || dynamicSocket.isClosed()) {
            return;
        }
        try {
            UdpSignalPacket hb = new UdpSignalPacket();
            hb.setType(UdpSignalPacket.TYPE_HEARTBEAT);
            hb.setUsername(context.getUsername());
            hb.setSessionToken(context.getSessionToken());
            sendJson(hb, InetAddress.getByName(context.getServerIp()), ProtocolConstants.UDP_HEARTBEAT_PORT);
        } catch (IOException ignored) {
        }
    }

    public void sendLanDiscoveryBroadcast() {
        if (!running || dynamicSocket == null || dynamicSocket.isClosed()) {
            return;
        }
        UdpDiscoveryPacket req = new UdpDiscoveryPacket();
        req.setType(UdpDiscoveryPacket.TYPE_REQUEST);
        req.setUsername(context.getUsername());
        req.setDisplayName(context.getDisplayName());
        req.setAvatarColor(context.getAvatarColor());
        req.setIp(context.getLanIp());
        req.setTcpPort(context.getPeerTcpPort());
        req.setUdpPort(context.getPeerUdpPort());
        req.setReplyPort(context.getPeerUdpPort());

        byte[] bytes = GsonUtil.toJson(req).getBytes(StandardCharsets.UTF_8);
        for (InetAddress broadcastAddr : NetworkUtil.getBroadcastAddresses()) {
            try {
                dynamicSocket.send(new DatagramPacket(bytes, bytes.length, broadcastAddr, ProtocolConstants.UDP_DISCOVERY_PORT));
            } catch (IOException ignored) {
            }
        }
        // Also send directly to own LAN IP so multiple instances on the same host receive discovery even if OS skips loopback broadcast
        try {
            if (context.getLanIp() != null && !context.getLanIp().isBlank()) {
                InetAddress ownLan = InetAddress.getByName(context.getLanIp());
                dynamicSocket.send(new DatagramPacket(bytes, bytes.length, ownLan, ProtocolConstants.UDP_DISCOVERY_PORT));
            }
        } catch (IOException ignored) {
        }
    }

    public void sendLanOfflineBroadcast() {
        if (!running || dynamicSocket == null || dynamicSocket.isClosed()) {
            return;
        }
        UdpDiscoveryPacket packet = new UdpDiscoveryPacket();
        packet.setType("OFFLINE");
        packet.setUsername(context.getUsername());

        byte[] bytes = GsonUtil.toJson(packet).getBytes(StandardCharsets.UTF_8);
        for (InetAddress broadcastAddr : NetworkUtil.getBroadcastAddresses()) {
            try {
                dynamicSocket.send(new DatagramPacket(
                        bytes, bytes.length, broadcastAddr, ProtocolConstants.UDP_DISCOVERY_PORT));
            } catch (IOException ignored) {
            }
        }
    }

    public void sendTypingSignal(PeerInfo targetPeer, String groupId, boolean typing) {
        if (!running || targetPeer == null || targetPeer.getIp() == null || targetPeer.getUdpPort() <= 0) {
            return;
        }
        try {
            UdpSignalPacket sig = new UdpSignalPacket();
            sig.setType(UdpSignalPacket.TYPE_TYPING);
            sig.setUsername(context.getUsername());
            sig.setTarget(targetPeer.getUsername());
            sig.setGroupId(groupId);
            sig.setTyping(typing);
            sendJson(sig, InetAddress.getByName(targetPeer.getIp()), targetPeer.getUdpPort());
        } catch (IOException ignored) {
        }
    }

    public void sendVoicePacket(String targetIp, int targetUdpPort, byte[] packet652) throws IOException {
        if (!running || dynamicSocket == null || dynamicSocket.isClosed()) {
            return;
        }
        InetAddress addr = InetAddress.getByName(targetIp);
        dynamicSocket.send(new DatagramPacket(packet652, packet652.length, addr, targetUdpPort));
    }

    public void sendRawUdpPacket(String targetIp, int targetUdpPort, byte[] rawBytes) throws IOException {
        if (!running || dynamicSocket == null || dynamicSocket.isClosed() || rawBytes == null || targetIp == null || targetUdpPort <= 0) {
            return;
        }
        InetAddress addr = InetAddress.getByName(targetIp);
        dynamicSocket.send(new DatagramPacket(rawBytes, rawBytes.length, addr, targetUdpPort));
    }

    private static boolean hasMagic(byte[] data, int offset, int len, byte[] magic) {
        if (magic == null || len < magic.length) {
            return false;
        }
        for (int i = 0; i < magic.length; i++) {
            if (data[offset + i] != magic[i]) {
                return false;
            }
        }
        return true;
    }

    public CompletableFuture<Long> sendUdpBenchmarkPing(String targetIp, int targetUdpPort, int seq, int paddingBytes)
            throws IOException {
        CompletableFuture<Long> future = new CompletableFuture<>();
        benchmarkPingFutures.put(seq, future);

        UdpSignalPacket ping = new UdpSignalPacket();
        ping.setType(UdpSignalPacket.TYPE_BENCHMARK_PING);
        ping.setUsername(context.getUsername());
        ping.setSeq(seq);
        ping.setReplyPort(context.getPeerUdpPort());
        if (paddingBytes > 0) {
            ping.setPadding("X".repeat(Math.min(paddingBytes, 1024)));
        }
        benchmarkPingStartNanos.put(seq, System.nanoTime());
        sendJson(ping, InetAddress.getByName(targetIp), targetUdpPort);
        return future;
    }

    private void sendJson(Object obj, InetAddress address, int port) throws IOException {
        if (dynamicSocket == null || dynamicSocket.isClosed()) {
            return;
        }
        byte[] bytes = GsonUtil.toJson(obj).getBytes(StandardCharsets.UTF_8);
        dynamicSocket.send(new DatagramPacket(bytes, bytes.length, address, port));
    }

    public void setOnLanPeerDiscovered(Consumer<PeerInfo> onLanPeerDiscovered) {
        this.onLanPeerDiscovered = onLanPeerDiscovered;
    }

    public void setOnLanPeerOffline(Consumer<String> onLanPeerOffline) {
        this.onLanPeerOffline = onLanPeerOffline;
    }

    public void setOnTypingReceived(TypingListener onTypingReceived) {
        this.onTypingReceived = onTypingReceived;
    }

    public void setOnVoicePacketReceived(VoicePacketListener onVoicePacketReceived) {
        this.onVoicePacketReceived = onVoicePacketReceived;
    }

    public void setOnGroupVoicePacketReceived(GroupVoicePacketListener onGroupVoicePacketReceived) {
        this.onGroupVoicePacketReceived = onGroupVoicePacketReceived;
    }

    public void setOnVideoFragmentReceived(VideoFragmentListener onVideoFragmentReceived) {
        this.onVideoFragmentReceived = onVideoFragmentReceived;
    }

    public void stop() {
        sendLanOfflineBroadcast();
        running = false;
        if (heartbeatScheduler != null) {
            heartbeatScheduler.shutdownNow();
            heartbeatScheduler = null;
        }
        if (discoveryListenerSocket != null && !discoveryListenerSocket.isClosed()) {
            discoveryListenerSocket.close();
        }
        if (dynamicSocket != null && !dynamicSocket.isClosed()) {
            dynamicSocket.close();
        }
    }
}
