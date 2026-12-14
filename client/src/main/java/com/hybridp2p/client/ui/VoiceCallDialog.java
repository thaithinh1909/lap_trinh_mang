package com.hybridp2p.client.ui;

import com.hybridp2p.client.voice.VoiceCallManager;
import com.hybridp2p.common.model.PeerInfo;
import com.hybridp2p.common.ui.UiTheme;
import com.hybridp2p.common.ui.VectorIcons;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

/**
 * Dark-card P2P Voice Call modal featuring:
 * - Animated 3 concentric pulsing wave rings around caller/callee Avatar
 * - Live mm:ss duration counter
 * - Real-time PCM audio level visualizer bar
 * - Large circular Mute/Unmute and Hang Up / Accept / Reject buttons.
 */
public class VoiceCallDialog extends JDialog {

    private static final Color MODAL_BG = new Color(0x0F172A);
    private static final Color MODAL_BORDER = new Color(0x1E293B);

    private final VoiceCallManager callManager;
    private final AvatarPanel avatarPanel = new AvatarPanel(84);
    private final PulseRingCanvas pulseCanvas = new PulseRingCanvas(avatarPanel);
    private final AudioMeterBar audioMeter = new AudioMeterBar();

    private final JLabel nameLabel = new JLabel("", SwingConstants.CENTER);
    private final JLabel statusLabel = new JLabel("", SwingConstants.CENTER);
    private final JLabel timerLabel = new JLabel("00:00", SwingConstants.CENTER);
    private final JLabel warningLabel = new JLabel(" ", SwingConstants.CENTER);

    private final JButton acceptBtn = createRoundActionButton(new Color(0x10B981), VectorIcons.Type.PHONE, "Chấp nhận cuộc gọi", 54);
    private final JButton rejectBtn = createRoundActionButton(new Color(0xEF4444), VectorIcons.Type.HANGUP, "Từ chối cuộc gọi", 54);
    private final JButton muteBtn = createRoundActionButton(new Color(0x334155), VectorIcons.Type.MIC, "Tắt / Bật Micro", 52);
    private final JButton hangUpBtn = createRoundActionButton(new Color(0xEF4444), VectorIcons.Type.HANGUP, "Kết thúc cuộc gọi", 54);

    private final Timer durationTimer;
    private final Timer animTimer;
    private float animPhase = 0.0f;
    private long connectedStartMs;

    public VoiceCallDialog(JFrame owner, VoiceCallManager callManager) {
        super(owner, "Cuộc gọi thoại P2P (UDP PCM 16kHz)", false);
        this.callManager = callManager;
        setSize(390, 460);
        setResizable(false);
        setLocationRelativeTo(owner);
        setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);

        durationTimer = new Timer(1000, e -> updateTimerText());
        animTimer = new Timer(45, e -> {
            animPhase = (animPhase + 0.032f) % 1.0f;
            float lvl = callManager.getCurrentAudioLevel();
            pulseCanvas.updateAnimation(animPhase, lvl);
            audioMeter.setLevel(lvl);
        });

