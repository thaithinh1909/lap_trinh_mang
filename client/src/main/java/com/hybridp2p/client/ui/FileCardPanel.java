package com.hybridp2p.client.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.hybridp2p.client.file.FileTransferManager;
import com.hybridp2p.client.file.FileTransferManager.Status;
import com.hybridp2p.client.file.FileTransferManager.TransferRecord;
import com.hybridp2p.common.ui.UiTheme;
import com.hybridp2p.common.ui.VectorIcons;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.io.File;

/**
 * Modern file transfer card inside chat stream:
 * - Extension badge (ZIP, PDF, MP4, FILE...)
 * - File name, size, smooth rounded progress bar with % and MB/s speed
 * - Pill Pause/Resume, Open Folder / Cancel buttons, and SHA-256 Verified shield badge.
 */
public class FileCardPanel extends JPanel {

    private final TransferRecord record;
    private final FileTransferManager transferManager;

    private final JLabel nameLabel = new JLabel();
    private final JLabel sizeLabel = new JLabel();
    private final JLabel statusLabel = new JLabel();
    private final JLabel speedLabel = new JLabel();
    private final SmoothProgressBar progressBar = new SmoothProgressBar();
    private final JLabel shaBadge = new JLabel();
    private final JButton pauseResumeBtn = new JButton("Tạm dừng");
    private final JButton cancelOrOpenBtn = new JButton("Hủy");

    public FileCardPanel(TransferRecord record, FileTransferManager transferManager) {
        this.record = record;
        this.transferManager = transferManager;

        setLayout(new BorderLayout());
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(5, 14, 5, 14));

        boolean outgoing = record.isOutgoing();
        JPanel wrapper = new JPanel(new FlowLayout(outgoing ? FlowLayout.RIGHT : FlowLayout.LEFT, 8, 0));
        wrapper.setOpaque(false);

