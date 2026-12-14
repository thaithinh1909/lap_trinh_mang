package com.hybridp2p.admin.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.hybridp2p.admin.net.AdminRmiClient;
import com.hybridp2p.common.model.AdminLoginResult;
import com.hybridp2p.common.ui.SplitCardBannerPanel;
import com.hybridp2p.common.ui.UiTheme;
import com.hybridp2p.common.ui.VectorIcons;
import com.hybridp2p.common.util.ConfigUtil;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.RenderingHints;
import java.util.Properties;

/**
 * Modern Split-Card Admin Login window connecting via Java RMI (1099 / 1100).
 */
public class AdminLoginFrame extends JFrame {

    private static final String CONFIG_FILE = "admin-config.properties";

    private final Properties config;
    private final AdminRmiClient rmiClient = new AdminRmiClient();

    private final JTextField serverIpField = new JTextField();
    private final JTextField usernameField = new JTextField();
    private final JPasswordField passwordField = new JPasswordField();
    private final JButton checkConnBtn = new JButton("Kiểm tra");
    private final JButton loginBtn = new JButton("Đăng nhập Admin");
    private final JButton themeToggleBtn = new JButton();
    private final JLabel statusLabel = new JLabel("Nhập IP Server để kết nối qua Java RMI");
    private final StatusDotComponent ipStatusDot = new StatusDotComponent();

    private JPanel rightPanel;
    private JLabel titleLbl;
    private JLabel subtitleLbl;

    public AdminLoginFrame() {
        this.config = ConfigUtil.load(CONFIG_FILE);
        setTitle("Hybrid P2P Admin - Đăng nhập Quản trị (Java RMI)");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(860, 540);
        setMinimumSize(new Dimension(780, 500));
        setLocationRelativeTo(null);
        buildUi();
        loadSavedValues();
        applyThemeColors();
    }