        buildUi();

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (callManager.getCallState() == VoiceCallManager.CallState.INCOMING_RINGING) {
                    callManager.rejectIncomingCall();
                } else {
                    callManager.hangUp("Người dùng đóng cửa sổ cuộc gọi");
                }
            }
        });
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(12, 12)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setColor(MODAL_BG);
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.setColor(MODAL_BORDER);
                g2.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
                g2.dispose();
            }
        };
        root.setOpaque(false);
        root.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));

        JPanel center = new JPanel();
        center.setOpaque(false);
        center.setLayout(new BoxLayout(center, BoxLayout.Y_AXIS));

        pulseCanvas.setAlignmentX(Component.CENTER_ALIGNMENT);
        center.add(pulseCanvas);
        center.add(Box.createVerticalStrut(10));

        nameLabel.setFont(new Font("Segoe UI", Font.BOLD, 20));
        nameLabel.setForeground(Color.WHITE);
        nameLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        center.add(nameLabel);
        center.add(Box.createVerticalStrut(4));

        statusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        statusLabel.setForeground(new Color(0x94A3B8));
        statusLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        center.add(statusLabel);
        center.add(Box.createVerticalStrut(10));

        timerLabel.setFont(new Font("Consolas", Font.BOLD, 28));
        timerLabel.setForeground(new Color(0x38BDF8));
        timerLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        center.add(timerLabel);
        center.add(Box.createVerticalStrut(12));

        audioMeter.setAlignmentX(Component.CENTER_ALIGNMENT);
        center.add(audioMeter);
        center.add(Box.createVerticalStrut(6));

        warningLabel.setFont(new Font("Segoe UI", Font.ITALIC, 11));
        warningLabel.setForeground(new Color(0xFBBF24));
        warningLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        center.add(warningLabel);

        root.add(center, BorderLayout.CENTER);

        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 18, 4));
        btnRow.setOpaque(false);

        acceptBtn.addActionListener(e -> callManager.acceptIncomingCall());
        rejectBtn.addActionListener(e -> callManager.rejectIncomingCall());
        hangUpBtn.addActionListener(e -> callManager.hangUp("Người dùng kết thúc cuộc gọi"));
        muteBtn.addActionListener(e -> {
            boolean nextMute = !callManager.isMuted();
            callManager.setMuted(nextMute);
            muteBtn.putClientProperty("circle.bg", nextMute ? new Color(0xD97706) : new Color(0x334155));
            muteBtn.setIcon(VectorIcons.get(
                    nextMute ? VectorIcons.Type.MIC_OFF : VectorIcons.Type.MIC, 22, Color.WHITE));
            muteBtn.repaint();
        });

        btnRow.add(acceptBtn);
        btnRow.add(rejectBtn);
        btnRow.add(muteBtn);
        btnRow.add(hangUpBtn);
        root.add(btnRow, BorderLayout.SOUTH);

        setContentPane(root);
    }

    private JButton createRoundActionButton(Color bg, VectorIcons.Type iconType, String tooltip, int size) {
        JButton btn = new JButton(VectorIcons.get(iconType, 22, Color.WHITE)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color c = (Color) getClientProperty("circle.bg");
                if (c == null) {
                    c = bg;
                }
                if (getModel().isRollover()) {
                    c = c.brighter();
                }
                g2.setColor(c);
                g2.fillOval(0, 0, getWidth(), getHeight());
                g2.dispose();
                super.paintComponent(g);
            }
        };
        btn.putClientProperty("circle.bg", bg);
        btn.setPreferredSize(new Dimension(size, size));
        btn.setOpaque(false);
        btn.setContentAreaFilled(false);
        btn.setBorderPainted(false);
        btn.setFocusPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setToolTipText(tooltip);
        return btn;
    }

    public void showOutgoingRinging(PeerInfo peer) {
        durationTimer.stop();
        avatarPanel.setRingColor(MODAL_BG);
        avatarPanel.configure(peer.getEffectiveDisplayName(), peer.getAvatarColor());
        nameLabel.setText(peer.getEffectiveDisplayName());
        statusLabel.setText("Đang đổ chuông P2P...");
        timerLabel.setText("00:00");
        warningLabel.setText(" ");
        audioMeter.setVisible(false);
        acceptBtn.setVisible(false);
        rejectBtn.setVisible(false);
        muteBtn.setVisible(false);
        hangUpBtn.setVisible(true);
        animTimer.start();
        setVisible(true);
    }

    public void showIncomingRinging(PeerInfo caller) {
        durationTimer.stop();
        avatarPanel.setRingColor(MODAL_BG);
        avatarPanel.configure(caller.getEffectiveDisplayName(), caller.getAvatarColor());
        nameLabel.setText(caller.getEffectiveDisplayName());
        statusLabel.setText("Cuộc gọi thoại đến (UDP PCM)...");
        timerLabel.setText("00:00");
        warningLabel.setText(" ");
        audioMeter.setVisible(false);
        acceptBtn.setVisible(true);
        rejectBtn.setVisible(true);
        muteBtn.setVisible(false);
        hangUpBtn.setVisible(false);
        animTimer.start();
        setVisible(true);
        toFront();
    }

    public void showConnected(PeerInfo peer) {
        avatarPanel.setRingColor(MODAL_BG);
        avatarPanel.configure(peer.getEffectiveDisplayName(), peer.getAvatarColor());
        nameLabel.setText(peer.getEffectiveDisplayName());
        statusLabel.setText("Đang trò chuyện • PCM 16kHz / 20ms");
        audioMeter.setVisible(true);
        acceptBtn.setVisible(false);
        rejectBtn.setVisible(false);
        muteBtn.setVisible(true);
        muteBtn.putClientProperty("circle.bg", new Color(0x334155));
        muteBtn.setIcon(VectorIcons.get(VectorIcons.Type.MIC, 22, Color.WHITE));
        hangUpBtn.setVisible(true);
        connectedStartMs = System.currentTimeMillis();
        timerLabel.setText("00:00");
        durationTimer.start();
        if (!animTimer.isRunning()) {
            animTimer.start();
        }
        setVisible(true);
    }

    public void showAudioWarning(String warning) {
        warningLabel.setText(warning);
    }

    public void closeDialog() {
        durationTimer.stop();
        animTimer.stop();
        setVisible(false);
    }

    private void updateTimerText() {
        long sec = Math.max(0L, (System.currentTimeMillis() - connectedStartMs) / 1000L);
        timerLabel.setText(String.format("%02d:%02d", sec / 60, sec % 60));
    }

    private static class PulseRingCanvas extends JPanel {
        private float phase = 0.0f;
        private float audioLevel = 0.0f;

        PulseRingCanvas(AvatarPanel avatar) {
            setOpaque(false);
            setPreferredSize(new Dimension(176, 176));
            setMaximumSize(new Dimension(176, 176));
            setLayout(new java.awt.GridBagLayout());
            add(avatar);
        }

        void updateAnimation(float phase, float audioLevel) {
            this.phase = phase;
            this.audioLevel = audioLevel;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int cx = getWidth() / 2;
            int cy = getHeight() / 2;
            float boost = audioLevel * 12.0f;

            for (int i = 0; i < 3; i++) {
                float p = (phase + i * 0.333f) % 1.0f;
                int radius = (int) (46 + p * (36 + boost));
                int alpha = (int) Math.max(0, Math.min(180, (1.0f - p) * 165));
                g2.setColor(new Color(59, 130, 246, alpha));
                g2.setStroke(new BasicStroke(2.2f));
                g2.drawOval(cx - radius, cy - radius, radius * 2, radius * 2);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    private static class AudioMeterBar extends JComponent {
        private float level = 0.0f;

        AudioMeterBar() {
            setPreferredSize(new Dimension(240, 22));
            setMaximumSize(new Dimension(240, 22));
            setOpaque(false);
        }

        void setLevel(float level) {
            this.level = Math.max(0.0f, Math.min(1.0f, level));
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int bars = 20;
            int gap = 4;
            int barW = (getWidth() - (bars - 1) * gap) / bars;
            int activeBars = Math.round(level * bars);

            for (int i = 0; i < bars; i++) {
                int x = i * (barW + gap);
                boolean active = i < activeBars;
                if (active) {
                    if (i > 15) {
                        g2.setColor(UiTheme.warning());
                    } else if (i > 10) {
                        g2.setColor(new Color(0x38BDF8));
                    } else {
                        g2.setColor(UiTheme.online());
                    }
                } else {
                    g2.setColor(new Color(0x1E293B));
                }
                int barH = active ? 14 : 8;
                int y = (getHeight() - barH) / 2;
                g2.fillRoundRect(x, y, barW, barH, 4, 4);
            }
            g2.dispose();
        }
    }
}
