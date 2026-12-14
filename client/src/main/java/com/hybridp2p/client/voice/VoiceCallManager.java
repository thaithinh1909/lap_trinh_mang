package com.hybridp2p.client.voice;

import com.hybridp2p.client.net.ClientUdpService;
import com.hybridp2p.client.net.PeerNetworkManager;
import com.hybridp2p.common.PacketType;
import com.hybridp2p.common.ProtocolConstants;
import com.hybridp2p.common.model.PeerInfo;
import com.hybridp2p.common.model.TcpPacket;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Manages real-time P2P voice calling:
 * - TCP Peer signaling: CALL_INVITE, CALL_ACCEPT, CALL_REJECT, CALL_END
 * - UDP Audio stream: PCM 16kHz, 16-bit, mono, 20ms (640B PCM + 4B seq + 8B timestamp = 652B)
 * - Out-of-order / late packet filtering via sequence & timestamp jitter buffer.
 */
public class VoiceCallManager {

    public enum CallState {
        IDLE,
        OUTGOING_RINGING,
        INCOMING_RINGING,
        CONNECTED
    }

    public interface CallUiCallback {
        void onOutgoingCallStarted(PeerInfo peer, String callId);

        void onIncomingCall(PeerInfo caller, String callId);

        void onCallConnected(PeerInfo peer, String callId);

        void onCallEnded(PeerInfo peer, String callId, String reason, long durationSeconds);

        void onAudioWarning(String warning);
    }

    private static class VoiceFrame {
        final int seq;
        final long timestamp;
        final byte[] pcm;

        VoiceFrame(int seq, long timestamp, byte[] pcm) {
            this.seq = seq;
            this.timestamp = timestamp;
            this.pcm = pcm;
        }
    }

    private static final AudioFormat AUDIO_FORMAT = new AudioFormat(
            ProtocolConstants.VOICE_SAMPLE_RATE,
            ProtocolConstants.VOICE_SAMPLE_BITS,
            ProtocolConstants.VOICE_CHANNELS,
            true,
            false
    );