        JPanel card = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(UiTheme.cardBg());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                g2.setColor(UiTheme.borderHairline());
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
                g2.dispose();
            }
        };
        card.setOpaque(false);
        card.setPreferredSize(new Dimension(385, 150));
        card.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));

        // Top row: extension badge + filename + size
        JPanel topRow = new JPanel(new BorderLayout(10, 0));
        topRow.setOpaque(false);

        String ext = extractExtension(record.getFileName());
        JComponent extBadge = createExtensionBadge(ext);
        topRow.add(extBadge, BorderLayout.WEST);

        JPanel fileInfo = new JPanel();
        fileInfo.setLayout(new BoxLayout(fileInfo, BoxLayout.Y_AXIS));
        fileInfo.setOpaque(false);
        nameLabel.setText(record.getFileName());
        nameLabel.setFont(new Font("Segoe UI", Font.BOLD, 13));
        sizeLabel.setText((outgoing ? "Gửi đi • " : "Nhận về • ") + FileTransferManager.formatSize(record.getFileSize()));
        sizeLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        fileInfo.add(nameLabel);
        fileInfo.add(Box.createVerticalStrut(2));
        fileInfo.add(sizeLabel);
        topRow.add(fileInfo, BorderLayout.CENTER);

        card.add(topRow);
        card.add(Box.createVerticalStrut(10));

        // Custom smooth rounded progress bar
        progressBar.setPreferredSize(new Dimension(355, 8));
        progressBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 8));
        card.add(progressBar);
        card.add(Box.createVerticalStrut(7));

        // Middle row: status & speed + %
        JPanel midRow = new JPanel(new BorderLayout(6, 0));
        midRow.setOpaque(false);
        statusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        speedLabel.setFont(new Font("Segoe UI", Font.BOLD, 11));
        midRow.add(statusLabel, BorderLayout.CENTER);
        midRow.add(speedLabel, BorderLayout.EAST);
        card.add(midRow);
        card.add(Box.createVerticalStrut(8));

        // Bottom row: SHA-256 badge + pill buttons
        JPanel botRow = new JPanel(new BorderLayout(6, 0));
        botRow.setOpaque(false);

        shaBadge.setFont(new Font("Segoe UI", Font.BOLD, 11));
        shaBadge.setOpaque(false);
        shaBadge.setBorder(BorderFactory.createEmptyBorder(4, 9, 4, 9));

        JPanel badgeContainer = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(shaBadge.getBackground());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 999, 999);
                g2.dispose();
            }
        };
        badgeContainer.setOpaque(false);
        badgeContainer.add(shaBadge);

        JPanel btnGroup = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        btnGroup.setOpaque(false);
        stylePillButton(pauseResumeBtn);
        stylePillButton(cancelOrOpenBtn);
        btnGroup.add(pauseResumeBtn);
        btnGroup.add(cancelOrOpenBtn);

        botRow.add(badgeContainer, BorderLayout.WEST);
        botRow.add(btnGroup, BorderLayout.EAST);
        card.add(botRow);

        pauseResumeBtn.addActionListener(e -> {
            if (record.isPaused() || record.getStatus() == Status.INTERRUPTED) {
                transferManager.resumeTransfer(record.getFileId());
            } else {
                transferManager.pauseTransfer(record.getFileId());
            }
        });

        cancelOrOpenBtn.addActionListener(e -> {
            if (record.getStatus() == Status.COMPLETED_VERIFIED) {
                openContainingFolder(record.getLocalFile());
            } else {
                transferManager.cancelTransfer(record.getFileId());
            }
        });

        wrapper.add(card);
        add(wrapper, BorderLayout.CENTER);
        refresh();
    }

    private void stylePillButton(JButton btn) {
        btn.setFont(new Font("Segoe UI", Font.BOLD, 11));
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.putClientProperty(FlatClientProperties.STYLE, "arc: 999; margin: 4,10,4,10");
    }

    public void refresh() {
        nameLabel.setForeground(UiTheme.textPrimary());
        sizeLabel.setForeground(UiTheme.textSecondary());
        statusLabel.setForeground(UiTheme.textSecondary());
        speedLabel.setForeground(UiTheme.accent());

        int pct = record.getProgressPercent();
        progressBar.setPercent(pct);
        statusLabel.setText(record.getStatusMessage());
        String speedTxt = record.getSpeedMBps() > 0.001
                ? String.format("%.2f MB/s • %d%%", record.getSpeedMBps(), pct)
                : String.format("%d%%", pct);
        speedLabel.setText(speedTxt);

        Status st = record.getStatus();
        switch (st) {
            case COMPLETED_VERIFIED -> {
                shaBadge.setText("SHA-256 Verified");
                shaBadge.setIcon(VectorIcons.get(VectorIcons.Type.SHIELD_CHECK, 13, UiTheme.onlineText()));
                shaBadge.setBackground(UiTheme.onlineSoft());
                shaBadge.setForeground(UiTheme.onlineText());
                pauseResumeBtn.setVisible(false);
                cancelOrOpenBtn.setText("Mở thư mục");
                cancelOrOpenBtn.setIcon(VectorIcons.getThemed(VectorIcons.Type.FOLDER, 13, UiTheme::textPrimary));
                cancelOrOpenBtn.setVisible(true);
                cancelOrOpenBtn.setEnabled(true);
            }
            case FAILED_HASH, FAILED -> {
                shaBadge.setText("Lỗi SHA-256");
                shaBadge.setIcon(null);
                shaBadge.setBackground(UiTheme.dangerSoft());
                shaBadge.setForeground(UiTheme.dangerText());
                pauseResumeBtn.setVisible(false);
                cancelOrOpenBtn.setVisible(false);
            }
            case CANCELLED -> {
                shaBadge.setText("Đã hủy");
                shaBadge.setIcon(null);
                shaBadge.setBackground(UiTheme.elevatedBg());
                shaBadge.setForeground(UiTheme.textSecondary());
                pauseResumeBtn.setVisible(false);
                cancelOrOpenBtn.setVisible(false);
            }
            case PAUSED, INTERRUPTED -> {
                shaBadge.setText(st == Status.PAUSED ? "Tạm dừng" : "Gián đoạn");
                shaBadge.setIcon(null);
                shaBadge.setBackground(UiTheme.warningSoft());
                shaBadge.setForeground(UiTheme.warningText());
                pauseResumeBtn.setVisible(true);
                pauseResumeBtn.setText("Tiếp tục");
                pauseResumeBtn.setIcon(VectorIcons.getThemed(VectorIcons.Type.PLAY, 12, UiTheme::textPrimary));
                cancelOrOpenBtn.setVisible(true);
                cancelOrOpenBtn.setIcon(null);
                cancelOrOpenBtn.setText("Hủy");
            }
            default -> {
                shaBadge.setText("Đang kiểm tra");
                shaBadge.setIcon(null);
                shaBadge.setBackground(UiTheme.accentSoft());
                shaBadge.setForeground(UiTheme.accent());
                pauseResumeBtn.setVisible(true);
                pauseResumeBtn.setText("Tạm dừng");
                pauseResumeBtn.setIcon(VectorIcons.getThemed(VectorIcons.Type.PAUSE, 12, UiTheme::textPrimary));
                cancelOrOpenBtn.setVisible(true);
                cancelOrOpenBtn.setIcon(null);
                cancelOrOpenBtn.setText("Hủy");
            }
        }
        revalidate();
        repaint();
    }

    private String extractExtension(String fileName) {
        if (fileName == null) {
            return "FILE";
        }
        int dot = fileName.lastIndexOf('.');
        if (dot <= 0 || dot == fileName.length() - 1) {
            return "FILE";
        }
        String ext = fileName.substring(dot + 1).toUpperCase();
        return ext.length() > 4 ? ext.substring(0, 4) : ext;
    }

    private JComponent createExtensionBadge(String ext) {
        Color badgeColor = switch (ext) {
            case "ZIP", "RAR", "7Z" -> new Color(0xD97706);
            case "PDF" -> new Color(0xDC2626);
            case "MP4", "MKV", "MOV", "AVI" -> new Color(0x7C3AED);
            case "PNG", "JPG", "JPEG", "GIF", "WEBP" -> new Color(0x059669);
            case "DOC", "DOCX", "TXT", "MD" -> new Color(0x2563EB);
            default -> new Color(0x475569);
        };
        JLabel lbl = new JLabel(ext, SwingConstants.CENTER) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(badgeColor);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        lbl.setPreferredSize(new Dimension(42, 42));
        lbl.setMinimumSize(new Dimension(42, 42));
        lbl.setMaximumSize(new Dimension(42, 42));
        lbl.setFont(new Font("Segoe UI", Font.BOLD, 11));
        lbl.setForeground(Color.WHITE);
        return lbl;
    }

    private void openContainingFolder(File file) {
        if (file == null) {
            return;
        }
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() {
                try {
                    File target = file.getParentFile() != null && file.getParentFile().exists() ? file.getParentFile() : file;
                    if (Desktop.isDesktopSupported()) {
                        Desktop.getDesktop().open(target);
                        return null;
                    }
                    return "Đã lưu tại: " + file.getAbsolutePath();
                } catch (Exception ex) {
                    return "Đã lưu tại: " + file.getAbsolutePath();
                }
            }

            @Override
            protected void done() {
                try {
                    String msg = get();
                    if (msg != null) {
                        JOptionPane.showMessageDialog(FileCardPanel.this, msg);
                    }
                } catch (Exception ignored) {
                }
            }
        }.execute();
    }

    @Override
    public Dimension getMaximumSize() {
        Dimension pref = getPreferredSize();
        return new Dimension(Integer.MAX_VALUE, pref.height);
    }

    private static class SmoothProgressBar extends JComponent {
        private int percent = 0;

        void setPercent(int percent) {
            this.percent = Math.max(0, Math.min(100, percent));
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            g2.setColor(UiTheme.elevatedBg());
            g2.fillRoundRect(0, 0, w, h, h, h);

            int fillW = (int) Math.round((w * percent) / 100.0);
            if (fillW > 0) {
                g2.setColor(percent >= 100 ? UiTheme.online() : UiTheme.accent());
                g2.fillRoundRect(0, 0, Math.max(h, fillW), h, h, h);
            }
            g2.dispose();
        }
    }
}
