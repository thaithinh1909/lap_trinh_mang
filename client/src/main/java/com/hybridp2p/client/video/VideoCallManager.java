package com.hybridp2p.client.video;

import com.github.sarxos.webcam.Webcam;
import com.github.sarxos.webcam.WebcamResolution;
import com.hybridp2p.client.ClientSessionContext;
import com.hybridp2p.client.net.ClientUdpService;
import com.hybridp2p.client.net.PeerNetworkManager;
import com.hybridp2p.common.PacketType;
import com.hybridp2p.common.ProtocolConstants;
import com.hybridp2p.common.model.PeerInfo;
import com.hybridp2p.common.model.TcpPacket;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Manages P2P 1-1 Video Calls:
 * - TCP Signaling: VIDEO_CALL_INVITE / ACCEPT / REJECT / END
 * - UDP Video Stream: 320x240 ~15 FPS JPEG (quality 0.5) fragmented <= 1300 bytes per packet
 * - Concurrent UDP PCM Audio Stream (16kHz, 16-bit, mono, 20ms)
 * - Crash-safe webcam open with automatic fallback to Robot screen share or animated virtual camera.
 */
public class VideoCallManager {

    public enum State {
        IDLE,
        OUTGOING_RINGING,
        INCOMING_RINGING,
        IN_CALL
    }

    public enum VideoSourceMode {
        WEBCAM("Webcam thật"),
        SCREEN_SHARE("Chia sẻ màn hình (Dự phòng)"),
        VIRTUAL_CAMERA("Camera ảo động (Dự phòng)");

        private final String label;

