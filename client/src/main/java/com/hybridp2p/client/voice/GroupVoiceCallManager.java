package com.hybridp2p.client.voice;

import com.hybridp2p.client.ClientSessionContext;
import com.hybridp2p.client.net.ClientUdpService;
import com.hybridp2p.client.net.ServerControlClient;
import com.hybridp2p.common.ProtocolConstants;
import com.hybridp2p.common.model.GroupInfo;
import com.hybridp2p.common.model.PeerInfo;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Manages Group Voice Calls over P2P UDP Mesh (PCM 16kHz, 16-bit, mono, 20ms).
 * Combines incoming PCM streams per 20ms tick using signed 16-bit sample summation clamped to [-32768, 32767].
 */
public class GroupVoiceCallManager {

    public interface GroupVoiceUiCallback {
        void onGroupCallStarted(GroupInfo group, List<PeerInfo> participants);

        void onParticipantsUpdated(String groupId, List<PeerInfo> participants);

        void onGroupCallEnded(String groupId, String reason);

        void onAudioWarning(String warning);
    }

    private final ClientSessionContext context;
    private final ServerControlClient serverClient;
    private final ClientUdpService udpService;

    private final ExecutorService callExecutor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "group-voice-mesh");
        t.setDaemon(true);
        return t;
    });

    private final Map<String, PeerInfo> participantsByUser = new ConcurrentHashMap<>();
    private final Map<String, ArrayBlockingQueue<byte[]>> incomingQueues = new ConcurrentHashMap<>();
    private final Map<String, Integer> audioLevelByUser = new ConcurrentHashMap<>();
    private final Map<String, Long> lastAudioAtByUser = new ConcurrentHashMap<>();
    private final AtomicInteger sequenceCounter = new AtomicInteger(0);

    private volatile boolean inCall = false;
    private volatile boolean muted = false;
    private volatile String activeGroupId;
    private volatile String activeGroupName;
    private volatile long callConnectedAtMs;
    private volatile int selfAudioLevel = 0;

    private volatile TargetDataLine micLine;
    private volatile SourceDataLine speakerLine;
    private volatile GroupVoiceUiCallback uiCallback;

    public GroupVoiceCallManager(ClientSessionContext context,
                                 ServerControlClient serverClient,
                                 ClientUdpService udpService) {
        this.context = context;
        this.serverClient = serverClient;
        this.udpService = udpService;
    }

    public void setUiCallback(GroupVoiceUiCallback uiCallback) {
        this.uiCallback = uiCallback;
    }

    public boolean isInCall() {
        return inCall;
    }

    public boolean isMuted() {
        return muted;
    }

    public void setMuted(boolean muted) {
        this.muted = muted;
        if (muted) {
            selfAudioLevel = 0;
        }
    }

    public boolean toggleMute() {
        setMuted(!muted);
        return muted;
    }

    public String getActiveGroupId() {
        return activeGroupId;
    }

    public String getActiveGroupName() {
        return activeGroupName;
    }

    public long getCallDurationSeconds() {
        if (!inCall || callConnectedAtMs <= 0) {
            return 0L;
        }
        return Math.max(0L, (System.currentTimeMillis() - callConnectedAtMs) / 1000L);
    }

    public List<PeerInfo> getParticipantsSnapshot() {
        return new ArrayList<>(participantsByUser.values());
    }

    public int getParticipantAudioLevel(String username) {
        if (username == null) {
            return 0;
        }
        if (username.equalsIgnoreCase(context.getUsername())) {
            return muted ? 0 : selfAudioLevel;
        }
        long now = System.currentTimeMillis();
        Long last = lastAudioAtByUser.get(username.toLowerCase());
        if (last == null || now - last > 450) {
            return 0;
        }
        return audioLevelByUser.getOrDefault(username.toLowerCase(), 0);
    }

    public void startGroupVoiceCall(GroupInfo group) {
        if (group == null || inCall) {
            return;
        }
        inCall = true;
        muted = false;
        activeGroupId = group.getGroupId();
        activeGroupName = group.getGroupName();
        callConnectedAtMs = System.currentTimeMillis();
        sequenceCounter.set(0);
        participantsByUser.clear();
        incomingQueues.clear();
        audioLevelByUser.clear();
        lastAudioAtByUser.clear();

        PeerInfo selfInfo = context.toSelfPeerInfo();
        participantsByUser.put(context.getUsername().toLowerCase(), selfInfo);

        if (uiCallback != null) {
            uiCallback.onGroupCallStarted(group, getParticipantsSnapshot());
        }

        callExecutor.submit(() -> {
            try {
                List<PeerInfo> remoteList = serverClient.joinGroupVoice(group.getGroupId());
                applyParticipantList(remoteList);
                startAudioLoops(group.getGroupId());
            } catch (Exception ex) {
                endGroupVoiceCall("Không thể tham gia cuộc gọi nhóm: " + ex.getMessage());
            }
        });
    }

    public void handleGroupVoiceParticipantsPush(String groupId, List<PeerInfo> participants) {
        if (!inCall || groupId == null || !groupId.equals(activeGroupId)) {
            return;
        }
        applyParticipantList(participants);
    }

    private void applyParticipantList(List<PeerInfo> participants) {
        Map<String, PeerInfo> next = new LinkedHashMap<>();
        next.put(context.getUsername().toLowerCase(), context.toSelfPeerInfo());
        if (participants != null) {
            for (PeerInfo p : participants) {
                if (p == null || p.getUsername() == null) {
                    continue;
                }
                if (!p.getUsername().equalsIgnoreCase(context.getUsername())
                        && context.isBlockedEitherWayLocal(p.getUsername())) {
                    continue;
                }
                next.put(p.getUsername().toLowerCase(), p);
            }
        }
        participantsByUser.keySet().retainAll(next.keySet());
        participantsByUser.putAll(next);
        incomingQueues.keySet().retainAll(next.keySet());
        if (uiCallback != null && activeGroupId != null) {
            uiCallback.onParticipantsUpdated(activeGroupId, getParticipantsSnapshot());
        }
    }

    public void handleIncomingGroupVoicePacket(String groupId, String senderUsername, int seq, long ts, byte[] pcm640) {
        if (!inCall || groupId == null || !groupId.equals(activeGroupId) || senderUsername == null) {
            return;
        }
        if (senderUsername.equalsIgnoreCase(context.getUsername()) || context.isBlockedEitherWayLocal(senderUsername)) {
            return;
        }
        String senderKey = senderUsername.toLowerCase();
        int level = computePcmLevel(pcm640);
        audioLevelByUser.put(senderKey, level);
        lastAudioAtByUser.put(senderKey, System.currentTimeMillis());

        ArrayBlockingQueue<byte[]> queue = incomingQueues.computeIfAbsent(senderKey, k -> new ArrayBlockingQueue<>(10));
        while (queue.size() >= 8) {
            queue.poll();
        }
        queue.offer(pcm640);
    }

    public void endGroupVoiceCall(String reason) {
        if (!inCall && activeGroupId == null) {
            return;
        }
        final String gid = activeGroupId;
        inCall = false;
        activeGroupId = null;
        activeGroupName = null;
        selfAudioLevel = 0;

        closeAudioLines();
        participantsByUser.clear();
        incomingQueues.clear();
        audioLevelByUser.clear();
        lastAudioAtByUser.clear();

        if (gid != null) {
            callExecutor.submit(() -> {
                try {
                    serverClient.leaveGroupVoice(gid);
                } catch (Exception ignored) {
                }
            });
        }
        if (uiCallback != null && gid != null) {
            uiCallback.onGroupCallEnded(gid, reason != null ? reason : "Đã rời cuộc gọi nhóm");
        }
    }

    private void startAudioLoops(String groupId) {
        AudioFormat format = new AudioFormat(
                ProtocolConstants.VOICE_SAMPLE_RATE,
                ProtocolConstants.VOICE_SAMPLE_BITS,
                ProtocolConstants.VOICE_CHANNELS,
                true,
                false
        );

        try {
            DataLine.Info micInfo = new DataLine.Info(TargetDataLine.class, format);
            if (AudioSystem.isLineSupported(micInfo)) {
                micLine = (TargetDataLine) AudioSystem.getLine(micInfo);
                micLine.open(format, ProtocolConstants.VOICE_PCM_BYTES * 6);
                micLine.start();
            } else if (uiCallback != null) {
                uiCallback.onAudioWarning("Không tìm thấy micro — bạn vẫn nghe được thành viên khác.");
            }
        } catch (Exception e) {
            if (uiCallback != null) {
                uiCallback.onAudioWarning("Không thể mở micro: " + e.getMessage());
            }
        }

        try {
            DataLine.Info spkInfo = new DataLine.Info(SourceDataLine.class, format);
            if (AudioSystem.isLineSupported(spkInfo)) {
                speakerLine = (SourceDataLine) AudioSystem.getLine(spkInfo);
                speakerLine.open(format, ProtocolConstants.VOICE_PCM_BYTES * 8);
                speakerLine.start();
            } else if (uiCallback != null) {
                uiCallback.onAudioWarning("Không tìm thấy thiết bị phát loa.");
            }
        } catch (Exception e) {
            if (uiCallback != null) {
                uiCallback.onAudioWarning("Không thể mở loa: " + e.getMessage());
            }
        }

        callExecutor.submit(() -> captureLoop(groupId));
        callExecutor.submit(() -> playbackMixerLoop(groupId));
    }

    private void captureLoop(String groupId) {
        byte[] pcm = new byte[ProtocolConstants.VOICE_PCM_BYTES];
        byte[] groupBytes = groupId.getBytes(StandardCharsets.UTF_8);
        byte[] senderBytes = context.getUsername().getBytes(StandardCharsets.UTF_8);

        while (inCall && groupId.equals(activeGroupId)) {
            try {
                if (micLine != null && micLine.isOpen()) {
                    int read = micLine.read(pcm, 0, pcm.length);
                    if (read <= 0) {
                        Thread.sleep(10);
                        continue;
                    }
                    selfAudioLevel = muted ? 0 : computePcmLevel(pcm);
                } else {
                    Thread.sleep(ProtocolConstants.VOICE_FRAME_MS);
                    selfAudioLevel = 0;
                    continue;
                }

                if (muted) {
                    continue;
                }

                int seq = sequenceCounter.incrementAndGet();
                long ts = System.currentTimeMillis();
                int totalLen = 4 + 2 + groupBytes.length + 2 + senderBytes.length + 4 + 8 + pcm.length;
                ByteBuffer bb = ByteBuffer.allocate(totalLen);
                bb.put(ProtocolConstants.GROUP_VOICE_UDP_MAGIC);
                bb.putShort((short) groupBytes.length);
                bb.put(groupBytes);
                bb.putShort((short) senderBytes.length);
                bb.put(senderBytes);
                bb.putInt(seq);
                bb.putLong(ts);
                bb.put(pcm);
                byte[] pkt = bb.array();

                for (PeerInfo peer : participantsByUser.values()) {
                    if (peer == null || peer.getUsername().equalsIgnoreCase(context.getUsername())) {
                        continue;
                    }
                    if (peer.getIp() != null && peer.getUdpPort() > 0) {
                        try {
                            udpService.sendRawUdpPacket(peer.getIp(), peer.getUdpPort(), pkt);
                        } catch (Exception ignored) {
                        }
                    }
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception ignored) {
            }
        }
    }

    private void playbackMixerLoop(String groupId) {
        final int sampleCount = ProtocolConstants.VOICE_PCM_BYTES / 2; // 320 samples per 20ms
        int[] mixAccum = new int[sampleCount];
        byte[] mixedOut = new byte[ProtocolConstants.VOICE_PCM_BYTES];

        while (inCall && groupId.equals(activeGroupId)) {
            long tickStart = System.currentTimeMillis();
            try {
                java.util.Arrays.fill(mixAccum, 0);
                int contributingSources = 0;

                for (ArrayBlockingQueue<byte[]> queue : incomingQueues.values()) {
                    byte[] frame = queue.poll();
                    if (frame != null && frame.length >= ProtocolConstants.VOICE_PCM_BYTES) {
                        contributingSources++;
                        for (int i = 0; i < sampleCount; i++) {
                            int lo = frame[2 * i] & 0xFF;
                            int hi = frame[2 * i + 1] << 8;
                            mixAccum[i] += (short) (lo | hi);
                        }
                    }
                }

                if (contributingSources > 0 && speakerLine != null && speakerLine.isOpen()) {
                    for (int i = 0; i < sampleCount; i++) {
                        int clamped = Math.max(-32768, Math.min(32767, mixAccum[i]));
                        mixedOut[2 * i] = (byte) (clamped & 0xFF);
                        mixedOut[2 * i + 1] = (byte) ((clamped >>> 8) & 0xFF);
                    }
                    speakerLine.write(mixedOut, 0, mixedOut.length);
                }

                long elapsed = System.currentTimeMillis() - tickStart;
                long sleepMs = Math.max(2L, ProtocolConstants.VOICE_FRAME_MS - elapsed);
                Thread.sleep(sleepMs);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception ignored) {
            }
        }
    }

    private static int computePcmLevel(byte[] pcm) {
        if (pcm == null || pcm.length < 2) {
            return 0;
        }
        long sum = 0;
        int samples = pcm.length / 2;
        for (int i = 0; i < samples; i++) {
            short val = (short) ((pcm[2 * i] & 0xFF) | (pcm[2 * i + 1] << 8));
            sum += Math.abs(val);
        }
        double avg = (double) sum / samples;
        return (int) Math.min(100, Math.round(avg / 240.0));
    }

    private void closeAudioLines() {
        if (micLine != null) {
            try {
                micLine.stop();
                micLine.close();
            } catch (Exception ignored) {
            }
            micLine = null;
        }
        if (speakerLine != null) {
            try {
                speakerLine.stop();
                speakerLine.drain();
                speakerLine.close();
            } catch (Exception ignored) {
            }
            speakerLine = null;
        }
    }

    public void stop() {
        endGroupVoiceCall("Shutdown");
        callExecutor.shutdownNow();
    }
}
