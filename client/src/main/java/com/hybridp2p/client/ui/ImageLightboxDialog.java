package com.hybridp2p.client.ui;

import com.hybridp2p.common.ui.UiTheme;
import com.hybridp2p.common.ui.VectorIcons;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Image;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * Lightbox dialog to preview received/sent P2P images cleanly with Save As and Open Folder actions.
 */
public class ImageLightboxDialog extends JDialog {

    private final File imageFile;
    private final String sha256;

    public ImageLightboxDialog(Window owner, File imageFile, String title, String sha256) {
        super(owner, title != null && !title.isBlank() ? title : imageFile.getName(), ModalityType.APPLICATION_MODAL);
        this.imageFile = imageFile;
        this.sha256 = sha256;
        buildUi();
    }

    private void buildUi() {
        setSize(860, 640);
        setMinimumSize(new Dimension(560, 420));
        setLocationRelativeTo(getOwner());
        setLayout(new BorderLayout());

        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(new java.awt.Color(15, 23, 42));
        root.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));

        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);
        JLabel nameLbl = new JLabel(imageFile.getName());
        nameLbl.setFont(new Font("Segoe UI", Font.BOLD, 15));
        nameLbl.setForeground(java.awt.Color.WHITE);
        header.add(nameLbl, BorderLayout.WEST);

        if (sha256 != null && !sha256.isBlank()) {
            JLabel shaLbl = new JLabel("SHA-256: " + sha256.substring(0, Math.min(16, sha256.length())) + "...");
            shaLbl.setIcon(VectorIcons.get(VectorIcons.Type.SHIELD_CHECK, 15, UiTheme.online()));
            shaLbl.setFont(new Font("Consolas", Font.PLAIN, 12));
            shaLbl.setForeground(new java.awt.Color(167, 243, 208));
            header.add(shaLbl, BorderLayout.EAST);
        }
        root.add(header, BorderLayout.NORTH);

        JLabel previewLabel = new JLabel("Đang nạp ảnh...", JLabel.CENTER);
        previewLabel.setForeground(new java.awt.Color(203, 213, 225));
        previewLabel.setFont(new Font("Segoe UI", Font.PLAIN, 13));

        JScrollPane scroll = new JScrollPane(previewLabel);
        scroll.getViewport().setBackground(new java.awt.Color(15, 23, 42));
        scroll.setBorder(BorderFactory.createLineBorder(new java.awt.Color(30, 41, 59), 1));
        root.add(scroll, BorderLayout.CENTER);

        JPanel actions = new JPanel();
        actions.setOpaque(false);
        actions.setLayout(new BoxLayout(actions, BoxLayout.X_AXIS));

        JButton saveBtn = createActionButton("Lưu ảnh...", VectorIcons.Type.IMAGE, UiTheme.accent());
        saveBtn.addActionListener(e -> saveImageCopy());

        JButton folderBtn = createActionButton("Mở thư mục", VectorIcons.Type.FOLDER, new java.awt.Color(51, 65, 85));
        folderBtn.addActionListener(e -> openParentFolder());

        JButton closeBtn = createActionButton("Đóng", null, new java.awt.Color(71, 85, 105));
        closeBtn.addActionListener(e -> dispose());

        actions.add(Box.createHorizontalGlue());
        actions.add(saveBtn);
        actions.add(Box.createHorizontalStrut(10));
        actions.add(folderBtn);
        actions.add(Box.createHorizontalStrut(10));
        actions.add(closeBtn);
        actions.add(Box.createHorizontalGlue());

        root.add(actions, BorderLayout.SOUTH);
        add(root, BorderLayout.CENTER);

        Thread loader = new Thread(() -> {
            try {
                BufferedImage img = ImageIO.read(imageFile);
                if (img != null) {
                    int maxW = 790;
                    int maxH = 490;
                    double ratio = Math.min((double) maxW / img.getWidth(), (double) maxH / img.getHeight());
                    Image scaled = ratio < 1.0
                            ? img.getScaledInstance((int) (img.getWidth() * ratio), (int) (img.getHeight() * ratio), Image.SCALE_SMOOTH)
                            : img;
                    SwingUtilities.invokeLater(() -> {
                        previewLabel.setText(null);
                        previewLabel.setIcon(new ImageIcon(scaled));
                    });
                } else {
                    SwingUtilities.invokeLater(() -> previewLabel.setText("Không thể đọc định dạng ảnh."));
                }
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> previewLabel.setText("Lỗi đọc ảnh: " + ex.getMessage()));
            }
        }, "lightbox-image-loader");
        loader.setDaemon(true);
        loader.start();
    }

    private JButton createActionButton(String text, VectorIcons.Type iconType, java.awt.Color bg) {
        JButton btn = new JButton(text);
        if (iconType != null) {
            btn.setIcon(VectorIcons.get(iconType, 16, java.awt.Color.WHITE));
        }
        btn.setFont(new Font("Segoe UI", Font.BOLD, 12));
        btn.setForeground(java.awt.Color.WHITE);
        btn.setBackground(bg);
        btn.setFocusPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setBorder(BorderFactory.createEmptyBorder(8, 16, 8, 16));
        return btn;
    }

    private void saveImageCopy() {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File(imageFile.getName()));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File dest = chooser.getSelectedFile();
        Thread t = new Thread(() -> {
            try {
                Files.copy(imageFile.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING);
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this,
                        "Đã lưu ảnh tới: " + dest.getAbsolutePath(), "Lưu thành công", JOptionPane.INFORMATION_MESSAGE));
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this,
                        "Lỗi lưu ảnh: " + ex.getMessage(), "Lỗi", JOptionPane.ERROR_MESSAGE));
            }
        }, "lightbox-save");
        t.setDaemon(true);
        t.start();
    }

    private void openParentFolder() {
        File folder = imageFile.getParentFile();
        if (folder == null || !folder.exists()) {
            return;
        }
        Thread t = new Thread(() -> {
            try {
                if (Desktop.isDesktopSupported()) {
                    Desktop.getDesktop().open(folder);
                }
            } catch (Exception ignored) {
            }
        }, "lightbox-open-folder");
        t.setDaemon(true);
        t.start();
    }
}