        VideoSourceMode(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    public interface VideoCallUiCallback {
        void onOutgoingVideoCallStarted(PeerInfo peer, String callId);

        void onIncomingVideoCall(PeerInfo caller, String callId);

        void onVideoCallConnected(PeerInfo peer, String callId, VideoSourceMode activeSource);

        void onLocalFrameCaptured(BufferedImage localFrame, VideoSourceMode sourceMode, boolean cameraEnabled);

        void onRemoteFrameReceived(BufferedImage remoteFrame, int fps, long latencyMs);

        void onSourceModeChanged(VideoSourceMode sourceMode, String note);

        void onVideoCallEnded(PeerInfo peer, String callId, String reason, long durationSeconds);

        void onCallWarning(String warning);

        default void onLatencyUpdated(int fps, long latencyMs) {
        }
    }

    private static class FrameAssembly {
        final int totalChunks;
        final byte[][] parts;
        final boolean[] received;
        final long createdAtMs;
        int receivedCount = 0;

        FrameAssembly(int totalChunks) {
            this.totalChunks = totalChunks;
            this.parts = new byte[totalChunks][];
            this.received = new boolean[totalChunks];
            this.createdAtMs = System.currentTimeMillis();
        }
    }

    private final ClientSessionContext context;
    private final PeerNetworkManager peerNetwork;
    private final ClientUdpService udpService;

    private final ExecutorService callExecutor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "p2p-video-call");
        t.setDaemon(true);
        return t;
    });
    private final ScheduledExecutorService timeoutScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "p2p-video-timer");
        t.setDaemon(true);
        return t;
    });

    private volatile State state = State.IDLE;
    private volatile PeerInfo activePeer;
    private volatile String activeCallId;
    private volatile long callConnectedAtMs;
    private volatile boolean micMuted = false;
    private volatile boolean cameraEnabled = true;
    private volatile VideoSourceMode activeSourceMode = VideoSourceMode.VIRTUAL_CAMERA;
    private volatile Webcam activeWebcam = null;
    private volatile Robot screenRobot = null;
    private volatile String fallbackNote = "";

    private volatile TargetDataLine micLine;
    private volatile SourceDataLine speakerLine;
    private final ArrayBlockingQueue<byte[]> audioJitterQueue = new ArrayBlockingQueue<>(32);
    private final AtomicInteger audioSeqCounter = new AtomicInteger(0);
    private volatile int lastPlayedAudioSeq = -1;

    private final Map<Integer, FrameAssembly> videoAssemblies = new ConcurrentHashMap<>();
    private final AtomicInteger videoFrameIdCounter = new AtomicInteger(0);
    private final AtomicInteger benchmarkPingSeq = new AtomicInteger(700000);
    private volatile int lastDisplayedFrameId = -1;
    private volatile long fpsWindowStartMs = System.currentTimeMillis();
    private final AtomicInteger fpsFrameCount = new AtomicInteger(0);
    private volatile int measuredFps = 0;
    private volatile long measuredLatencyMs = 0;
    private volatile int virtualTick = 0;
    private volatile InetAddress lastRemoteVideoAddr = null;
    private volatile int lastRemoteVideoPort = 0;
    private volatile ScheduledFuture<?> ringTimeoutFuture = null;
    private volatile Supplier<Rectangle> excludeDialogBoundsSupplier = null;

    private volatile VideoCallUiCallback uiCallback;

    public VideoCallManager(ClientSessionContext context,
                            PeerNetworkManager peerNetwork,
                            ClientUdpService udpService) {
        this.context = context;
        this.peerNetwork = peerNetwork;
        this.udpService = udpService;
    }

    public void setUiCallback(VideoCallUiCallback uiCallback) {
        this.uiCallback = uiCallback;
    }

    public void setExcludeDialogBoundsSupplier(Supplier<Rectangle> excludeDialogBoundsSupplier) {
        this.excludeDialogBoundsSupplier = excludeDialogBoundsSupplier;
    }

    public int getMeasuredFps() {
        return measuredFps;
    }

    public long getMeasuredLatencyMs() {
        return measuredLatencyMs;
    }

    public synchronized boolean isInCall() {
        return state != State.IDLE;
    }

    public State getState() {
        return state;
    }

    public VideoSourceMode getActiveSourceMode() {
        return activeSourceMode;
    }

    public boolean isMicMuted() {
        return micMuted;
    }

    public void setMicMuted(boolean micMuted) {
        this.micMuted = micMuted;
    }

    public boolean toggleMicMute() {
        micMuted = !micMuted;
        return micMuted;
    }

    public boolean isCameraEnabled() {
        return cameraEnabled;
    }

    public boolean toggleCameraEnabled() {
        cameraEnabled = !cameraEnabled;
        return cameraEnabled;
    }

    public long getCallDurationSeconds() {
        if (state != State.IN_CALL || callConnectedAtMs <= 0) {
            return 0L;
        }
        return Math.max(0L, (System.currentTimeMillis() - callConnectedAtMs) / 1000L);
    }

    public synchronized boolean startOutgoingVideoCall(PeerInfo target) {
        if (state != State.IDLE || target == null) {
            return false;
        }
        if (context.isBlockedEitherWayLocal(target.getUsername())) {
            if (uiCallback != null) {
                uiCallback.onCallWarning("Bạn đã bị người này chặn hoặc đang chặn người này");
            }
            return false;
        }
        state = State.OUTGOING_RINGING;
        activePeer = target;
        activeCallId = UUID.randomUUID().toString();
        micMuted = false;
        cameraEnabled = true;

        final String callId = activeCallId;
        if (uiCallback != null) {
            uiCallback.onOutgoingVideoCallStarted(target, callId);
        }

        callExecutor.submit(() -> {
            try {
                peerNetwork.sendCallSignal(target, PacketType.VIDEO_CALL_INVITE, callId, "Video Call P2P");
            } catch (Exception ex) {
                endCall("Không thể gửi lời mời Video: " + ex.getMessage(), false);
            }
        });

        cancelRingTimeout();
        ringTimeoutFuture = timeoutScheduler.schedule(() -> {
            if (state == State.OUTGOING_RINGING && callId.equals(activeCallId)) {
                endCall("Không có phản hồi.", true);
            }
        }, 35, TimeUnit.SECONDS);
        return true;
    }

    public synchronized void handleCallSignal(PeerInfo remotePeer, TcpPacket pkt) {
        if (remotePeer == null || pkt == null) {
            return;
        }
        if (context.isBlockedEitherWayLocal(remotePeer.getUsername())) {
            return;
        }
        String type = pkt.getType();
        String callId = pkt.getData() != null && pkt.getData().has("callId")
                ? pkt.getData().get("callId").getAsString()
                : null;
        if (pkt.getData() != null) {
            if (pkt.getData().has("udpPort")) {
                remotePeer.setUdpPort(pkt.getData().get("udpPort").getAsInt());
            }
            if (pkt.getData().has("ip")) {
                remotePeer.setIp(pkt.getData().get("ip").getAsString());
            }
        }

        switch (type) {
            case PacketType.VIDEO_CALL_INVITE -> {
                if (state != State.IDLE) {
                    callExecutor.submit(() -> {
                        try {
                            peerNetwork.sendCallSignal(remotePeer, PacketType.VIDEO_CALL_REJECT, callId, "Người dùng đang bận.");
                        } catch (Exception ignored) {
                        }
                    });
                    return;
                }
                state = State.INCOMING_RINGING;
                activePeer = remotePeer;
                activeCallId = callId != null ? callId : UUID.randomUUID().toString();
                micMuted = false;
                cameraEnabled = true;
                if (uiCallback != null) {
                    uiCallback.onIncomingVideoCall(remotePeer, activeCallId);
                }
            }
            case PacketType.VIDEO_CALL_ACCEPT -> {
                if (state == State.OUTGOING_RINGING
                        && (callId == null || callId.equals(activeCallId))) {
                    activePeer = remotePeer;
                    enterInCall();
                }
            }
            case PacketType.VIDEO_CALL_REJECT -> {
                if (state == State.OUTGOING_RINGING && (callId == null || callId.equals(activeCallId))) {
                    String reason = pkt.getMessage() != null ? pkt.getMessage() : "Đối phương đã từ chối cuộc gọi Video.";
                    endCall(reason, false);
                }
            }
            case PacketType.VIDEO_CALL_END -> {
                if (state != State.IDLE && activePeer != null
                        && remotePeer.getUsername().equalsIgnoreCase(activePeer.getUsername())) {
                    endCall("Đối phương đã kết thúc cuộc gọi Video.", false);
                }
            }
            default -> {
            }
        }
    }

    public synchronized void acceptIncomingCall() {
        if (state != State.INCOMING_RINGING || activePeer == null) {
            return;
        }
        cameraEnabled = true;
        micMuted = false;
        final PeerInfo caller = activePeer;
        final String callId = activeCallId;
        enterInCall();
        callExecutor.submit(() -> {
            try {
                peerNetwork.sendCallSignal(caller, PacketType.VIDEO_CALL_ACCEPT, callId, "Accepted");
            } catch (Exception ex) {
                endCall("Lỗi gửi phản hồi VIDEO_CALL_ACCEPT: " + ex.getMessage(), false);
            }
        });
    }

    public synchronized void rejectIncomingCall() {
        if (state != State.INCOMING_RINGING || activePeer == null) {
            return;
        }
        final PeerInfo caller = activePeer;
        final String callId = activeCallId;
        state = State.IDLE;
        activePeer = null;
        activeCallId = null;
        callExecutor.submit(() -> {
            try {
                peerNetwork.sendCallSignal(caller, PacketType.VIDEO_CALL_REJECT, callId, "Người nhận đã từ chối.");
            } catch (Exception ignored) {
            }
        });
        if (uiCallback != null) {
            uiCallback.onVideoCallEnded(caller, callId, "Đã từ chối cuộc gọi Video", 0);
        }
    }

    private void enterInCall() {
        cancelRingTimeout();
        state = State.IN_CALL;
        cameraEnabled = true;
        micMuted = false;
        callConnectedAtMs = System.currentTimeMillis();
        audioSeqCounter.set(0);
        videoFrameIdCounter.set(0);
        lastPlayedAudioSeq = -1;
        lastDisplayedFrameId = -1;
        fpsFrameCount.set(0);
        measuredFps = 0;
        measuredLatencyMs = 0;
        lastRemoteVideoAddr = null;
        lastRemoteVideoPort = 0;
        fpsWindowStartMs = System.currentTimeMillis();
        audioJitterQueue.clear();
        videoAssemblies.clear();

        final PeerInfo peer = activePeer;
        final String callId = activeCallId;

        callExecutor.submit(() -> startLatencyProbeLoop(callId));
        callExecutor.submit(() -> startAudioMedia(callId));
        callExecutor.submit(() -> {
            initBestVideoSource(VideoSourceMode.WEBCAM);
            if (uiCallback != null && state == State.IN_CALL) {
                uiCallback.onVideoCallConnected(peer, callId, activeSourceMode);
                if (!fallbackNote.isBlank()) {
                    uiCallback.onSourceModeChanged(activeSourceMode, fallbackNote);
                }
            }
            startVideoCaptureLoop(callId);
        });
    }

    public void switchVideoSource() {
        if (state != State.IN_CALL) {
            return;
        }
        callExecutor.submit(() -> {
            VideoSourceMode next = switch (activeSourceMode) {
                case WEBCAM -> VideoSourceMode.SCREEN_SHARE;
                case SCREEN_SHARE -> VideoSourceMode.VIRTUAL_CAMERA;
                case VIRTUAL_CAMERA -> VideoSourceMode.WEBCAM;
            };
            closeWebcamSafe();
            initBestVideoSource(next);
            if (uiCallback != null) {
                uiCallback.onSourceModeChanged(activeSourceMode, fallbackNote);
            }
        });
    }

    private synchronized void initBestVideoSource(VideoSourceMode preferred) {
        fallbackNote = "";
        if (preferred == VideoSourceMode.WEBCAM) {
            if (tryOpenWebcamSafe()) {
                activeSourceMode = VideoSourceMode.WEBCAM;
                return;
            }
            // Fallback directly to Virtual Camera (never auto-fallback to Screen Share to avoid mirror recursion)
            fallbackNote = "Webcam bận/không khả dụng -> tự động dùng Camera ảo (bấm Chuyển nguồn để chia sẻ màn hình)";
            activeSourceMode = VideoSourceMode.VIRTUAL_CAMERA;
            return;
        }
        if (preferred == VideoSourceMode.SCREEN_SHARE) {
            if (tryInitScreenRobot()) {
                activeSourceMode = VideoSourceMode.SCREEN_SHARE;
                return;
            }
            fallbackNote = "Không hỗ trợ Robot screen capture -> chuyển Camera ảo";
            activeSourceMode = VideoSourceMode.VIRTUAL_CAMERA;
            return;
        }
        activeSourceMode = VideoSourceMode.VIRTUAL_CAMERA;
    }

    private boolean tryOpenWebcamSafe() {
        try {
            Webcam candidate = null;
            List<Webcam> cams = Webcam.getWebcams(1500);
            if (cams != null) {
                for (Webcam w : cams) {
                    if (w != null && !w.getLock().isLocked()) {
                        candidate = w;
                        break;
                    }
                }
            }
            if (candidate == null) {
                Webcam def = Webcam.getDefault(1500);
                if (def != null && !def.getLock().isLocked()) {
                    candidate = def;
                }
            }
            if (candidate == null) {
                return false;
            }
            Dimension qvga = WebcamResolution.QVGA.getSize();
            Dimension chosen = null;
            Dimension[] supported = candidate.getViewSizes();
            if (supported != null && supported.length > 0) {
                for (Dimension d : supported) {
                    if (d.width == qvga.width && d.height == qvga.height) {
                        chosen = d;
                        break;
                    }
                }
                if (chosen == null) {
                    chosen = supported[0];
                    for (Dimension d : supported) {
                        if (d.width <= 640 && d.height <= 480) {
                            chosen = d;
                            break;
                        }
                    }
                }
            }
            try {
                candidate.setViewSize(chosen != null ? chosen : qvga);
            } catch (Throwable ignored) {
            }
            if (candidate.open(true)) {
                activeWebcam = candidate;
                return true;
            }
            return false;
        } catch (Throwable t) {
            activeWebcam = null;
            return false;
        }
    }

    private boolean tryInitScreenRobot() {
        try {
            if (screenRobot == null) {
                screenRobot = new Robot();
            }
            return true;
        } catch (Throwable t) {
            screenRobot = null;
            return false;
        }
    }

    private void startVideoCaptureLoop(String callId) {
        final long frameIntervalMs = 1000L / ProtocolConstants.VIDEO_TARGET_FPS;
        int webcamNullStreak = 0;

        while (state == State.IN_CALL && callId.equals(activeCallId)) {
            long startMs = System.currentTimeMillis();
            try {
                BufferedImage frame = null;
                if (cameraEnabled) {
                    if (activeSourceMode == VideoSourceMode.WEBCAM) {
                        frame = grabWebcamFrameSafe();
                        if (frame == null) {
                            webcamNullStreak++;
                            if (webcamNullStreak >= 45) {
                                closeWebcamSafe();
                                initBestVideoSource(VideoSourceMode.VIRTUAL_CAMERA);
                                if (uiCallback != null) {
                                    uiCallback.onSourceModeChanged(activeSourceMode, "Webcam không phản hồi -> chuyển Camera ảo");
                                }
                                webcamNullStreak = 0;
                                continue;
                            }
                        } else {
                            webcamNullStreak = 0;
                        }
                    } else if (activeSourceMode == VideoSourceMode.SCREEN_SHARE) {
                        frame = grabScreenShareFrameSafe();
                    }
                    if (frame == null && activeSourceMode != VideoSourceMode.WEBCAM) {
                        frame = renderVirtualCameraFrame();
                    }
                } else {
                    frame = renderCameraOffFrame();
                }

                if (frame != null) {
                    if (uiCallback != null) {
                        uiCallback.onLocalFrameCaptured(frame, activeSourceMode, cameraEnabled);
                    }
                    if (cameraEnabled && activePeer != null
                            && activePeer.getIp() != null && activePeer.getUdpPort() > 0) {
                        byte[] jpeg = encodeJpeg(frame, ProtocolConstants.VIDEO_JPEG_QUALITY);
                        sendFragmentedVideoFrame(activePeer.getIp(), activePeer.getUdpPort(), jpeg);
                    }
                }

                long elapsed = System.currentTimeMillis() - startMs;
                long sleep = Math.max(5L, frameIntervalMs - elapsed);
                Thread.sleep(sleep);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception ignored) {
            }
        }
        closeWebcamSafe();
    }

    private BufferedImage grabWebcamFrameSafe() {
        try {
            Webcam cam = activeWebcam;
            if (cam == null || !cam.isOpen()) {
                return null;
            }
            BufferedImage raw = cam.getImage();
            if (raw == null) {
                return null;
            }
            return resizeToStandard(raw);
        } catch (Throwable t) {
            return null;
        }
    }

    private BufferedImage grabScreenShareFrameSafe() {
        try {
            Robot robot = screenRobot;
            if (robot == null) {
                return null;
            }
            Dimension scr = Toolkit.getDefaultToolkit().getScreenSize();
            int capW = Math.min(scr.width, 960);
            int capH = Math.min(scr.height, 720);
            int x = Math.max(0, (scr.width - capW) / 2);
            int y = Math.max(0, (scr.height - capH) / 2);
            Rectangle captureRect = new Rectangle(x, y, capW, capH);
            BufferedImage raw = robot.createScreenCapture(captureRect);

            // Prevent infinite hall-of-mirrors by masking VideoCallDialog's own rectangle
            Rectangle dlgBounds = excludeDialogBoundsSupplier != null ? excludeDialogBoundsSupplier.get() : null;
            if (dlgBounds != null && captureRect.intersects(dlgBounds)) {
                Rectangle overlap = captureRect.intersection(dlgBounds);
                Graphics2D gMask = raw.createGraphics();
                gMask.setColor(new Color(15, 23, 42));
                gMask.fillRect(overlap.x - captureRect.x, overlap.y - captureRect.y, overlap.width, overlap.height);
                gMask.setColor(new Color(148, 163, 184));
                gMask.setFont(new Font("Segoe UI", Font.BOLD, 16));
                int labelX = (overlap.x - captureRect.x) + Math.max(16, overlap.width / 2 - 140);
                int labelY = (overlap.y - captureRect.y) + Math.max(30, overlap.height / 2);
                gMask.drawString("Cua so Video Call (Da an tranh lap guong)", labelX, labelY);
                gMask.dispose();
            }

            BufferedImage resized = resizeToStandard(raw);
            Graphics2D g2 = resized.createGraphics();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(new Color(15, 23, 42, 180));
            g2.fillRoundRect(6, 6, 175, 20, 8, 8);
            g2.setColor(new Color(186, 230, 253));
            g2.setFont(new Font("Segoe UI", Font.BOLD, 10));
            g2.drawString("Che do du phong: Man hinh", 12, 20);
            g2.dispose();
            return resized;
        } catch (Throwable t) {
            activeSourceMode = VideoSourceMode.VIRTUAL_CAMERA;
            return renderVirtualCameraFrame();
        }
    }

    private BufferedImage renderVirtualCameraFrame() {
        int w = ProtocolConstants.VIDEO_WIDTH;
        int h = ProtocolConstants.VIDEO_HEIGHT;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = img.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        GradientPaint gp = new GradientPaint(0, 0, new Color(30, 41, 59), w, h, new Color(37, 99, 235));
        g2.setPaint(gp);
        g2.fillRect(0, 0, w, h);

        virtualTick++;
        g2.setColor(new Color(96, 165, 250, 90));
        int prevY = h / 2;
        for (int x = 0; x < w; x += 4) {
            int waveY = (int) (h * 0.68 + Math.sin((x + virtualTick * 6.0) * 0.045) * 18.0);
            g2.drawLine(Math.max(0, x - 4), prevY, x, waveY);
            prevY = waveY;
        }

        int cx = w / 2;
        int cy = h / 2 - 18;
        int pulse = 32 + (virtualTick % 16);
        g2.setColor(new Color(56, 189, 248, 80));
        g2.drawOval(cx - pulse, cy - pulse, pulse * 2, pulse * 2);

        g2.setColor(new Color(15, 23, 42, 190));
        g2.fillRoundRect(14, 14, w - 28, 36, 10, 10);
        g2.setColor(Color.WHITE);
        g2.setFont(new Font("Segoe UI", Font.BOLD, 13));
        g2.drawString("@" + context.getUsername() + " • " + new SimpleDateFormat("HH:mm:ss").format(new Date()), 24, 37);

        g2.setColor(new Color(224, 242, 254));
        g2.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        g2.drawString("Camera ao du phong (Fallback Mode)", 56, h - 18);
        g2.dispose();
        return img;
    }

    private BufferedImage renderCameraOffFrame() {
        int w = ProtocolConstants.VIDEO_WIDTH;
        int h = ProtocolConstants.VIDEO_HEIGHT;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = img.createGraphics();
        g2.setColor(new Color(15, 23, 42));
        g2.fillRect(0, 0, w, h);
        g2.setColor(new Color(148, 163, 184));
        g2.setFont(new Font("Segoe UI", Font.BOLD, 13));
        g2.drawString("Camera da tat", w / 2 - 44, h / 2);
        g2.dispose();
        return img;
    }

    private static BufferedImage resizeToStandard(BufferedImage src) {
        int w = ProtocolConstants.VIDEO_WIDTH;
        int h = ProtocolConstants.VIDEO_HEIGHT;
        BufferedImage dst = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = dst.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        Image scaled = src.getScaledInstance(w, h, Image.SCALE_SMOOTH);
        g2.drawImage(scaled, 0, 0, w, h, null);
        g2.dispose();
        return dst;
    }

    private static byte[] encodeJpeg(BufferedImage img, float quality) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(16384);
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) {
            ImageIO.write(img, "jpg", baos);
            return baos.toByteArray();
        }
        ImageWriter writer = writers.next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        if (param.canWriteCompressed()) {
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
        }
        try (MemoryCacheImageOutputStream ios = new MemoryCacheImageOutputStream(baos)) {
            writer.setOutput(ios);
            writer.write(null, new IIOImage(img, null, null), param);
        } finally {
            writer.dispose();
        }
        return baos.toByteArray();
    }

    private void sendFragmentedVideoFrame(String targetIp, int targetUdpPort, byte[] jpegBytes) throws Exception {
        int maxPayload = ProtocolConstants.VIDEO_UDP_MAX_PAYLOAD_BYTES;
        int totalChunks = Math.max(1, (jpegBytes.length + maxPayload - 1) / maxPayload);
        int frameId = videoFrameIdCounter.incrementAndGet();

        for (int idx = 0; idx < totalChunks; idx++) {
            int offset = idx * maxPayload;
            int chunkLen = Math.min(maxPayload, jpegBytes.length - offset);
            ByteBuffer bb = ByteBuffer.allocate(ProtocolConstants.VIDEO_UDP_HEADER_BYTES + chunkLen);
            bb.put(ProtocolConstants.VIDEO_UDP_MAGIC);
            bb.putInt(frameId);
            bb.putShort((short) idx);
            bb.putShort((short) totalChunks);
            bb.put(jpegBytes, offset, chunkLen);
            udpService.sendRawUdpPacket(targetIp, targetUdpPort, bb.array());
        }
    }

    public void handleIncomingVideoFragment(int frameId, int chunkIndex, int totalChunks,
                                            byte[] payload, InetAddress senderAddress, int senderPort) {
        if (state != State.IN_CALL) {
            return;
        }
        if (senderAddress != null && senderPort > 0) {
            lastRemoteVideoAddr = senderAddress;
            lastRemoteVideoPort = senderPort;
        }
        if (frameId <= lastDisplayedFrameId || totalChunks <= 0 || totalChunks > 128
                || chunkIndex < 0 || chunkIndex >= totalChunks) {
            return;
        }

        // Cleanup old incomplete frames to keep memory bounded
        long now = System.currentTimeMillis();
        if (videoAssemblies.size() > 12) {
            videoAssemblies.entrySet().removeIf(e ->
                    e.getKey() <= lastDisplayedFrameId || (now - e.getValue().createdAtMs) > 800);
        }

        FrameAssembly asm = videoAssemblies.computeIfAbsent(frameId, k -> new FrameAssembly(totalChunks));
        byte[] completedJpeg = null;
        synchronized (asm) {
            if (asm.totalChunks != totalChunks || asm.received[chunkIndex]) {
                return;
            }
            asm.parts[chunkIndex] = payload;
            asm.received[chunkIndex] = true;
            asm.receivedCount++;
            if (asm.receivedCount == asm.totalChunks) {
                int totalLen = 0;
                for (byte[] part : asm.parts) {
                    if (part == null) {
                        return;
                    }
                    totalLen += part.length;
                }
                completedJpeg = new byte[totalLen];
                int pos = 0;
                for (byte[] part : asm.parts) {
                    System.arraycopy(part, 0, completedJpeg, pos, part.length);
                    pos += part.length;
                }
            }
        }

        if (completedJpeg != null) {
            videoAssemblies.remove(frameId);
            if (frameId <= lastDisplayedFrameId) {
                return;
            }
            lastDisplayedFrameId = frameId;
            videoAssemblies.keySet().removeIf(id -> id < frameId);
            try {
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(completedJpeg));
                if (img != null) {
                    int cnt = fpsFrameCount.incrementAndGet();
                    long elapsed = now - fpsWindowStartMs;
                    if (elapsed >= 1000L) {
                        measuredFps = (int) Math.round(cnt * 1000.0 / elapsed);
                        fpsFrameCount.set(0);
                        fpsWindowStartMs = now;
                    }
                    if (uiCallback != null) {
                        uiCallback.onRemoteFrameReceived(img, measuredFps, measuredLatencyMs);
                    }
                }
            } catch (Exception ignored) {
            }
        }
    }

    private void startLatencyProbeLoop(String callId) {
        while (state == State.IN_CALL && callId.equals(activeCallId)) {
            try {
                String probeIp = null;
                int probePort = 0;
                if (lastRemoteVideoAddr != null && lastRemoteVideoPort > 0) {
                    probeIp = lastRemoteVideoAddr.getHostAddress();
                    probePort = lastRemoteVideoPort;
                } else {
                    PeerInfo target = activePeer;
                    if (target != null && target.getIp() != null && target.getUdpPort() > 0) {
                        probeIp = target.getIp();
                        probePort = target.getUdpPort();
                    }
                }
                if (probeIp != null && probePort > 0) {
                    int seq = benchmarkPingSeq.incrementAndGet();
                    CompletableFuture<Long> fut = udpService.sendUdpBenchmarkPing(probeIp, probePort, seq, 0);
                    Long rttNanos = fut.get(900, TimeUnit.MILLISECONDS);
                    if (rttNanos != null) {
                        measuredLatencyMs = Math.max(1L, Math.round(rttNanos / 1_000_000.0));
                        if (uiCallback != null && state == State.IN_CALL) {
                            uiCallback.onLatencyUpdated(measuredFps, measuredLatencyMs);
                        }
                    }
                }
                Thread.sleep(1000);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception ignored) {
                try {
                    Thread.sleep(500);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    private void cancelRingTimeout() {
        ScheduledFuture<?> fut = ringTimeoutFuture;
        if (fut != null) {
            fut.cancel(false);
            ringTimeoutFuture = null;
        }
    }

    private void startAudioMedia(String callId) {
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
            }
        } catch (Exception e) {
            if (uiCallback != null) {
                uiCallback.onCallWarning("Cảnh báo micro: " + e.getMessage());
            }
        }

        try {
            DataLine.Info spkInfo = new DataLine.Info(SourceDataLine.class, format);
            if (AudioSystem.isLineSupported(spkInfo)) {
                speakerLine = (SourceDataLine) AudioSystem.getLine(spkInfo);
                speakerLine.open(format, ProtocolConstants.VOICE_PCM_BYTES * 8);
                speakerLine.start();
            }
        } catch (Exception e) {
            if (uiCallback != null) {
                uiCallback.onCallWarning("Cảnh báo loa: " + e.getMessage());
            }
        }

        callExecutor.submit(() -> audioCaptureLoop(callId));
        callExecutor.submit(() -> audioPlaybackLoop(callId));
    }

    private void audioCaptureLoop(String callId) {
        byte[] pcm = new byte[ProtocolConstants.VOICE_PCM_BYTES];
        while (state == State.IN_CALL && callId.equals(activeCallId)) {
            try {
                if (micLine == null || !micLine.isOpen()) {
                    Thread.sleep(20);
                    continue;
                }
                int read = micLine.read(pcm, 0, pcm.length);
                if (read > 0 && !micMuted && activePeer != null && activePeer.getIp() != null && activePeer.getUdpPort() > 0) {
                    int seq = audioSeqCounter.incrementAndGet();
                    ByteBuffer bb = ByteBuffer.allocate(ProtocolConstants.VOICE_PACKET_BYTES);
                    bb.putInt(seq);
                    bb.putLong(System.currentTimeMillis());
                    bb.put(pcm, 0, ProtocolConstants.VOICE_PCM_BYTES);
                    udpService.sendVoicePacket(activePeer.getIp(), activePeer.getUdpPort(), bb.array());
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception ignored) {
            }
        }
    }

    private void audioPlaybackLoop(String callId) {
        while (state == State.IN_CALL && callId.equals(activeCallId)) {
            try {
                byte[] pcm = audioJitterQueue.poll(60, TimeUnit.MILLISECONDS);
                if (pcm != null && speakerLine != null && speakerLine.isOpen()) {
                    speakerLine.write(pcm, 0, pcm.length);
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception ignored) {
            }
        }
    }

    public void handleIncomingVoicePacket(int seq, long timestamp, byte[] pcmData, InetAddress addr, int port) {
        if (state != State.IN_CALL || pcmData == null || pcmData.length != ProtocolConstants.VOICE_PCM_BYTES) {
            return;
        }
        if (seq <= lastPlayedAudioSeq) {
            return;
        }
        lastPlayedAudioSeq = seq;
        while (audioJitterQueue.size() >= 24) {
            audioJitterQueue.poll();
        }
        audioJitterQueue.offer(pcmData);
    }

    public void endCall(String reason, boolean sendSignalToRemote) {
        PeerInfo peerSnap;
        String callIdSnap;
        long durationSeconds;
        synchronized (this) {
            if (state == State.IDLE) {
                return;
            }
            cancelRingTimeout();
            peerSnap = activePeer;
            callIdSnap = activeCallId;
            durationSeconds = getCallDurationSeconds();
            state = State.IDLE;
            activePeer = null;
            activeCallId = null;
            callConnectedAtMs = 0L;
        }

        closeAudioLines();
        closeWebcamSafe();
        audioJitterQueue.clear();
        videoAssemblies.clear();

        if (sendSignalToRemote && peerSnap != null) {
            callExecutor.submit(() -> {
                try {
                    peerNetwork.sendCallSignal(peerSnap, PacketType.VIDEO_CALL_END, callIdSnap, reason);
                } catch (Exception ignored) {
                }
            });
        }
        if (uiCallback != null && peerSnap != null) {
            uiCallback.onVideoCallEnded(peerSnap, callIdSnap, reason, durationSeconds);
        }
    }

    public synchronized void handlePeerDisconnected(String username) {
        if (state != State.IDLE && activePeer != null && activePeer.getUsername().equalsIgnoreCase(username)) {
            endCall("Đối phương đã ngắt kết nối.", false);
        }
    }

    private void closeWebcamSafe() {
        try {
            if (activeWebcam != null) {
                activeWebcam.close();
            }
        } catch (Throwable ignored) {
        } finally {
            activeWebcam = null;
        }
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
        endCall("Client stopped", false);
        callExecutor.shutdownNow();
        timeoutScheduler.shutdownNow();
    }
}
