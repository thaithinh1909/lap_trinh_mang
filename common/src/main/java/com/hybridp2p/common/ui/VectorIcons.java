package com.hybridp2p.common.ui;

import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.GeneralPath;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.util.function.Supplier;

/**
 * Pure Graphics2D crisp vector icons rendered with anti-aliasing and stroke control,
 * requiring zero external PNG/SVG asset files.
 */
public final class VectorIcons {

    public enum Type {
        CHAT,
        GROUP,
        RADAR,
        FILE,
        PHONE,
        HANGUP,
        MIC,
        MIC_OFF,
        SEND,
        EMOJI,
        BENCHMARK,
        SUN,
        MOON,
        INFO,
        SETTINGS,
        SHIELD_CHECK,
        KICK,
        SEARCH,
        PLUS,
        LOGOUT,
        REFRESH,
        USERS,
        SIGNAL,
        FOLDER,
        PAUSE,
        PLAY,
        CHECK_DOUBLE,
        IMAGE,
        BLOCK,
        UNBLOCK,
        HISTORY,
        REPLY,
        COPY,
        TRASH,
        VIDEO,
        CAMERA_OFF,
        SCREEN_SHARE,
        DOOR_IN,
        GLOBE,
        MEGAPHONE,
        DOT_ONLINE,
        DOT_OFFLINE
    }

    private VectorIcons() {
    }

    public static Icon get(Type type, int size, Color color) {
        return new VectorIcon(type, size, () -> color);
    }

    public static Icon getThemed(Type type, int size, Supplier<Color> colorSupplier) {
        return new VectorIcon(type, size, colorSupplier);
    }

    private static class VectorIcon implements Icon {
        private final Type type;
        private final int size;
        private final Supplier<Color> colorSupplier;

