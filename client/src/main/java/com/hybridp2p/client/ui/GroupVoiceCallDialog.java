package com.hybridp2p.client.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.hybridp2p.client.voice.GroupVoiceCallManager;
import com.hybridp2p.common.model.GroupInfo;
import com.hybridp2p.common.model.PeerInfo;
import com.hybridp2p.common.ui.UiTheme;
import com.hybridp2p.common.ui.VectorIcons;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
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
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;

/**
 * Modern dark modal-less Group Voice Call studio showing P2P Mesh participants,
 * active speaker detection via PCM amplitude, Mute toggle, and Leave Call action.
 */
public class GroupVoiceCallDialog extends JDialog {

    private static final Color BG_DARK = new Color(15, 23, 42);
    private static final Color CARD_DARK = new Color(30, 41, 59);
    private static final Color BORDER_DARK = new Color(51, 65, 85);

    private final GroupVoiceCallManager manager;
    private final JLabel groupTitleLabel = new JLabel("Phòng thoại nhóm");
    private final JLabel timerLabel = new JLabel("00:00");
    private final JLabel warningLabel = new JLabel(" ");
    private final JPanel participantsPanel = new JPanel();
    private final JButton muteBtn = new JButton();
    private final JButton leaveBtn = new JButton();
    private final Timer uiRefreshTimer;

