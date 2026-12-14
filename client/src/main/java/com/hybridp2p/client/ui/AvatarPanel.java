package com.hybridp2p.client.ui;

import com.hybridp2p.common.ui.UiTheme;

import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

/**
 * Circular avatar component painting an initial letter over a flat color
 * and an optional online status dot with a clean ring border.
 */
public class AvatarPanel extends JComponent {

    private String letter = "?";
    private Color circleColor = new Color(37, 99, 235);
    private boolean showOnlineDot = false;
    private boolean online = false;
    private Color customRingColor = null;

    public AvatarPanel(int size) {
        Dimension dim = new Dimension(size, size);
        setPreferredSize(dim);
        setMinimumSize(dim);
        setMaximumSize(dim);
        setOpaque(false);
    }

    public void setRingColor(Color ringColor) {
        this.customRingColor = ringColor;
        repaint();
    }

    public void configure(String displayName, String hexColor) {
        configure(displayName, hexColor, false, false);
    }

    public void configure(String displayName, String hexColor, boolean showOnlineDot, boolean online) {
        if (displayName != null && !displayName.isBlank()) {
            String trimmed = displayName.trim();
            this.letter = trimmed.substring(0, 1).toUpperCase();
        } else {
            this.letter = "?";
        }
        this.circleColor = parseColor(hexColor);
        this.showOnlineDot = showOnlineDot;
        this.online = online;
        repaint();
    }

    private Color parseColor(String hex) {
        if (hex != null && !hex.isBlank()) {
            try {
                return Color.decode(hex.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return new Color(37, 99, 235);
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        int size = Math.min(getWidth(), getHeight());
        g2.setColor(circleColor);
        g2.fillOval(0, 0, size - 1, size - 1);

        g2.setColor(Color.WHITE);
        g2.setFont(new Font("Segoe UI", Font.BOLD, Math.max(12, (int) (size * 0.42))));
        FontMetrics fm = g2.getFontMetrics();
        int textX = (size - fm.stringWidth(letter)) / 2;
        int textY = (size - fm.getHeight()) / 2 + fm.getAscent();
        g2.drawString(letter, textX, textY);

        if (showOnlineDot) {
            int dotSize = Math.max(8, size / 4);
            int dotX = size - dotSize - 1;
            int dotY = size - dotSize - 1;
            Color ring = customRingColor != null ? customRingColor : UiTheme.cardBg();
            g2.setColor(ring);
            g2.fillOval(dotX - 2, dotY - 2, dotSize + 4, dotSize + 4);
            g2.setColor(online ? UiTheme.online() : UiTheme.textSecondary());
            g2.fillOval(dotX, dotY, dotSize, dotSize);
        }
        g2.dispose();
    }
}