        VectorIcon(Type type, int size, Supplier<Color> colorSupplier) {
            this.type = type;
            this.size = size;
            this.colorSupplier = colorSupplier;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g2.translate(x, y);

            float scale = size / 24.0f;
            g2.scale(scale, scale);

            Color color = colorSupplier.get();
            if (color == null) {
                color = c != null ? c.getForeground() : Color.DARK_GRAY;
            }
            g2.setColor(color);
            g2.setStroke(new BasicStroke(1.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

            drawType(g2, type);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }
    }

    private static void drawType(Graphics2D g2, Type type) {
        switch (type) {
            case CHAT -> {
                GeneralPath p = new GeneralPath();
                p.moveTo(4, 6);
                p.curveTo(4, 4.5, 5, 3.5, 6.5, 3.5);
                p.lineTo(17.5, 3.5);
                p.curveTo(19, 3.5, 20, 4.5, 20, 6);
                p.lineTo(20, 14.5);
                p.curveTo(20, 16, 19, 17, 17.5, 17);
                p.lineTo(9.5, 17);
                p.lineTo(5, 20.5);
                p.lineTo(5.5, 17);
                p.curveTo(4.5, 16.5, 4, 15.5, 4, 14.5);
                p.closePath();
                g2.draw(p);
                g2.draw(new Line2D.Double(8, 8.5, 16, 8.5));
                g2.draw(new Line2D.Double(8, 12, 13.5, 12));
            }
            case GROUP, USERS -> {
                g2.draw(new Ellipse2D.Double(6, 5, 5.5, 5.5));
                g2.draw(new Arc2D.Double(2.5, 13, 12.5, 10, 15, 150, Arc2D.OPEN));
                g2.draw(new Arc2D.Double(13, 5.5, 4.5, 4.5, -60, 180, Arc2D.OPEN));
                g2.draw(new Arc2D.Double(14, 13.5, 7.5, 8, 0, 95, Arc2D.OPEN));
            }
            case RADAR -> {
                g2.draw(new Ellipse2D.Double(3, 3, 18, 18));
                g2.draw(new Ellipse2D.Double(7.2, 7.2, 9.6, 9.6));
                g2.fill(new Ellipse2D.Double(10.8, 10.8, 2.4, 2.4));
                g2.draw(new Line2D.Double(12, 12, 18.2, 5.8));
            }
            case FILE -> {
                GeneralPath p = new GeneralPath();
                p.moveTo(19.5, 11.2);
                p.lineTo(11.3, 19.4);
                p.curveTo(9.2, 21.5, 5.8, 21.5, 3.7, 19.4);
                p.curveTo(1.6, 17.3, 1.6, 13.9, 3.7, 11.8);
                p.lineTo(12.6, 2.9);
                p.curveTo(14.0, 1.5, 16.3, 1.5, 17.7, 2.9);
                p.curveTo(19.1, 4.3, 19.1, 6.6, 17.7, 8.0);
                p.lineTo(9.2, 16.5);
                p.curveTo(8.5, 17.2, 7.3, 17.2, 6.6, 16.5);
                p.curveTo(5.9, 15.8, 5.9, 14.6, 6.6, 13.9);
                p.lineTo(14.2, 6.3);
                g2.draw(p);
            }
            case PHONE -> {
                GeneralPath p = new GeneralPath();
                p.moveTo(5.5, 4);
                p.lineTo(8.8, 4);
                p.lineTo(10.2, 8.2);
                p.lineTo(8.2, 9.9);
                p.curveTo(9.4, 12.5, 11.5, 14.6, 14.1, 15.8);
                p.lineTo(15.8, 13.8);
                p.lineTo(20, 15.2);
                p.lineTo(20, 18.5);
                p.curveTo(20, 19.8, 18.8, 20.6, 17.5, 20.4);
                p.curveTo(10.2, 19.5, 4.5, 13.8, 3.6, 6.5);
                p.curveTo(3.4, 5.2, 4.2, 4, 5.5, 4);
                p.closePath();
                g2.draw(p);
            }
            case HANGUP -> {
                GeneralPath p = new GeneralPath();
                p.moveTo(3, 14.5);
                p.curveTo(7.5, 9.8, 16.5, 9.8, 21, 14.5);
                p.lineTo(19, 17.5);
                p.lineTo(15.2, 16.5);
                p.lineTo(15, 14);
                p.curveTo(13, 13.3, 11, 13.3, 9, 14);
                p.lineTo(8.8, 16.5);
                p.lineTo(5, 17.5);
                p.closePath();
                g2.draw(p);
            }
            case MIC -> {
                g2.draw(new RoundRectangle2D.Double(9, 3, 6, 11, 6, 6));
                g2.draw(new Arc2D.Double(6, 7.5, 12, 10, 180, 180, Arc2D.OPEN));
                g2.draw(new Line2D.Double(12, 17.5, 12, 21));
                g2.draw(new Line2D.Double(8.5, 21, 15.5, 21));
            }
            case MIC_OFF -> {
                g2.draw(new RoundRectangle2D.Double(9, 3, 6, 11, 6, 6));
                g2.draw(new Arc2D.Double(6, 7.5, 12, 10, 180, 180, Arc2D.OPEN));
                g2.draw(new Line2D.Double(12, 17.5, 12, 21));
                g2.draw(new Line2D.Double(8.5, 21, 15.5, 21));
                g2.draw(new Line2D.Double(4, 4, 20, 20));
            }
            case SEND -> {
                GeneralPath p = new GeneralPath();
                p.moveTo(21, 3.5);
                p.lineTo(14.5, 20.5);
                p.lineTo(10.8, 13.2);
                p.lineTo(3.5, 9.5);
                p.closePath();
                g2.draw(p);
                g2.draw(new Line2D.Double(21, 3.5, 10.8, 13.2));
            }
            case EMOJI -> {
                g2.draw(new Ellipse2D.Double(3, 3, 18, 18));
                g2.fill(new Ellipse2D.Double(8.1, 8.8, 2.0, 2.0));
                g2.fill(new Ellipse2D.Double(13.9, 8.8, 2.0, 2.0));
                g2.draw(new Arc2D.Double(7.5, 9.5, 9, 7, 200, 140, Arc2D.OPEN));
            }
            case BENCHMARK -> {
                g2.draw(new RoundRectangle2D.Double(4, 13, 3.6, 7, 1.5, 1.5));
                g2.draw(new RoundRectangle2D.Double(10.2, 8, 3.6, 12, 1.5, 1.5));
                g2.draw(new RoundRectangle2D.Double(16.4, 4, 3.6, 16, 1.5, 1.5));
            }
            case SUN -> {
                g2.draw(new Ellipse2D.Double(7.5, 7.5, 9, 9));
                g2.draw(new Line2D.Double(12, 2.5, 12, 4.8));
                g2.draw(new Line2D.Double(12, 19.2, 12, 21.5));
                g2.draw(new Line2D.Double(2.5, 12, 4.8, 12));
                g2.draw(new Line2D.Double(19.2, 12, 21.5, 12));
                g2.draw(new Line2D.Double(5.3, 5.3, 7, 7));
                g2.draw(new Line2D.Double(17, 17, 18.7, 18.7));
                g2.draw(new Line2D.Double(18.7, 5.3, 17, 7));
                g2.draw(new Line2D.Double(7, 17, 5.3, 18.7));
            }
            case MOON -> {
                GeneralPath p = new GeneralPath();
                p.moveTo(19.8, 14.2);
                p.curveTo(18.4, 14.8, 16.9, 15.0, 15.3, 14.7);
                p.curveTo(11.3, 14.0, 8.7, 10.2, 9.5, 6.2);
                p.curveTo(9.8, 4.9, 10.3, 3.8, 11.1, 2.9);
                p.curveTo(6.5, 3.4, 3.0, 7.3, 3.0, 12.0);
                p.curveTo(3.0, 17.0, 7.0, 21.0, 12.0, 21.0);
                p.curveTo(15.7, 21.0, 18.8, 18.7, 20.1, 15.4);
                p.closePath();
                g2.draw(p);
            }
            case INFO -> {
                g2.draw(new Ellipse2D.Double(3, 3, 18, 18));
                g2.fill(new Ellipse2D.Double(11, 7.2, 2.1, 2.1));
                g2.draw(new Line2D.Double(12, 11.2, 12, 16.5));
            }
            case SETTINGS -> {
                g2.draw(new Ellipse2D.Double(9, 9, 6, 6));
                for (int i = 0; i < 8; i++) {
                    double angle = i * Math.PI / 4.0;
                    double x1 = 12 + Math.cos(angle) * 6.8;
                    double y1 = 12 + Math.sin(angle) * 6.8;
                    double x2 = 12 + Math.cos(angle) * 9.5;
                    double y2 = 12 + Math.sin(angle) * 9.5;
                    g2.draw(new Line2D.Double(x1, y1, x2, y2));
                }
            }
            case SHIELD_CHECK -> {
                GeneralPath p = new GeneralPath();
                p.moveTo(12, 3);
                p.lineTo(19.5, 6);
                p.lineTo(19.5, 11.8);
                p.curveTo(19.5, 16.5, 16.2, 19.6, 12, 21.2);
                p.curveTo(7.8, 19.6, 4.5, 16.5, 4.5, 11.8);
                p.lineTo(4.5, 6);
                p.closePath();
                g2.draw(p);
                GeneralPath tick = new GeneralPath();
                tick.moveTo(8.5, 12.2);
                tick.lineTo(11, 14.7);
                tick.lineTo(15.8, 9.6);
                g2.draw(tick);
            }
            case KICK -> {
                g2.draw(new Ellipse2D.Double(6, 5, 5.5, 5.5));
                g2.draw(new Arc2D.Double(2.5, 13, 12.5, 10, 15, 150, Arc2D.OPEN));
                g2.draw(new Line2D.Double(16, 9, 21, 14));
                g2.draw(new Line2D.Double(21, 9, 16, 14));
            }
            case SEARCH -> {
                g2.draw(new Ellipse2D.Double(4, 4, 12, 12));
                g2.draw(new Line2D.Double(14.6, 14.6, 20, 20));
            }
            case PLUS -> {
                g2.draw(new Line2D.Double(12, 5, 12, 19));
                g2.draw(new Line2D.Double(5, 12, 19, 12));
            }
            case LOGOUT -> {
                GeneralPath door = new GeneralPath();
                door.moveTo(13.5, 4);
                door.lineTo(6.5, 4);
                door.curveTo(5.2, 4, 4.5, 4.8, 4.5, 6);
                door.lineTo(4.5, 18);
                door.curveTo(4.5, 19.2, 5.2, 20, 6.5, 20);
                door.lineTo(13.5, 20);
                g2.draw(door);
                g2.draw(new Line2D.Double(10, 12, 20, 12));
                g2.draw(new Line2D.Double(16.5, 8.5, 20, 12));
                g2.draw(new Line2D.Double(16.5, 15.5, 20, 12));
            }
            case REFRESH -> {
                g2.draw(new Arc2D.Double(4, 4, 16, 16, 35, 285, Arc2D.OPEN));
                GeneralPath arrow = new GeneralPath();
                arrow.moveTo(16.5, 4.5);
                arrow.lineTo(19.8, 8.2);
                arrow.lineTo(15.2, 9.0);
                g2.draw(arrow);
            }
            case SIGNAL -> {
                g2.draw(new Arc2D.Double(4, 4, 16, 16, 35, 110, Arc2D.OPEN));
                g2.draw(new Arc2D.Double(7.5, 7.5, 9, 9, 35, 110, Arc2D.OPEN));
                g2.fill(new Ellipse2D.Double(10.5, 13.5, 3, 3));
                g2.draw(new Line2D.Double(12, 16.5, 12, 20));
            }
            case FOLDER -> {
                GeneralPath f = new GeneralPath();
                f.moveTo(3, 6.5);
                f.curveTo(3, 5.3, 3.8, 4.5, 5, 4.5);
                f.lineTo(9.5, 4.5);
                f.lineTo(11.5, 7);
                f.lineTo(19, 7);
                f.curveTo(20.2, 7, 21, 7.8, 21, 9);
                f.lineTo(21, 17.5);
                f.curveTo(21, 18.7, 20.2, 19.5, 19, 19.5);
                f.lineTo(5, 19.5);
                f.curveTo(3.8, 19.5, 3, 18.7, 3, 17.5);
                f.closePath();
                g2.draw(f);
            }
            case PAUSE -> {
                g2.fill(new RoundRectangle2D.Double(7, 5, 3.5, 14, 1.5, 1.5));
                g2.fill(new RoundRectangle2D.Double(13.5, 5, 3.5, 14, 1.5, 1.5));
            }
            case PLAY -> {
                GeneralPath tri = new GeneralPath();
                tri.moveTo(7, 5);
                tri.lineTo(19, 12);
                tri.lineTo(7, 19);
                tri.closePath();
                g2.fill(tri);
            }
            case CHECK_DOUBLE -> {
                GeneralPath p1 = new GeneralPath();
                p1.moveTo(2.5, 12.5);
                p1.lineTo(6.5, 16.5);
                p1.lineTo(14.5, 7.5);
                g2.draw(p1);
                GeneralPath p2 = new GeneralPath();
                p2.moveTo(9.5, 13.5);
                p2.lineTo(12.2, 16.5);
                p2.lineTo(20.5, 7.5);
                g2.draw(p2);
            }
            case IMAGE -> {
                g2.draw(new RoundRectangle2D.Double(3, 4.5, 18, 15, 3, 3));
                g2.fill(new Ellipse2D.Double(7, 8, 2.5, 2.5));
                GeneralPath mountain = new GeneralPath();
                mountain.moveTo(4.5, 17.5);
                mountain.lineTo(9.5, 12.5);
                mountain.lineTo(13, 15.8);
                mountain.lineTo(16.2, 11.8);
                mountain.lineTo(19.5, 17.5);
                g2.draw(mountain);
            }
            case BLOCK -> {
                g2.draw(new Ellipse2D.Double(3.5, 3.5, 17, 17));
                g2.draw(new Line2D.Double(6.2, 6.2, 17.8, 17.8));
            }
            case UNBLOCK -> {
                g2.draw(new Ellipse2D.Double(3.5, 3.5, 17, 17));
                GeneralPath ok = new GeneralPath();
                ok.moveTo(7.5, 12.5);
                ok.lineTo(10.8, 15.8);
                ok.lineTo(16.8, 9.2);
                g2.draw(ok);
            }
            case HISTORY -> {
                g2.draw(new Arc2D.Double(4, 4, 16, 16, 40, 295, Arc2D.OPEN));
                GeneralPath arrow = new GeneralPath();
                arrow.moveTo(4, 4.5);
                arrow.lineTo(4, 9.5);
                arrow.lineTo(9, 9.5);
                g2.draw(arrow);
                g2.draw(new Line2D.Double(12, 8, 12, 12.5));
                g2.draw(new Line2D.Double(12, 12.5, 15.5, 14.5));
            }
            case REPLY -> {
                GeneralPath arr = new GeneralPath();
                arr.moveTo(9, 6);
                arr.lineTo(4, 11);
                arr.lineTo(9, 16);
                g2.draw(arr);
                GeneralPath curve = new GeneralPath();
                curve.moveTo(4.5, 11);
                curve.lineTo(14.5, 11);
                curve.curveTo(18.5, 11, 20, 13.5, 20, 18);
                g2.draw(curve);
            }
            case COPY -> {
                g2.draw(new RoundRectangle2D.Double(8, 8, 12, 12, 2.5, 2.5));
                GeneralPath back = new GeneralPath();
                back.moveTo(15.5, 7.5);
                back.lineTo(15.5, 5.5);
                back.curveTo(15.5, 4.5, 14.7, 4, 13.5, 4);
                back.lineTo(6, 4);
                back.curveTo(4.8, 4, 4, 4.8, 4, 6);
                back.lineTo(4, 13.5);
                back.curveTo(4, 14.7, 4.8, 15.5, 6, 15.5);
                back.lineTo(7.5, 15.5);
                g2.draw(back);
            }
            case TRASH -> {
                g2.draw(new Line2D.Double(4.5, 6.5, 19.5, 6.5));
                g2.draw(new Line2D.Double(9.5, 4, 14.5, 4));
                g2.draw(new RoundRectangle2D.Double(6.5, 6.5, 11, 13.5, 2, 2));
                g2.draw(new Line2D.Double(10, 10, 10, 17));
                g2.draw(new Line2D.Double(14, 10, 14, 17));
            }
            case VIDEO -> {
                g2.draw(new RoundRectangle2D.Double(3, 6.5, 13, 11, 2.5, 2.5));
                GeneralPath lens = new GeneralPath();
                lens.moveTo(16, 10);
                lens.lineTo(21, 7.2);
                lens.lineTo(21, 16.8);
                lens.lineTo(16, 14);
                lens.closePath();
                g2.draw(lens);
            }
            case CAMERA_OFF -> {
                g2.draw(new RoundRectangle2D.Double(3, 6.5, 13, 11, 2.5, 2.5));
                g2.draw(new Line2D.Double(16, 10, 21, 7.2));
                g2.draw(new Line2D.Double(21, 7.2, 21, 16.8));
                g2.draw(new Line2D.Double(21, 16.8, 16, 14));
                g2.draw(new Line2D.Double(3, 4, 20.5, 20));
            }
            case SCREEN_SHARE -> {
                g2.draw(new RoundRectangle2D.Double(3, 4.5, 18, 12.5, 2.5, 2.5));
                g2.draw(new Line2D.Double(8, 20, 16, 20));
                g2.draw(new Line2D.Double(12, 17, 12, 20));
                GeneralPath up = new GeneralPath();
                up.moveTo(12, 13.5);
                up.lineTo(12, 8);
                up.moveTo(9, 10.5);
                up.lineTo(12, 7.5);
                up.lineTo(15, 10.5);
                g2.draw(up);
            }
            case DOOR_IN -> {
                GeneralPath box = new GeneralPath();
                box.moveTo(11, 4);
                box.lineTo(18, 4);
                box.curveTo(19, 4, 19.5, 4.7, 19.5, 5.8);
                box.lineTo(19.5, 18.2);
                box.curveTo(19.5, 19.3, 19, 20, 18, 20);
                box.lineTo(11, 20);
                g2.draw(box);
                g2.draw(new Line2D.Double(3.5, 12, 14, 12));
                g2.draw(new Line2D.Double(10.5, 8.5, 14, 12));
                g2.draw(new Line2D.Double(10.5, 15.5, 14, 12));
            }
            case GLOBE -> {
                g2.draw(new Ellipse2D.Double(3.5, 3.5, 17, 17));
                g2.draw(new Ellipse2D.Double(8.2, 3.5, 7.6, 17));
                g2.draw(new Line2D.Double(4, 12, 20, 12));
            }
            case MEGAPHONE -> {
                GeneralPath horn = new GeneralPath();
                horn.moveTo(4, 10);
                horn.lineTo(10, 10);
                horn.lineTo(18.5, 5.5);
                horn.lineTo(18.5, 18.5);
                horn.lineTo(10, 14);
                horn.lineTo(4, 14);
                horn.closePath();
                g2.draw(horn);
                g2.draw(new Line2D.Double(7, 14, 8.5, 19.5));
            }
            case DOT_ONLINE, DOT_OFFLINE -> {
                g2.fill(new Ellipse2D.Double(6, 6, 12, 12));
            }
        }
    }
}