    private final PeerNetworkManager peerNetwork;
    private final ClientUdpService udpService;
    private final ExecutorService callExecutor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "voice-call-worker");
        t.setDaemon(true);
        return t;
    });

    private volatile CallState callState = CallState.IDLE;
    private volatile PeerInfo activePeer;
    private volatile String activeCallId;
    private volatile long connectedAtMillis;
    private volatile boolean muted;
    private volatile boolean streaming;
    private volatile CallUiCallback uiCallback;

    private Thread captureThread;
    private Thread playbackThread;
    private TargetDataLine micLine;
    private SourceDataLine speakerLine;

    private final Object jitterLock = new Object();
    private final TreeMap<Integer, VoiceFrame> jitterBuffer = new TreeMap<>();
    private final AtomicInteger lastPlayedSeq = new AtomicInteger(-1);
    private final AtomicLong lastPlayedTimestamp = new AtomicLong(0L);
    private final AtomicInteger droppedLateCount = new AtomicInteger(0);
    private volatile float currentAudioLevel = 0.0f;

    public VoiceCallManager(PeerNetworkManager peerNetwork, ClientUdpService udpService) {
        this.peerNetwork = peerNetwork;
        this.udpService = udpService;
    }

    public void setUiCallback(CallUiCallback uiCallback) {
        this.uiCallback = uiCallback;
    }

    public boolean isInCall() {
        return callState != CallState.IDLE;
    }

    public synchronized boolean startOutgoingCall(PeerInfo target) {
        if (callState != CallState.IDLE || target == null) {
            return false;
        }
        String callId = UUID.randomUUID().toString();
        this.activePeer = target;
        this.activeCallId = callId;
        this.callState = CallState.OUTGOING_RINGING;
        this.muted = false;
        this.connectedAtMillis = 0L;

        if (uiCallback != null) {
            uiCallback.onOutgoingCallStarted(target, callId);
        }

        callExecutor.submit(() -> {
            try {
                peerNetwork.sendCallSignal(target, PacketType.CALL_INVITE, callId, "Mời gọi thoại");
            } catch (IOException e) {
                endCallLocally("Không thể gửi lời mời gọi thoại: " + e.getMessage(), false);
            }
        });
        return true;
    }

    public void acceptIncomingCall() {
        PeerInfo peer;
        String callId;
        synchronized (this) {
            if (callState != CallState.INCOMING_RINGING || activePeer == null) {
                return;
            }
            peer = activePeer;
            callId = activeCallId;
            this.callState = CallState.CONNECTED;
            this.connectedAtMillis = System.currentTimeMillis();
        }
        if (uiCallback != null) {
            uiCallback.onCallConnected(peer, callId);
        }
        callExecutor.submit(() -> {
            startAudioThreads(peer);
            try {
                peerNetwork.sendCallSignal(peer, PacketType.CALL_ACCEPT, callId, "Chấp nhận");
            } catch (IOException e) {
                endCallLocally("Lỗi kết nối tín hiệu cuộc gọi: " + e.getMessage(), false);
            }
        });
    }

    public void rejectIncomingCall() {
        PeerInfo peer;
        String callId;
        synchronized (this) {
            if (callState != CallState.INCOMING_RINGING || activePeer == null) {
                return;
            }
            peer = activePeer;
            callId = activeCallId;
            clearCallMetadata();
        }
        callExecutor.submit(() -> {
            stopAudioThreads();
            try {
                peerNetwork.sendCallSignal(peer, PacketType.CALL_REJECT, callId, "Từ chối cuộc gọi");
            } catch (IOException ignored) {
            }
        });
        if (uiCallback != null) {
            uiCallback.onCallEnded(peer, callId, "Đã từ chối cuộc gọi", 0);
        }
    }

    public void hangUp(String reason) {
        if (callState == CallState.IDLE) {
            return;
        }
        endCallLocally(reason != null ? reason : "Cuộc gọi đã kết thúc", true);
    }

    public synchronized void handlePeerDisconnected(String username) {
        if (callState != CallState.IDLE && activePeer != null
                && activePeer.getUsername().equalsIgnoreCase(username)) {
            endCallLocally("Đối phương đã ngắt kết nối", false);
        }
    }

    public void handleCallSignal(PeerInfo remotePeer, TcpPacket pkt) {
        String type = pkt.getType();
        String callId = (pkt.getData() != null && pkt.getData().has("callId"))
                ? pkt.getData().get("callId").getAsString()
                : "";
        if (pkt.getData() != null && pkt.getData().has("udpPort")) {
            int remoteUdp = pkt.getData().get("udpPort").getAsInt();
            if (remoteUdp > 0) {
                remotePeer.setUdpPort(remoteUdp);
            }
        }

        switch (type) {
            case PacketType.CALL_INVITE -> {
                synchronized (this) {
                    if (callState != CallState.IDLE) {
                        // Busy -> auto reject
                        new Thread(() -> {
                            try {
                                peerNetwork.sendCallSignal(remotePeer, PacketType.CALL_REJECT, callId, "Người dùng đang bận");
                            } catch (IOException ignored) {
                            }
                        }).start();
                        return;
                    }
                    this.activePeer = remotePeer;
                    this.activeCallId = callId;
                    this.callState = CallState.INCOMING_RINGING;
                    this.muted = false;
                    this.connectedAtMillis = 0L;
                }
                if (uiCallback != null) {
                    uiCallback.onIncomingCall(remotePeer, callId);
                }
            }
            case PacketType.CALL_ACCEPT -> {
                synchronized (this) {
                    if (callState != CallState.OUTGOING_RINGING || !callId.equals(activeCallId)) {
                        return;
                    }
                    this.activePeer = remotePeer;
                    this.callState = CallState.CONNECTED;
                    this.connectedAtMillis = System.currentTimeMillis();
                    startAudioThreads(remotePeer);
                }
                if (uiCallback != null) {
                    uiCallback.onCallConnected(remotePeer, callId);
                }
            }
            case PacketType.CALL_REJECT -> {
                synchronized (this) {
                    if (callState != CallState.OUTGOING_RINGING || !callId.equals(activeCallId)) {
                        return;
                    }
                }
                String reason = pkt.getMessage() != null ? pkt.getMessage() : "Đối phương từ chối cuộc gọi";
                endCallLocally(reason, false);
            }
            case PacketType.CALL_END -> {
                synchronized (this) {
                    if (callState == CallState.IDLE || !callId.equals(activeCallId)) {
                        return;
                    }
                }
                endCallLocally("Đối phương đã kết thúc cuộc gọi", false);
            }
            default -> {
            }
        }
    }

    public void handleIncomingVoicePacket(int seq, long timestamp, byte[] pcmData, InetAddress senderAddr, int senderPort) {
        if (callState != CallState.CONNECTED || !streaming || activePeer == null) {
            return;
        }
        int lastSeq = lastPlayedSeq.get();
        // Discard out-of-order or stale packets that arrive behind the playout cursor
        if (lastSeq >= 0 && seq <= lastSeq) {
            droppedLateCount.incrementAndGet();
            return;
        }
        long lastTs = lastPlayedTimestamp.get();
        if (lastTs > 0 && timestamp < lastTs - 250) {
            droppedLateCount.incrementAndGet();
            return;
        }

        synchronized (jitterLock) {
            if (!jitterBuffer.containsKey(seq)) {
                jitterBuffer.put(seq, new VoiceFrame(seq, timestamp, pcmData));
                while (jitterBuffer.size() > 8) {
                    // Drop oldest buffered frame to keep real-time low latency
                    jitterBuffer.pollFirstEntry();
                }
            }
            jitterLock.notifyAll();
        }
    }

    private void startAudioThreads(PeerInfo peer) {
        stopAudioThreads();
        streaming = true;
        lastPlayedSeq.set(-1);
        lastPlayedTimestamp.set(0L);
        droppedLateCount.set(0);
        synchronized (jitterLock) {
            jitterBuffer.clear();
        }

        captureThread = new Thread(() -> runCaptureLoop(peer), "voice-capture");
        captureThread.setDaemon(true);
        captureThread.start();

        playbackThread = new Thread(this::runPlaybackLoop, "voice-playback");
        playbackThread.setDaemon(true);
        playbackThread.start();
    }

    private void runCaptureLoop(PeerInfo peer) {
        byte[] pcmBuffer = new byte[ProtocolConstants.VOICE_PCM_BYTES];
        byte[] packetBuffer = new byte[ProtocolConstants.VOICE_PACKET_BYTES];
        int seq = 0;
        try {
            DataLine.Info info = new DataLine.Info(TargetDataLine.class, AUDIO_FORMAT);
            if (!AudioSystem.isLineSupported(info)) {
                if (uiCallback != null) {
                    uiCallback.onAudioWarning("Không tìm thấy Micro hỗ trợ PCM 16kHz");
                }
                return;
            }
            micLine = (TargetDataLine) AudioSystem.getLine(info);
            micLine.open(AUDIO_FORMAT, ProtocolConstants.VOICE_PCM_BYTES * 4);
            micLine.start();

            while (streaming && callState == CallState.CONNECTED) {
                int bytesRead = 0;
                while (bytesRead < pcmBuffer.length && streaming) {
                    int r = micLine.read(pcmBuffer, bytesRead, pcmBuffer.length - bytesRead);
                    if (r <= 0) {
                        break;
                    }
                    bytesRead += r;
                }
                if (!streaming || bytesRead < pcmBuffer.length) {
                    break;
                }
                if (muted) {
                    currentAudioLevel = 0.0f;
                    continue;
                }
                updateAudioLevelFromPcm(pcmBuffer);
                ByteBuffer bb = ByteBuffer.wrap(packetBuffer);
                bb.putInt(++seq);
                bb.putLong(System.currentTimeMillis());
                bb.put(pcmBuffer, 0, ProtocolConstants.VOICE_PCM_BYTES);
                udpService.sendVoicePacket(peer.getIp(), peer.getUdpPort(), packetBuffer);
            }
        } catch (LineUnavailableException e) {
            if (uiCallback != null) {
                uiCallback.onAudioWarning("Không thể mở Micro: " + e.getMessage());
            }
        } catch (IOException ignored) {
        } finally {
            closeMicLine();
        }
    }

    private void runPlaybackLoop() {
        try {
            DataLine.Info info = new DataLine.Info(SourceDataLine.class, AUDIO_FORMAT);
            if (!AudioSystem.isLineSupported(info)) {
                if (uiCallback != null) {
                    uiCallback.onAudioWarning("Không tìm thấy Loa hỗ trợ PCM 16kHz");
                }
                return;
            }
            speakerLine = (SourceDataLine) AudioSystem.getLine(info);
            speakerLine.open(AUDIO_FORMAT, ProtocolConstants.VOICE_PCM_BYTES * 6);
            speakerLine.start();

            while (streaming && callState == CallState.CONNECTED) {
                VoiceFrame nextFrame = null;
                synchronized (jitterLock) {
                    while (streaming && jitterBuffer.isEmpty()) {
                        try {
                            jitterLock.wait(50);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                    if (!streaming) {
                        break;
                    }
                    // Wait slightly if only 1 frame arrived out of order, else play lowest seq
                    if (jitterBuffer.size() == 1 && lastPlayedSeq.get() >= 0
                            && jitterBuffer.firstKey() > lastPlayedSeq.get() + 1) {
                        try {
                            jitterLock.wait(15);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                    Map.Entry<Integer, VoiceFrame> entry = jitterBuffer.pollFirstEntry();
                    if (entry != null) {
                        nextFrame = entry.getValue();
                    }
                }

                if (nextFrame != null) {
                    int prevSeq = lastPlayedSeq.get();
                    if (prevSeq >= 0 && nextFrame.seq <= prevSeq) {
                        droppedLateCount.incrementAndGet();
                        continue;
                    }
                    lastPlayedSeq.set(nextFrame.seq);
                    lastPlayedTimestamp.set(nextFrame.timestamp);
                    if (muted) {
                        updateAudioLevelFromPcm(nextFrame.pcm);
                    }
                    speakerLine.write(nextFrame.pcm, 0, nextFrame.pcm.length);
                }
            }
        } catch (LineUnavailableException e) {
            if (uiCallback != null) {
                uiCallback.onAudioWarning("Không thể mở Loa: " + e.getMessage());
            }
        } finally {
            closeSpeakerLine();
        }
    }

    private void endCallLocally(String reason, boolean notifyPeer) {
        PeerInfo peer;
        String callId;
        long durationSec;
        synchronized (this) {
            if (callState == CallState.IDLE) {
                return;
            }
            peer = activePeer;
            callId = activeCallId;
            durationSec = (connectedAtMillis > 0)
                    ? Math.max(0L, (System.currentTimeMillis() - connectedAtMillis) / 1000L)
                    : 0L;
            clearCallMetadata();
        }

        callExecutor.submit(() -> {
            stopAudioThreads();
            if (notifyPeer && peer != null && callId != null) {
                try {
                    peerNetwork.sendCallSignal(peer, PacketType.CALL_END, callId, reason);
                } catch (IOException ignored) {
                }
            }
        });

        if (uiCallback != null && peer != null) {
            uiCallback.onCallEnded(peer, callId, reason, durationSec);
        }
    }

    private void clearCallMetadata() {
        callState = CallState.IDLE;
        activePeer = null;
        activeCallId = null;
        connectedAtMillis = 0L;
        streaming = false;
        currentAudioLevel = 0.0f;
    }

    private void updateAudioLevelFromPcm(byte[] pcmLittleEndian16) {
        long sumSquares = 0L;
        int samples = pcmLittleEndian16.length / 2;
        for (int i = 0; i < pcmLittleEndian16.length - 1; i += 2) {
            short sample = (short) ((pcmLittleEndian16[i] & 0xFF) | (pcmLittleEndian16[i + 1] << 8));
            sumSquares += (long) sample * sample;
        }
        double rms = samples > 0 ? Math.sqrt((double) sumSquares / samples) : 0.0;
        float normalized = (float) Math.min(1.0, rms / 9000.0);
        currentAudioLevel = Math.max(normalized, currentAudioLevel * 0.55f);
    }

    public float getCurrentAudioLevel() {
        return currentAudioLevel;
    }

    private void stopAudioThreads() {
        streaming = false;
        synchronized (jitterLock) {
            jitterBuffer.clear();
            jitterLock.notifyAll();
        }
        closeMicLine();
        closeSpeakerLine();
    }

    private void closeMicLine() {
        TargetDataLine line = micLine;
        micLine = null;
        if (line != null) {
            try {
                line.stop();
                line.close();
            } catch (Exception ignored) {
            }
        }
    }

    private void closeSpeakerLine() {
        SourceDataLine line = speakerLine;
        speakerLine = null;
        if (line != null) {
            try {
                line.stop();
                line.close();
            } catch (Exception ignored) {
            }
        }
    }

    public boolean isMuted() {
        return muted;
    }

    public void setMuted(boolean muted) {
        this.muted = muted;
    }

    public CallState getCallState() {
        return callState;
    }

    public int getDroppedLateCount() {
        return droppedLateCount.get();
    }

    public void stop() {
        hangUp("Ứng dụng đang đóng");
        callExecutor.shutdown();
    }
}