    public GroupVoiceCallDialog(Frame owner, GroupVoiceCallManager manager) {
        super(owner, "Gọi Thoại Nhóm P2P Mesh", ModalityType.MODELESS);
        this.manager = manager;
        this.uiRefreshTimer = new Timer(180, e -> refreshLiveState());

        setSize(460, 520);
        setMinimumSize(new Dimension(400, 440));
        setLocationRelativeTo(owner);
        setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                manager.endGroupVoiceCall("Rời phòng thoại");
            }
        });
        buildUi();
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(0, 14));
        root.setBackground(BG_DARK);
        root.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));

        // Header
        JPanel header = new JPanel();
        header.setOpaque(false);
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));

        JLabel badge = new JLabel("P2P MESH VOICE • UDP PCM 16kHz / MIXER");
        badge.setFont(new Font("Segoe UI", Font.BOLD, 10));
        badge.setForeground(new Color(56, 189, 248));
        badge.setAlignmentX(CENTER_ALIGNMENT);

        groupTitleLabel.setFont(new Font("Segoe UI", Font.BOLD, 18));
        groupTitleLabel.setForeground(Color.WHITE);
        groupTitleLabel.setAlignmentX(CENTER_ALIGNMENT);

        timerLabel.setFont(new Font("Consolas", Font.BOLD, 15));
        timerLabel.setForeground(new Color(148, 163, 184));
        timerLabel.setAlignmentX(CENTER_ALIGNMENT);

        warningLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        warningLabel.setForeground(new Color(251, 191, 36));
        warningLabel.setAlignmentX(CENTER_ALIGNMENT);

        header.add(badge);
        header.add(Box.createVerticalStrut(4));
        header.add(groupTitleLabel);
        header.add(Box.createVerticalStrut(4));
        header.add(timerLabel);
        header.add(Box.createVerticalStrut(4));
        header.add(warningLabel);
        root.add(header, BorderLayout.NORTH);

        // Participants List
        participantsPanel.setLayout(new BoxLayout(participantsPanel, BoxLayout.Y_AXIS));
        participantsPanel.setOpaque(false);
        JScrollPane scroll = new JScrollPane(participantsPanel);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setBorder(BorderFactory.createLineBorder(BORDER_DARK, 1, true));
        root.add(scroll, BorderLayout.CENTER);

        // Bottom Controls
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.CENTER, 22, 4));
        controls.setOpaque(false);

        muteBtn.setPreferredSize(new Dimension(56, 56));
        muteBtn.setFocusPainted(false);
        muteBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        muteBtn.setToolTipText("Tắt / Bật Micro");
        muteBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 999; borderWidth: 0");
        muteBtn.addActionListener(e -> {
            manager.toggleMute();
            updateMuteVisual();
        });

        leaveBtn.setPreferredSize(new Dimension(56, 56));
        leaveBtn.setBackground(UiTheme.danger());
        leaveBtn.setIcon(VectorIcons.get(VectorIcons.Type.HANGUP, 24, Color.WHITE));
        leaveBtn.setFocusPainted(false);
        leaveBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        leaveBtn.setToolTipText("Rời cuộc gọi nhóm");
        leaveBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 999; borderWidth: 0");
        leaveBtn.addActionListener(e -> manager.endGroupVoiceCall("Bạn đã rời cuộc gọi nhóm"));

        controls.add(muteBtn);
        controls.add(leaveBtn);
        root.add(controls, BorderLayout.SOUTH);

        setContentPane(root);
        updateMuteVisual();
    }

    public void showGroupCall(GroupInfo group, List<PeerInfo> participants) {
        groupTitleLabel.setText("Phòng: " + group.getGroupName());
        warningLabel.setText("Đang kết nối P2P Mesh Audio...");
        updateParticipantsList(participants);
        updateMuteVisual();
        if (!uiRefreshTimer.isRunning()) {
            uiRefreshTimer.start();
        }
        setLocationRelativeTo(getOwner());
        setVisible(true);
    }

    public void updateParticipantsList(List<PeerInfo> participants) {
        participantsPanel.removeAll();
        if (participants == null || participants.isEmpty()) {
            JLabel empty = new JLabel("Đang chờ thành viên tham gia...", JLabel.CENTER);
            empty.setForeground(new Color(148, 163, 184));
            empty.setFont(new Font("Segoe UI", Font.PLAIN, 13));
            participantsPanel.add(empty);
        } else {
            for (PeerInfo peer : participants) {
                participantsPanel.add(createParticipantRow(peer));
                participantsPanel.add(Box.createVerticalStrut(8));
            }
        }
        participantsPanel.revalidate();
        participantsPanel.repaint();
    }

    private JPanel createParticipantRow(PeerInfo peer) {
        int level = manager.getParticipantAudioLevel(peer.getUsername());
        boolean speaking = level >= 5;

        JPanel row = new JPanel(new BorderLayout(10, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(CARD_DARK);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                g2.setColor(speaking ? UiTheme.online() : BORDER_DARK);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                g2.dispose();
            }
        };
        row.setOpaque(false);
        row.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 64));

        AvatarPanel av = new AvatarPanel(38);
        av.configure(peer.getEffectiveDisplayName(), peer.getAvatarColor(), true, true);
        row.add(av, BorderLayout.WEST);

        JPanel info = new JPanel();
        info.setOpaque(false);
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));

        JLabel name = new JLabel(peer.getEffectiveDisplayName() + " (@" + peer.getUsername() + ")");
        name.setFont(new Font("Segoe UI", Font.BOLD, 13));
        name.setForeground(Color.WHITE);

        JLabel state = new JLabel(speaking ? "Đang nói..." : "Đang nghe • UDP " + peer.getUdpPort());
        state.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        state.setForeground(speaking ? UiTheme.online() : new Color(148, 163, 184));

        info.add(name);
        info.add(Box.createVerticalStrut(2));
        info.add(state);
        row.add(info, BorderLayout.CENTER);

        JProgressBar meter = new JProgressBar(0, 100);
        meter.setValue(level);
        meter.setPreferredSize(new Dimension(70, 8));
        meter.setForeground(UiTheme.online());
        meter.setBackground(BG_DARK);
        meter.setBorderPainted(false);
        JPanel meterWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 14));
        meterWrap.setOpaque(false);
        meterWrap.add(meter);
        row.add(meterWrap, BorderLayout.EAST);

        return row;
    }

    private void refreshLiveState() {
        if (!manager.isInCall()) {
            return;
        }
        long sec = manager.getCallDurationSeconds();
        timerLabel.setText(String.format("%02d:%02d", sec / 60, sec % 60));
        if ("Đang kết nối P2P Mesh Audio...".equals(warningLabel.getText())) {
            warningLabel.setText("Audio Mixer đang hoạt động");
        }
        updateParticipantsList(manager.getParticipantsSnapshot());
    }

    private void updateMuteVisual() {
        boolean muted = manager.isMuted();
        muteBtn.setBackground(muted ? new Color(245, 158, 11) : CARD_DARK);
        muteBtn.setIcon(VectorIcons.get(muted ? VectorIcons.Type.MIC_OFF : VectorIcons.Type.MIC, 22, Color.WHITE));
    }

    public void showAudioWarning(String warning) {
        warningLabel.setText(warning != null ? warning : " ");
    }

    public void closeDialog() {
        uiRefreshTimer.stop();
        setVisible(false);
    }
}
