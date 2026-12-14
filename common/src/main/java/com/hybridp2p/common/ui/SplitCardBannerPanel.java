package com.hybridp2p.common.ui;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;

/**
 * Left hero gradient panel with P2P mesh graphics and technology badges shared by Client and Admin login frames.
 */
public class SplitCardBannerPanel extends JPanel {

    private static final int[][] MESH_NODES = {
            {45, 58}, {148, 36}, {255, 82}, {95, 165},
            {210, 178}, {310, 145}, {58, 305}, {175, 345},
            {285, 295}, {125, 425}, {255, 415}
    };

    private static final int[][] MESH_EDGES = {
            {0, 1}, {1, 2}, {0, 3}, {1, 3}, {1, 4}, {2, 4}, {2, 5},
            {3, 4}, {4, 5}, {3, 6}, {3, 7}, {4, 7}, {4, 8}, {5, 8},
            {6, 7}, {7, 8}, {6, 9}, {7, 9}, {7, 10}, {8, 10}, {9, 10}
    };

    public SplitCardBannerPanel(String appTitle, String subtitle, String roleTag, String[] badges) {
        setOpaque(false);
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBorder(BorderFactory.createEmptyBorder(34, 28, 30, 28));

        JLabel rolePill = new JLabel("  " + roleTag + "  ") {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(new Color(255, 255, 255, 36));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 999, 999);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        rolePill.setFont(new Font("Segoe UI", Font.BOLD, 11));
        rolePill.setForeground(new Color(224, 242, 254));
        rolePill.setAlignmentX(Component.LEFT_ALIGNMENT);
        rolePill.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));

        JLabel logoIcon = new JLabel(VectorIcons.get(VectorIcons.Type.SHIELD_CHECK, 42, Color.WHITE));
        logoIcon.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel titleLbl = new JLabel("<html><div style='width:220px'>" + appTitle + "</div></html>");
        titleLbl.setFont(new Font("Segoe UI", Font.BOLD, 24));
        titleLbl.setForeground(Color.WHITE);
        titleLbl.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel subLbl = new JLabel("<html><div style='width:235px'>" + subtitle + "</div></html>");
        subLbl.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        subLbl.setForeground(new Color(219, 234, 254));
        subLbl.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel badgeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 6));
        badgeRow.setOpaque(false);
        badgeRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        badgeRow.setMaximumSize(new Dimension(280, 72));
        for (String b : badges) {
            JLabel pill = new JLabel(b) {
                @Override
                protected void paintComponent(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(new Color(255, 255, 255, 32));
                    g2.fillRoundRect(0, 0, getWidth(), getHeight(), 999, 999);
                    g2.setColor(new Color(255, 255, 255, 75));
                    g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 999, 999);
                    g2.dispose();
                    super.paintComponent(g);
                }
            };
            pill.setFont(new Font("Segoe UI", Font.BOLD, 11));
            pill.setForeground(Color.WHITE);
            pill.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
            badgeRow.add(pill);
        }

        add(rolePill);
        add(Box.createVerticalGlue());
        add(logoIcon);
        add(Box.createVerticalStrut(14));
        add(titleLbl);
        add(Box.createVerticalStrut(10));
        add(subLbl);
        add(Box.createVerticalStrut(22));
        add(badgeRow);
        add(Box.createVerticalGlue());
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        int w = getWidth();
        int h = getHeight();
        GradientPaint gp = new GradientPaint(
                0, 0, new Color(0x1E3A8A),
                w, h, new Color(0x312E81)
        );
        g2.setPaint(gp);
        g2.fillRect(0, 0, w, h);

        // Soft glowing radial highlights
        g2.setColor(new Color(59, 130, 246, 55));
        g2.fillOval(-50, -30, 220, 220);
        g2.setColor(new Color(99, 102, 241, 45));
        g2.fillOval(w - 150, h - 180, 220, 220);

        // Draw subtle P2P mesh lines & nodes scaled to panel dimensions
        double sx = w / 350.0;
        double sy = h / 470.0;

        g2.setStroke(new BasicStroke(1.2f));
        g2.setColor(new Color(255, 255, 255, 36));
        for (int[] edge : MESH_EDGES) {
            double x1 = MESH_NODES[edge[0]][0] * sx;
            double y1 = MESH_NODES[edge[0]][1] * sy;
            double x2 = MESH_NODES[edge[1]][0] * sx;
            double y2 = MESH_NODES[edge[1]][1] * sy;
            g2.draw(new Line2D.Double(x1, y1, x2, y2));
        }

        for (int[] node : MESH_NODES) {
            double nx = node[0] * sx;
            double ny = node[1] * sy;
            g2.setColor(new Color(255, 255, 255, 28));
            g2.fill(new Ellipse2D.Double(nx - 7, ny - 7, 14, 14));
            g2.setColor(new Color(147, 197, 253, 140));
            g2.fill(new Ellipse2D.Double(nx - 3, ny - 3, 6, 6));
        }

        g2.dispose();
        super.paintComponent(g);
    }
}
