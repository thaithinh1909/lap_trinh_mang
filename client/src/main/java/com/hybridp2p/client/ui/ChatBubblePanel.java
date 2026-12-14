package com.hybridp2p.client.ui;

import com.hybridp2p.common.model.ChatMessage;
import com.hybridp2p.common.ui.UiTheme;
import com.hybridp2p.common.ui.VectorIcons;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Area;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Modern asymmetric chat bubble supporting:
 * - Reply quote block inside the bubble
 * - Rounded direct P2P image thumbnails with click-to-open Lightbox & SHA-256 badge
 * - Right-click context menu (Copy text / Reply)
 * - Auto-sizing snugly up to ~62% of the chat pane width
 */
public class ChatBubblePanel extends JPanel {

    private static final SimpleDateFormat TIME_FMT = new SimpleDateFormat("HH:mm");
    private static final int MAX_IMAGE_WIDTH = 240;
    private static final int MAX_IMAGE_HEIGHT = 240;
    private static final Map<String, BufferedImage> THUMB_CACHE = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> eldest) {
                    return size() > 64;
                }
            });

    private final ChatMessage message;
    private final boolean outgoing;
    private final boolean isGroup;
    private final Consumer<ChatMessage> onReplyAction;
    private final JTextArea textArea;
    private final JLabel senderLabel;
    private final JLabel replyLabel;
    private final JPanel replyBox;
    private final JLabel imageThumbLabel;
    private final JLabel imageShaLabel;
    private final JLabel timeLabel;
    private final JLabel tickLabel;
    private int lastViewportWidth = -1;
    private int imageDisplayWidth = 0;

    public ChatBubblePanel(ChatMessage msg, boolean isGroup) {
        this(msg, isGroup, 0, null);
    }

    public ChatBubblePanel(ChatMessage msg, boolean isGroup, int viewportWidth) {
        this(msg, isGroup, viewportWidth, null);
    }

    public ChatBubblePanel(ChatMessage msg, boolean isGroup, int viewportWidth, Consumer<ChatMessage> onReplyAction) {
        this.message = msg;
        this.outgoing = msg.isOutgoing();
        this.isGroup = isGroup;
        this.onReplyAction = onReplyAction;

        setLayout(new BorderLayout());
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(3, 14, 3, 14));

        JPanel alignWrapper = new JPanel(new FlowLayout(outgoing ? FlowLayout.RIGHT : FlowLayout.LEFT, 8, 0));
        alignWrapper.setOpaque(false);

        if (!outgoing) {
            AvatarPanel avatar = new AvatarPanel(32);
            avatar.configure(msg.getSenderDisplayName() != null ? msg.getSenderDisplayName() : msg.getSender(),
                    msg.getSenderAvatarColor());
            JPanel avatarHolder = new JPanel(new BorderLayout());
            avatarHolder.setOpaque(false);
            avatarHolder.add(avatar, BorderLayout.SOUTH);
            alignWrapper.add(avatarHolder);
        }

        JPanel bubble = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int w = getWidth();
                int h = getHeight();
                Area shape = buildAsymmetricBubbleShape(w, h, 16, 4, outgoing);
                if (outgoing) {
                    GradientPaint gp = new GradientPaint(
                            0, 0, UiTheme.accent(),
                            w, h, UiTheme.accentDark()
                    );
                    g2.setPaint(gp);
                    g2.fill(shape);
                } else {
                    g2.setColor(UiTheme.cardBg());
                    g2.fill(shape);
                    g2.setColor(UiTheme.borderHairline());
                    g2.draw(shape);
                }
                g2.dispose();
            }
        };
        bubble.setOpaque(false);
        bubble.setLayout(new BoxLayout(bubble, BoxLayout.Y_AXIS));
        bubble.setBorder(BorderFactory.createEmptyBorder(9, 13, 7, 13));

        if (!outgoing && isGroup) {
            String senderName = msg.getSenderDisplayName() != null ? msg.getSenderDisplayName() : msg.getSender();
            senderLabel = new JLabel(senderName);
            senderLabel.setFont(new Font("Segoe UI", Font.BOLD, 11));
            senderLabel.setAlignmentX(LEFT_ALIGNMENT);
            bubble.add(senderLabel);
            bubble.add(Box.createVerticalStrut(3));
        } else {
            senderLabel = null;
        }

        if (msg.getReplyPreview() != null && !msg.getReplyPreview().isBlank()) {
            String replyWho = (msg.getReplySender() != null && !msg.getReplySender().isBlank())
                    ? msg.getReplySender()
                    : "Tin nhắn";
            replyBox = new JPanel(new BorderLayout()) {
                @Override
                protected void paintComponent(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(outgoing ? new Color(255, 255, 255, 36) : UiTheme.hoverRowBg());
                    g2.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
                    g2.setColor(outgoing ? Color.WHITE : UiTheme.accent());
                    g2.fillRoundRect(0, 2, 3, Math.max(4, getHeight() - 4), 3, 3);
                    g2.dispose();
                }
            };
            replyBox.setOpaque(false);
            replyBox.setBorder(BorderFactory.createEmptyBorder(4, 9, 4, 8));
            replyBox.setAlignmentX(LEFT_ALIGNMENT);
            String shortPrev = msg.getReplyPreview().length() > 70
                    ? msg.getReplyPreview().substring(0, 67) + "..."
                    : msg.getReplyPreview();
            replyLabel = new JLabel("<html><b>" + escapeHtml(replyWho) + "</b><br>" + escapeHtml(shortPrev) + "</html>");
            replyLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
            replyBox.add(replyLabel, BorderLayout.CENTER);
            bubble.add(replyBox);
            bubble.add(Box.createVerticalStrut(5));
        } else {
            replyBox = null;
            replyLabel = null;
        }

        String imgPath = msg.getImageLocalPath();
        if (imgPath != null && !imgPath.isBlank()) {
            imageThumbLabel = new JLabel("Đang nạp ảnh...");
            imageThumbLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
            imageThumbLabel.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            imageThumbLabel.setAlignmentX(LEFT_ALIGNMENT);
            imageDisplayWidth = 180;
            bubble.add(imageThumbLabel);

            if (msg.getImageSha256() != null && !msg.getImageSha256().isBlank()) {
                String shortName = msg.getImageName() != null ? msg.getImageName() : "image";
                imageShaLabel = new JLabel(shortName + " • SHA-256");
                imageShaLabel.setIcon(VectorIcons.get(VectorIcons.Type.SHIELD_CHECK, 12,
                        outgoing ? new Color(219, 234, 254) : UiTheme.online()));
                imageShaLabel.setFont(new Font("Segoe UI", Font.PLAIN, 10));
                imageShaLabel.setAlignmentX(LEFT_ALIGNMENT);
                bubble.add(Box.createVerticalStrut(3));
                bubble.add(imageShaLabel);
            } else {
                imageShaLabel = null;
            }
            bubble.add(Box.createVerticalStrut(4));
            loadImageThumbnailAsync(new File(imgPath), msg);
        } else {
            imageThumbLabel = null;
            imageShaLabel = null;
        }

        String text = msg.getContent() != null ? msg.getContent().trim() : "";
        boolean hasText = !text.isEmpty();
        textArea = new JTextArea(msg.getContent() != null ? msg.getContent() : "");
        textArea.setEditable(false);
        textArea.setOpaque(false);
        textArea.setLineWrap(true);
        textArea.setWrapStyleWord(true);
        textArea.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        textArea.setBorder(null);
        textArea.setAlignmentX(LEFT_ALIGNMENT);
        if (hasText || imageThumbLabel == null) {
            bubble.add(textArea);
            bubble.add(Box.createVerticalStrut(4));
        } else {
            textArea.setVisible(false);
        }

        JPanel metaRow = new JPanel(new FlowLayout(outgoing ? FlowLayout.RIGHT : FlowLayout.LEFT, 4, 0));
        metaRow.setOpaque(false);
        metaRow.setAlignmentX(LEFT_ALIGNMENT);

        timeLabel = new JLabel(TIME_FMT.format(new Date(msg.getTimestamp())));
        timeLabel.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        metaRow.add(timeLabel);

        if (outgoing) {
            Icon tickIcon = VectorIcons.get(VectorIcons.Type.CHECK_DOUBLE, 13, new Color(219, 234, 254));
            tickLabel = new JLabel(tickIcon);
            metaRow.add(tickLabel);
        } else {
            tickLabel = null;
        }

        bubble.add(metaRow);
        alignWrapper.add(bubble);
        add(alignWrapper, BorderLayout.CENTER);

        installContextMenu(bubble, textArea, imageThumbLabel, replyBox);
        applyThemeColors();
        updateLayoutForViewportWidth(viewportWidth > 0 ? viewportWidth : 740);
    }

    private void loadImageThumbnailAsync(File imgFile, ChatMessage msg) {
        if (!imgFile.exists()) {
            imageThumbLabel.setText("[Ảnh không tìm thấy: " + (msg.getImageName() != null ? msg.getImageName() : imgFile.getName()) + "]");
            return;
        }
        String cacheKey = imgFile.getAbsolutePath();
        BufferedImage cached = THUMB_CACHE.get(cacheKey);
        if (cached != null) {
            applyRoundedThumbnail(cached, imgFile, msg);
            return;
        }
        Thread loader = new Thread(() -> {
            try {
                BufferedImage orig = ImageIO.read(imgFile);
                if (orig == null) {
                    SwingUtilities.invokeLater(() -> imageThumbLabel.setText("[Không đọc được ảnh]"));
                    return;
                }
                double scale = Math.min((double) MAX_IMAGE_WIDTH / orig.getWidth(), (double) MAX_IMAGE_HEIGHT / orig.getHeight());
                int tw = scale < 1.0 ? Math.max(40, (int) (orig.getWidth() * scale)) : orig.getWidth();
                int th = scale < 1.0 ? Math.max(40, (int) (orig.getHeight() * scale)) : orig.getHeight();
                BufferedImage rounded = createRoundedThumbnail(orig, tw, th, 12);
                THUMB_CACHE.put(cacheKey, rounded);
                SwingUtilities.invokeLater(() -> applyRoundedThumbnail(rounded, imgFile, msg));
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> imageThumbLabel.setText("[Lỗi ảnh]"));
            }
        }, "bubble-thumb-loader");
        loader.setDaemon(true);
        loader.start();
    }

    private void applyRoundedThumbnail(BufferedImage rounded, File imgFile, ChatMessage msg) {
        imageDisplayWidth = rounded.getWidth();
        imageThumbLabel.setText(null);
        imageThumbLabel.setIcon(new ImageIcon(rounded));
        imageThumbLabel.setToolTipText("Nhấn để phóng to ảnh • " + imgFile.getName());
        imageThumbLabel.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) {
                    new ImageLightboxDialog(
                            SwingUtilities.getWindowAncestor(ChatBubblePanel.this),
                            imgFile,
                            msg.getImageName(),
                            msg.getImageSha256()
                    ).setVisible(true);
                }
            }
        });
        int prev = lastViewportWidth;
        lastViewportWidth = -1;
        updateLayoutForViewportWidth(prev > 0 ? prev : 740);
        revalidate();
        repaint();
    }

    private static BufferedImage createRoundedThumbnail(BufferedImage src, int w, int h, int arc) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = out.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.setClip(new RoundRectangle2D.Double(0, 0, w, h, arc, arc));
        Image scaled = src.getScaledInstance(w, h, Image.SCALE_SMOOTH);
        g2.drawImage(scaled, 0, 0, w, h, null);
        g2.dispose();
        return out;
    }

    private void installContextMenu(JPanel bubble, JTextArea textArea, JLabel imageThumb, JPanel replyBox) {
        JPopupMenu menu = new JPopupMenu();

        JMenuItem copyItem = new JMenuItem("Sao chép nội dung", VectorIcons.getThemed(VectorIcons.Type.COPY, 15, UiTheme::textPrimary));
        copyItem.addActionListener(e -> {
            String txt = message.getContent();
            if ((txt == null || txt.isBlank()) && message.getImageName() != null) {
                txt = "[Ảnh] " + message.getImageName();
            }
            if (txt != null && !txt.isEmpty()) {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(txt), null);
            }
        });
        menu.add(copyItem);

        if (onReplyAction != null) {
            JMenuItem replyItem = new JMenuItem("Trả lời (Reply)", VectorIcons.getThemed(VectorIcons.Type.REPLY, 15, UiTheme::accent));
            replyItem.addActionListener(e -> onReplyAction.accept(message));
            menu.add(replyItem);
        }

        MouseAdapter popupTrigger = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                maybeShow(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                maybeShow(e);
            }

            private void maybeShow(MouseEvent e) {
                if (e.isPopupTrigger()) {
                    menu.show(e.getComponent(), e.getX(), e.getY());
                }
            }
        };

        bubble.addMouseListener(popupTrigger);
        textArea.addMouseListener(popupTrigger);
        if (imageThumb != null) {
            imageThumb.addMouseListener(popupTrigger);
        }
        if (replyBox != null) {
            replyBox.addMouseListener(popupTrigger);
        }
    }

    private Area buildAsymmetricBubbleShape(int w, int h, int bigArc, int tailArc, boolean tailBottomRight) {
        int r = Math.min(bigArc, Math.min(w, h) / 2);
        int sr = Math.min(tailArc, r);
        Area area = new Area(new RoundRectangle2D.Double(0, 0, w - 1, h - 1, r, r));
        if (tailBottomRight) {
            area.add(new Area(new RoundRectangle2D.Double(w - r - 1, h - r - 1, r, r, sr, sr)));
        } else {
            area.add(new Area(new RoundRectangle2D.Double(0, h - r - 1, r, r, sr, sr)));
        }
        return area;
    }

    public void applyThemeColors() {
        if (outgoing) {
            textArea.setForeground(Color.WHITE);
            timeLabel.setForeground(new Color(219, 234, 254));
            if (replyLabel != null) {
                replyLabel.setForeground(new Color(239, 246, 255));
            }
            if (imageThumbLabel != null) {
                imageThumbLabel.setForeground(Color.WHITE);
            }
            if (imageShaLabel != null) {
                imageShaLabel.setForeground(new Color(219, 234, 254));
            }
        } else {
            textArea.setForeground(UiTheme.textPrimary());
            timeLabel.setForeground(UiTheme.textSecondary());
            if (senderLabel != null) {
                senderLabel.setForeground(UiTheme.accent());
            }
            if (replyLabel != null) {
                replyLabel.setForeground(UiTheme.textPrimary());
            }
            if (imageThumbLabel != null) {
                imageThumbLabel.setForeground(UiTheme.textPrimary());
            }
            if (imageShaLabel != null) {
                imageShaLabel.setForeground(UiTheme.online());
            }
        }
        repaint();
    }

    public void updateLayoutForViewportWidth(int viewportWidth) {
        int effectiveWidth = viewportWidth > 0 ? viewportWidth : 740;
        if (Math.abs(effectiveWidth - lastViewportWidth) < 4) {
            return;
        }
        lastViewportWidth = effectiveWidth;

        int maxBubbleWidth = Math.max(220, (int) (effectiveWidth * 0.62));
        int chromeWidth = outgoing ? 54 : 96;
        int maxTextWidth = Math.max(150, maxBubbleWidth - chromeWidth);

        FontMetrics fm = textArea.getFontMetrics(textArea.getFont());
        String content = textArea.getText();
        int naturalWidth = Math.max(42, imageDisplayWidth);
        if (content != null && !content.isEmpty()) {
            String[] lines = content.split("\n", -1);
            for (String line : lines) {
                naturalWidth = Math.max(naturalWidth, fm.stringWidth(line) + 8);
            }
        }
        if (replyLabel != null) {
            naturalWidth = Math.max(naturalWidth, Math.min(maxTextWidth, 210));
        }
        if (imageShaLabel != null) {
            FontMetrics ifm = imageShaLabel.getFontMetrics(imageShaLabel.getFont());
            naturalWidth = Math.max(naturalWidth, Math.min(maxTextWidth, ifm.stringWidth(imageShaLabel.getText()) + 24));
        }
        if (timeLabel != null) {
            FontMetrics tfm = timeLabel.getFontMetrics(timeLabel.getFont());
            naturalWidth = Math.max(naturalWidth, tfm.stringWidth(timeLabel.getText()) + (outgoing ? 26 : 8));
        }
        if (senderLabel != null && isGroup) {
            FontMetrics sfm = senderLabel.getFontMetrics(senderLabel.getFont());
            naturalWidth = Math.max(naturalWidth, sfm.stringWidth(senderLabel.getText()) + 10);
        }

        int targetTextWidth = Math.min(maxTextWidth, naturalWidth);
        if (textArea.isVisible()) {
            textArea.setSize(new Dimension(targetTextWidth, Short.MAX_VALUE));
            Dimension wrappedPref = textArea.getPreferredSize();
            Dimension bounded = new Dimension(targetTextWidth, wrappedPref.height);
            textArea.setPreferredSize(bounded);
            textArea.setMaximumSize(bounded);
        }
        revalidate();
    }

    private static String escapeHtml(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    @Override
    public Dimension getMaximumSize() {
        Dimension pref = getPreferredSize();
        return new Dimension(Integer.MAX_VALUE, pref.height);
    }
}
