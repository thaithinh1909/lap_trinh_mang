package com.hybridp2p.client.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.hybridp2p.client.video.VideoCallManager;
import com.hybridp2p.client.video.VideoCallManager.VideoSourceMode;
import com.hybridp2p.common.model.PeerInfo;
import com.hybridp2p.common.ui.UiTheme;
import com.hybridp2p.common.ui.VectorIcons;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/**
 * Dark studio P2P Video Call dialog featuring large remote video feed,
 * FPS & latency HUD, bottom-right Picture-in-Picture (PiP) local camera preview,
 * Mic / Camera / Source Switch / End Call controls, and safe resource teardown on close.
 */
public class VideoCallDialog extends JDialog {

    private static final Color BG_STUDIO = new Color(11, 17, 32);
    private static final Color CARD_GLASS = new Color(30, 41, 59, 220);

    private final VideoCallManager manager;

    private final JLabel peerTitleLabel = new JLabel("Cuộc gọi Video P2P");
    private final JLabel hudBadgeLabel = new JLabel("Đang thiết lập...");
    private final JLabel warningLabel = new JLabel(" ");
    private final VideoSurfacePanel remoteVideoPanel = new VideoSurfacePanel(true);
    private final VideoSurfacePanel localPipPanel = new VideoSurfacePanel(false);
    private final JLayeredPane videoStage = new JLayeredPane();

    private final JPanel incomingActions = new JPanel(new FlowLayout(FlowLayout.CENTER, 18, 4));
    private final JPanel activeActions = new JPanel(new FlowLayout(FlowLayout.CENTER, 16, 4));
    private final java.awt.CardLayout footerCards = new java.awt.CardLayout();
    private final JPanel footerStack = new JPanel(footerCards);
    private final JButton micBtn = new JButton();
    private final JButton camBtn = new JButton();
    private final JButton sourceSwitchBtn = new JButton("Chuyển nguồn");
    private final JButton endBtn = new JButton();
    private final Timer durationTimer;

    private volatile BufferedImage lastRemoteFrame;
    private volatile BufferedImage lastLocalFrame;
    private volatile boolean incomingMode = false;
    private volatile java.awt.Rectangle screenBoundsSnapshot = null;