    private void buildUi() {
        JPanel root = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.BOTH;
        gbc.gridy = 0;
        gbc.weighty = 1.0;

        // Left 42% hero banner
        SplitCardBannerPanel leftBanner = new SplitCardBannerPanel(
                "Hybrid P2P Admin",
                "Giám sát thời gian thực người dùng online, nhóm chat và điều phối ngắt kết nối qua Java RMI.",
                "QUẢN TRỊ HỆ THỐNG",
                new String[]{"Java RMI", "Port 1099", "Port 1100", "PBKDF2"}
        );
        gbc.gridx = 0;
        gbc.weightx = 0.42;
        root.add(leftBanner, gbc);

        // Right 58% login panel
        rightPanel = new JPanel(new BorderLayout(0, 14));
        rightPanel.setBorder(BorderFactory.createEmptyBorder(22, 34, 22, 34));

        JPanel topBar = new JPanel(new BorderLayout());
        topBar.setOpaque(false);
        JLabel rmiBadge = new JLabel("Giao thức: Java RMI Registry 1099 / Export 1100");
        rmiBadge.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        rmiBadge.setForeground(UiTheme.textSecondary());
        topBar.add(rmiBadge, BorderLayout.WEST);

        themeToggleBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        themeToggleBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 999; margin: 5,10,5,10");
        themeToggleBtn.addActionListener(e -> toggleTheme());
        topBar.add(themeToggleBtn, BorderLayout.EAST);
        rightPanel.add(topBar, BorderLayout.NORTH);

        JPanel form = new JPanel();
        form.setOpaque(false);
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));

        titleLbl = new JLabel("Đăng nhập Quản trị viên");
        titleLbl.setFont(new Font("Segoe UI", Font.BOLD, 22));
        titleLbl.setAlignmentX(Component.LEFT_ALIGNMENT);

        subtitleLbl = new JLabel("Xác thực PBKDF2 + Salt qua dịch vụ RMI Server");
        subtitleLbl.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        subtitleLbl.setAlignmentX(Component.LEFT_ALIGNMENT);

        form.add(Box.createVerticalStrut(10));
        form.add(titleLbl);
        form.add(Box.createVerticalStrut(4));
        form.add(subtitleLbl);
        form.add(Box.createVerticalStrut(22));

        JLabel ipLbl = new JLabel("Địa chỉ IP Server");
        ipLbl.setFont(new Font("Segoe UI", Font.BOLD, 12));
        ipLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(ipLbl);
        form.add(Box.createVerticalStrut(5));

        JPanel ipRow = new JPanel(new BorderLayout(8, 0));
        ipRow.setOpaque(false);
        ipRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        ipRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel ipWrap = new JPanel(new BorderLayout(6, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(UiTheme.inputBg());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                g2.setColor(UiTheme.borderHairline());
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
                g2.dispose();
            }
        };
        ipWrap.setOpaque(false);
        ipWrap.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 8));

        serverIpField.setOpaque(false);
        serverIpField.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        serverIpField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "VD: 192.168.1.10");
        ipWrap.add(serverIpField, BorderLayout.CENTER);
        ipWrap.add(ipStatusDot, BorderLayout.EAST);

        checkConnBtn.setPreferredSize(new Dimension(96, 40));
        checkConnBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        ipRow.add(ipWrap, BorderLayout.CENTER);
        ipRow.add(checkConnBtn, BorderLayout.EAST);
        form.add(ipRow);
        form.add(Box.createVerticalStrut(4));

        statusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        statusLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(statusLabel);
        form.add(Box.createVerticalStrut(14));

        JLabel userLbl = new JLabel("Tên đăng nhập Admin");
        userLbl.setFont(new Font("Segoe UI", Font.BOLD, 12));
        userLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(userLbl);
        form.add(Box.createVerticalStrut(5));

        usernameField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Tài khoản quản trị (mặc định: admin)");
        usernameField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        usernameField.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(usernameField);
        form.add(Box.createVerticalStrut(12));

        JLabel passLbl = new JLabel("Mật khẩu");
        passLbl.setFont(new Font("Segoe UI", Font.BOLD, 12));
        passLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(passLbl);
        form.add(Box.createVerticalStrut(5));

        passwordField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Mật khẩu quản trị");
        passwordField.putClientProperty(FlatClientProperties.STYLE, "showRevealButton: true");
        passwordField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        passwordField.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(passwordField);
        form.add(Box.createVerticalStrut(20));

        loginBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        loginBtn.setPreferredSize(new Dimension(0, 42));
        loginBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        loginBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        loginBtn.putClientProperty(FlatClientProperties.STYLE,
                "background: #2563EB; foreground: #FFFFFF; font: bold 14 \"Segoe UI\"; arc: 14");
        form.add(loginBtn);
        form.add(Box.createVerticalGlue());

        rightPanel.add(form, BorderLayout.CENTER);

        JLabel hintLabel = new JLabel("Mặc định lần đầu: admin / admin123");
        hintLabel.setFont(new Font("Segoe UI", Font.ITALIC, 11));
        hintLabel.setForeground(UiTheme.textSecondary());
        rightPanel.add(hintLabel, BorderLayout.SOUTH);

        gbc.gridx = 1;
        gbc.weightx = 0.58;
        root.add(rightPanel, gbc);

        setContentPane(root);
        getRootPane().setDefaultButton(loginBtn);

        checkConnBtn.addActionListener(e -> checkConnection());
        loginBtn.addActionListener(e -> performLogin());
    }

    private void loadSavedValues() {
        serverIpField.setText(config.getProperty("server.ip", ""));
        usernameField.setText(config.getProperty("last.admin", "admin"));
    }

    private void saveConfig(String ip, String username) {
        config.setProperty("server.ip", ip);
        config.setProperty("last.admin", username);
        config.setProperty("theme", AdminThemeManager.isDarkMode() ? "dark" : "light");
        ConfigUtil.save(CONFIG_FILE, config, "Hybrid P2P Admin Configuration");
    }

    private void toggleTheme() {
        boolean nextDark = !AdminThemeManager.isDarkMode();
        AdminThemeManager.applyTheme(nextDark);
        config.setProperty("theme", nextDark ? "dark" : "light");
        applyThemeColors();
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                ConfigUtil.save(CONFIG_FILE, config, "Hybrid P2P Admin Configuration");
                return null;
            }
        }.execute();
    }

    private void applyThemeColors() {
        boolean dark = AdminThemeManager.isDarkMode();
        rightPanel.setBackground(UiTheme.sidebarBg());
        titleLbl.setForeground(UiTheme.textPrimary());
        subtitleLbl.setForeground(UiTheme.textSecondary());
        themeToggleBtn.setText(dark ? "Sáng" : "Tối");
        themeToggleBtn.setIcon(VectorIcons.getThemed(
                dark ? VectorIcons.Type.SUN : VectorIcons.Type.MOON, 15, UiTheme::textPrimary));
        repaint();
    }

    private void checkConnection() {
        String ip = serverIpField.getText().trim();
        if (ip.isEmpty()) {
            ipStatusDot.setDotColor(UiTheme.danger());
            setStatus("Vui lòng nhập địa chỉ IP Server trước.", UiTheme.danger());
            return;
        }
        checkConnBtn.setEnabled(false);
        ipStatusDot.setDotColor(UiTheme.warning());
        setStatus("Đang kiểm tra RMI tới " + ip + ":1099 ...", UiTheme.accent());

        new SwingWorker<Boolean, Void>() {
            private long elapsedMs;

            @Override
            protected Boolean doInBackground() throws Exception {
                long start = System.currentTimeMillis();
                boolean ok = rmiClient.testConnection(ip);
                elapsedMs = System.currentTimeMillis() - start;
                if (ok) {
                    saveConfig(ip, usernameField.getText().trim());
                }
                return ok;
            }

            @Override
            protected void done() {
                checkConnBtn.setEnabled(true);
                try {
                    if (get()) {
                        ipStatusDot.setDotColor(UiTheme.online());
                        setStatus("Kết nối RMI thành công! (" + elapsedMs + " ms)", UiTheme.online());
                    } else {
                        ipStatusDot.setDotColor(UiTheme.danger());
                        setStatus("Server không phản hồi ping RMI.", UiTheme.danger());
                    }
                } catch (Exception ex) {
                    ipStatusDot.setDotColor(UiTheme.danger());
                    setStatus("Không thể kết nối RMI: " + extractError(ex), UiTheme.danger());
                }
            }
        }.execute();
    }

    private void performLogin() {
        String ip = serverIpField.getText().trim();
        String user = usernameField.getText().trim();
        String pass = new String(passwordField.getPassword());

        if (ip.isEmpty() || user.isEmpty() || pass.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Vui lòng nhập đầy đủ IP Server, tài khoản và mật khẩu.",
                    "Thiếu thông tin", JOptionPane.WARNING_MESSAGE);
            return;
        }

        loginBtn.setEnabled(false);
        checkConnBtn.setEnabled(false);
        setStatus("Đang xác thực Admin qua RMI...", UiTheme.accent());

        new SwingWorker<AdminLoginResult, Void>() {
            @Override
            protected AdminLoginResult doInBackground() throws Exception {
                AdminLoginResult res = rmiClient.login(ip, user, pass);
                if (res != null && res.isSuccess()) {
                    saveConfig(ip, user);
                }
                return res;
            }

            @Override
            protected void done() {
                loginBtn.setEnabled(true);
                checkConnBtn.setEnabled(true);
                try {
                    AdminLoginResult result = get();
                    if (result != null && result.isSuccess()) {
                        AdminDashboardFrame dashboard = new AdminDashboardFrame(rmiClient, config, CONFIG_FILE);
                        dashboard.setVisible(true);
                        dispose();
                    } else {
                        ipStatusDot.setDotColor(UiTheme.danger());
                        String msg = result != null ? result.getMessage() : "Đăng nhập thất bại.";
                        setStatus(msg, UiTheme.danger());
                        JOptionPane.showMessageDialog(AdminLoginFrame.this, msg, "Đăng nhập thất bại", JOptionPane.ERROR_MESSAGE);
                    }
                } catch (Exception ex) {
                    ipStatusDot.setDotColor(UiTheme.danger());
                    String err = extractError(ex);
                    setStatus("Lỗi RMI: " + err, UiTheme.danger());
                    JOptionPane.showMessageDialog(AdminLoginFrame.this, "Không thể đăng nhập RMI:\n" + err,
                            "Lỗi kết nối", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void setStatus(String text, Color color) {
        statusLabel.setText(text);
        statusLabel.setForeground(color);
    }

    private String extractError(Exception ex) {
        Throwable t = ex;
        while (t.getCause() != null) {
            t = t.getCause();
        }
        return t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
    }

    private static class StatusDotComponent extends JComponent {
        private Color dotColor = new Color(0x94A3B8);

        StatusDotComponent() {
            setPreferredSize(new Dimension(16, 16));
            setOpaque(false);
        }

        void setDotColor(Color c) {
            this.dotColor = c;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int d = 10;
            int x = (getWidth() - d) / 2;
            int y = (getHeight() - d) / 2;
            g2.setColor(new Color(dotColor.getRed(), dotColor.getGreen(), dotColor.getBlue(), 60));
            g2.fillOval(x - 2, y - 2, d + 4, d + 4);
            g2.setColor(dotColor);
            g2.fillOval(x, y, d, d);
            g2.dispose();
        }
    }
}