    public VideoCallDialog(Frame owner, VideoCallManager manager) {
        super(owner, "Cuộc gọi Video P2P", ModalityType.MODELESS);
        this.manager = manager;
        this.durationTimer = new Timer(1000, e -> refreshTimerOnly());

        setSize(900, 620);
        setMinimumSize(new Dimension(700, 500));
        setLocationRelativeTo(owner);
        setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                manager.endCall("Đóng cửa sổ Video", true);
            }
        });
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentMoved(ComponentEvent e) {
                captureDialogScreenBounds();
            }

            @Override
            public void componentResized(ComponentEvent e) {
                captureDialogScreenBounds();
            }

            @Override
            public void componentShown(ComponentEvent e) {
                captureDialogScreenBounds();
            }
        });
        manager.setExcludeDialogBoundsSupplier(() -> isVisible() ? screenBoundsSnapshot : null);
        buildUi();
    }

    private void captureDialogScreenBounds() {
        try {
            if (isShowing()) {
                java.awt.Point loc = getLocationOnScreen();
                screenBoundsSnapshot = new java.awt.Rectangle(loc.x, loc.y, getWidth(), getHeight());
            }
        } catch (Exception ignored) {
        }
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setBackground(BG_STUDIO);
        root.setBorder(BorderFactory.createEmptyBorder(14, 18, 16, 18));

        // Top HUD bar
        JPanel topBar = new JPanel(new BorderLayout(12, 0));
        topBar.setOpaque(false);

        JPanel leftInfo = new JPanel();
        leftInfo.setOpaque(false);
        leftInfo.setLayout(new BoxLayout(leftInfo, BoxLayout.Y_AXIS));
        peerTitleLabel.setFont(new Font("Segoe UI", Font.BOLD, 16));
        peerTitleLabel.setForeground(Color.WHITE);
        warningLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        warningLabel.setForeground(new Color(251, 191, 36));
        leftInfo.add(peerTitleLabel);
        leftInfo.add(warningLabel);

        hudBadgeLabel.setFont(new Font("Consolas", Font.BOLD, 12));
        hudBadgeLabel.setForeground(new Color(125, 211, 252));
        hudBadgeLabel.setOpaque(true);
        hudBadgeLabel.setBackground(new Color(30, 41, 59));
        hudBadgeLabel.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));

        topBar.add(leftInfo, BorderLayout.WEST);
        topBar.add(hudBadgeLabel, BorderLayout.EAST);
        root.add(topBar, BorderLayout.NORTH);

        // Video stage with PiP overlay
        videoStage.setOpaque(false);
        videoStage.add(remoteVideoPanel, JLayeredPane.DEFAULT_LAYER);
        videoStage.add(localPipPanel, JLayeredPane.PALETTE_LAYER);
        videoStage.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                layoutVideoStage();
            }
        });
        root.add(videoStage, BorderLayout.CENTER);

        // Controls footer
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);

        JButton acceptBtn = new JButton("Chấp nhận Video");
        acceptBtn.setIcon(VectorIcons.get(VectorIcons.Type.VIDEO, 18, Color.WHITE));
        acceptBtn.setBackground(UiTheme.online());
        acceptBtn.setForeground(Color.WHITE);
        acceptBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        acceptBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 999; font: bold 13 \"Segoe UI\"; margin: 10,20,10,20");
        acceptBtn.addActionListener(e -> manager.acceptIncomingCall());

        JButton rejectBtn = new JButton("Từ chối");
        rejectBtn.setIcon(VectorIcons.get(VectorIcons.Type.HANGUP, 18, Color.WHITE));
        rejectBtn.setBackground(UiTheme.danger());
        rejectBtn.setForeground(Color.WHITE);
        rejectBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        rejectBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 999; font: bold 13 \"Segoe UI\"; margin: 10,20,10,20");
        rejectBtn.addActionListener(e -> manager.rejectIncomingCall());

        incomingActions.setOpaque(false);
        incomingActions.add(acceptBtn);
        incomingActions.add(rejectBtn);

        micBtn.setPreferredSize(new Dimension(52, 52));
        micBtn.setFocusPainted(false);
        micBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        micBtn.setToolTipText("Tắt / Bật Micro");
        micBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 999; borderWidth: 0");
        micBtn.addActionListener(e -> {
            manager.toggleMicMute();
            updateControlButtons();
        });

        camBtn.setPreferredSize(new Dimension(52, 52));
        camBtn.setFocusPainted(false);
        camBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        camBtn.setToolTipText("Tắt / Bật Camera");
        camBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 999; borderWidth: 0");
        camBtn.addActionListener(e -> {
            manager.toggleCameraEnabled();
            updateControlButtons();
        });

        sourceSwitchBtn.setIcon(VectorIcons.get(VectorIcons.Type.SCREEN_SHARE, 17, Color.WHITE));
        sourceSwitchBtn.setBackground(new Color(51, 65, 85));
        sourceSwitchBtn.setForeground(Color.WHITE);
        sourceSwitchBtn.setFocusPainted(false);
        sourceSwitchBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        sourceSwitchBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 999; font: bold 12 \"Segoe UI\"; margin: 12,16,12,16");
        sourceSwitchBtn.addActionListener(e -> manager.switchVideoSource());

        endBtn.setPreferredSize(new Dimension(56, 52));
        endBtn.setBackground(UiTheme.danger());
        endBtn.setIcon(VectorIcons.get(VectorIcons.Type.HANGUP, 22, Color.WHITE));
        endBtn.setFocusPainted(false);
        endBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        endBtn.setToolTipText("Kết thúc cuộc gọi Video");
        endBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 999; borderWidth: 0");
        endBtn.addActionListener(e -> manager.endCall("Bạn đã kết thúc cuộc gọi Video", true));

        activeActions.setOpaque(false);
        activeActions.add(micBtn);
        activeActions.add(camBtn);
        activeActions.add(sourceSwitchBtn);
        activeActions.add(endBtn);

        footerStack.setOpaque(false);
        footerStack.add(activeActions, "ACTIVE");
        footerStack.add(incomingActions, "INCOMING");
        footer.add(footerStack, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH);

        setContentPane(root);
        updateControlButtons();
    }

    private void layoutVideoStage() {
        int w = videoStage.getWidth();
        int h = videoStage.getHeight();
        remoteVideoPanel.setBounds(0, 0, Math.max(100, w), Math.max(100, h));
        int pipW = Math.max(150, Math.min(220, w / 4));
        int pipH = (int) (pipW * 0.75);
        localPipPanel.setBounds(Math.max(12, w - pipW - 14), Math.max(12, h - pipH - 14), pipW, pipH);
    }

    public void showOutgoingRinging(PeerInfo peer) {
        incomingMode = false;
        lastRemoteFrame = null;
        lastLocalFrame = null;
        peerTitleLabel.setText("Đang gọi Video tới " + peer.getEffectiveDisplayName() + " (@" + peer.getUsername() + ")");
        hudBadgeLabel.setText("Đang đổ chuông...");
        warningLabel.setText(" ");
        footerCards.show(footerStack, "ACTIVE");
        micBtn.setEnabled(false);
        camBtn.setEnabled(false);
        sourceSwitchBtn.setEnabled(false);
        updateControlButtons();
        layoutVideoStage();
        setLocationRelativeTo(getOwner());
        setVisible(true);
    }

    public void showIncomingRinging(PeerInfo caller) {
        incomingMode = true;
        lastRemoteFrame = null;
        lastLocalFrame = null;
        peerTitleLabel.setText(caller.getEffectiveDisplayName() + " (@" + caller.getUsername() + ") đang gọi Video...");
        hudBadgeLabel.setText("Cuộc gọi Video đến");
        warningLabel.setText(" ");
        footerCards.show(footerStack, "INCOMING");
        layoutVideoStage();
        setLocationRelativeTo(getOwner());
        setVisible(true);
    }

    public void showConnected(PeerInfo peer, VideoSourceMode sourceMode) {
        incomingMode = false;
        peerTitleLabel.setText(peer.getEffectiveDisplayName() + " (@" + peer.getUsername() + ")");
        footerCards.show(footerStack, "ACTIVE");
        micBtn.setEnabled(true);
        camBtn.setEnabled(true);
        sourceSwitchBtn.setEnabled(true);
        updateSourceText(sourceMode, "");
        updateControlButtons();
        captureDialogScreenBounds();
        if (!durationTimer.isRunning()) {
            durationTimer.start();
        }
        refreshTimerOnly();
        layoutVideoStage();
    }

    public void updateSourceText(VideoSourceMode mode, String note) {
        sourceSwitchBtn.setText("Nguồn: " + (mode != null ? mode.getLabel() : "Auto"));
        if (note != null && !note.isBlank()) {
            warningLabel.setText(note);
        }
    }

    public void updateLocalFrame(BufferedImage img) {
        lastLocalFrame = img;
        localPipPanel.repaint();
    }

    public void updateRemoteFrame(BufferedImage img, int fps, long latencyMs) {
        lastRemoteFrame = img;
        updateLatencyHud(fps, latencyMs);
        remoteVideoPanel.repaint();
    }

    public void updateLatencyHud(int fps, long latencyMs) {
        if (manager.getState() != VideoCallManager.State.IN_CALL || incomingMode) {
            return;
        }
        long sec = manager.getCallDurationSeconds();
        String rttText = latencyMs > 0 ? latencyMs + " ms" : "-- ms";
        hudBadgeLabel.setText(String.format("%02d:%02d  |  %d FPS  |  RTT: %s", sec / 60, sec % 60, fps, rttText));
    }

    private void refreshTimerOnly() {
        if (manager.getState() != VideoCallManager.State.IN_CALL || incomingMode) {
            return;
        }
        updateLatencyHud(manager.getMeasuredFps(), manager.getMeasuredLatencyMs());
    }

    public void showWarning(String warning) {
        warningLabel.setText(warning != null ? warning : " ");
    }

    private void updateControlButtons() {
        boolean muted = manager.isMicMuted();
        micBtn.setBackground(muted ? new Color(245, 158, 11) : new Color(51, 65, 85));
        micBtn.setIcon(VectorIcons.get(muted ? VectorIcons.Type.MIC_OFF : VectorIcons.Type.MIC, 20, Color.WHITE));

        boolean camOn = manager.isCameraEnabled();
        camBtn.setBackground(camOn ? new Color(51, 65, 85) : new Color(245, 158, 11));
        camBtn.setIcon(VectorIcons.get(camOn ? VectorIcons.Type.VIDEO : VectorIcons.Type.CAMERA_OFF, 20, Color.WHITE));
    }

    public void closeDialog() {
        durationTimer.stop();
        lastRemoteFrame = null;
        lastLocalFrame = null;
        setVisible(false);
    }

    private class VideoSurfacePanel extends JPanel {
        private final boolean remote;

        VideoSurfacePanel(boolean remote) {
            this.remote = remote;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

            int w = getWidth();
            int h = getHeight();
            int arc = remote ? 16 : 12;
            g2.setClip(new RoundRectangle2D.Double(0, 0, w, h, arc, arc));
            g2.setColor(remote ? new Color(15, 23, 42) : new Color(30, 41, 59));
            g2.fillRect(0, 0, w, h);

            BufferedImage img = remote ? lastRemoteFrame : lastLocalFrame;
            if (img != null) {
                double ratio = remote
                        ? Math.min((double) w / img.getWidth(), (double) h / img.getHeight())
                        : Math.max((double) w / img.getWidth(), (double) h / img.getHeight());
                int dw = (int) (img.getWidth() * ratio);
                int dh = (int) (img.getHeight() * ratio);
                int dx = (w - dw) / 2;
                int dy = (h - dh) / 2;
                g2.drawImage(img, dx, dy, dw, dh, null);
            } else {
                g2.setColor(new Color(148, 163, 184));
                g2.setFont(new Font("Segoe UI", Font.PLAIN, remote ? 14 : 11));
                String placeholder = remote ? "Đang chờ khung hình Video UDP từ đối phương..." : "Camera bạn";
                int sw = g2.getFontMetrics().stringWidth(placeholder);
                g2.drawString(placeholder, Math.max(8, (w - sw) / 2), h / 2);
            }

            g2.setClip(null);
            g2.setColor(remote ? new Color(51, 65, 85) : new Color(56, 189, 248));
            g2.drawRoundRect(0, 0, w - 1, h - 1, arc, arc);
            g2.dispose();
        }
    }
}
