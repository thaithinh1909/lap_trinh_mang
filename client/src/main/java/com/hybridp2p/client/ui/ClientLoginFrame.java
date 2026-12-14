package com.hybridp2p.client.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.hybridp2p.client.ClientSessionContext;
import com.hybridp2p.client.net.ClientUdpService;
import com.hybridp2p.client.net.HttpAuthClient;
import com.hybridp2p.client.net.PeerNetworkManager;
import com.hybridp2p.client.net.ServerControlClient;
import com.hybridp2p.common.model.HttpAuthModels.AuthResponse;
import com.hybridp2p.common.model.HttpAuthModels.HealthResponse;
import com.hybridp2p.common.model.TcpPacket;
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
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.RenderingHints;

/**
 * Modern Split-Card Login / Registration window:
 * - Left (42%): Gradient hero panel with P2P mesh graphics and TCP/UDP/HTTP/RMI badges.
 * - Right (58%): Sliding Login/Register tabs, IP Server field with inline status dot,
 *   show/hide password, and Light/Dark theme switch.
 */
public class ClientLoginFrame extends JFrame {

    private final ClientSessionContext context = new ClientSessionContext();
    private final HttpAuthClient httpClient = new HttpAuthClient();

    private final JTextField serverIpField = new JTextField();
    private final JTextField usernameField = new JTextField();
    private final JTextField displayNameField = new JTextField();
    private final JPasswordField passwordField = new JPasswordField();
    private final JLabel displayNameLabel = new JLabel("Tên hiển thị");

    private final JButton loginTabBtn = new JButton("Đăng nhập");
    private final JButton registerTabBtn = new JButton("Đăng ký");
    private final JButton checkConnBtn = new JButton("Kiểm tra");
    private final JButton submitBtn = new JButton("Đăng nhập");
    private final JButton themeToggleBtn = new JButton();
    private final JLabel statusLabel = new JLabel("Nhập IP Server và kiểm tra kết nối");
    private final StatusDotComponent ipStatusDot = new StatusDotComponent();

    private JPanel rightPanel;
    private JPanel tabTrackPanel;
    private JPanel ipBoxWrapper;
    private boolean registerMode = false;

    public ClientLoginFrame() {
        setTitle("Hybrid P2P Messenger - Đăng nhập");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(860, 560);
        setMinimumSize(new Dimension(800, 520));
        setLocationRelativeTo(null);
        buildUi();
        loadSavedConfig();
        applyModeUi();
        applyThemeColors();
    }

    private void buildUi() {
        JPanel root = new JPanel(new GridBagLayout());
        GridBagConstraints rootGbc = new GridBagConstraints();
        rootGbc.fill = GridBagConstraints.BOTH;
        rootGbc.gridy = 0;
        rootGbc.weighty = 1.0;

        // Left 42% hero banner
        SplitCardBannerPanel leftBanner = new SplitCardBannerPanel(
                "Hybrid P2P Messenger",
                "Chat 1-1 & Nhóm trực tiếp, truyền file lớn 64KB + SHA-256 và gọi thoại UDP PCM thời gian thực.",
                "MÔ HÌNH P2P LAI",
                new String[]{"TCP", "UDP", "HTTP", "RMI"}
        );
        rootGbc.gridx = 0;
        rootGbc.weightx = 0.42;
        root.add(leftBanner, rootGbc);

        // Right 58% clean form panel
        rightPanel = new JPanel(new BorderLayout(0, 12));
        rightPanel.setBorder(BorderFactory.createEmptyBorder(20, 34, 22, 34));

        // Top bar inside right panel: theme toggle
        JPanel topRow = new JPanel(new BorderLayout());
        topRow.setOpaque(false);
        JLabel lanBadge = new JLabel("LAN IP máy trạm: " + context.getLanIp());
        lanBadge.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        lanBadge.setForeground(UiTheme.textSecondary());
        topRow.add(lanBadge, BorderLayout.WEST);

        themeToggleBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        themeToggleBtn.setToolTipText("Chuyển đổi giao diện Sáng / Tối");
        themeToggleBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 999; margin: 5,10,5,10");
        themeToggleBtn.addActionListener(e -> toggleTheme());
        topRow.add(themeToggleBtn, BorderLayout.EAST);
        rightPanel.add(topRow, BorderLayout.NORTH);

        // Center form body
        JPanel formContainer = new JPanel();
        formContainer.setOpaque(false);
        formContainer.setLayout(new BoxLayout(formContainer, BoxLayout.Y_AXIS));

        // Sliding pill tab switcher
        tabTrackPanel = new JPanel(new GridLayout(1, 2, 4, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(UiTheme.elevatedBg());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                g2.dispose();
            }
        };
        tabTrackPanel.setOpaque(false);
        tabTrackPanel.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        tabTrackPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        tabTrackPanel.setAlignmentX(Component.LEFT_ALIGNMENT);

        styleModeTab(loginTabBtn);
        styleModeTab(registerTabBtn);
        loginTabBtn.addActionListener(e -> {
            registerMode = false;
            applyModeUi();
        });
        registerTabBtn.addActionListener(e -> {
            registerMode = true;
            applyModeUi();
        });
        tabTrackPanel.add(loginTabBtn);
        tabTrackPanel.add(registerTabBtn);

        formContainer.add(tabTrackPanel);
        formContainer.add(Box.createVerticalStrut(16));

        // IP Server row with inline status dot inside field container
        JLabel ipLbl = new JLabel("Địa chỉ IP Server");
        ipLbl.setFont(new Font("Segoe UI", Font.BOLD, 12));
        ipLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        formContainer.add(ipLbl);
        formContainer.add(Box.createVerticalStrut(5));

        JPanel ipRow = new JPanel(new BorderLayout(8, 0));
        ipRow.setOpaque(false);
        ipRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        ipRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        ipBoxWrapper = new JPanel(new BorderLayout(6, 0)) {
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
        ipBoxWrapper.setOpaque(false);
        ipBoxWrapper.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 8));

        serverIpField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "VD: 192.168.1.10");
        serverIpField.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        serverIpField.setOpaque(false);

        ipBoxWrapper.add(serverIpField, BorderLayout.CENTER);
        ipBoxWrapper.add(ipStatusDot, BorderLayout.EAST);

        checkConnBtn.setPreferredSize(new Dimension(96, 40));
        checkConnBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        ipRow.add(ipBoxWrapper, BorderLayout.CENTER);
        ipRow.add(checkConnBtn, BorderLayout.EAST);
        formContainer.add(ipRow);
        formContainer.add(Box.createVerticalStrut(4));

        statusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        statusLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        formContainer.add(statusLabel);
        formContainer.add(Box.createVerticalStrut(12));

        // Username
        JLabel userLbl = new JLabel("Tên đăng nhập");
        userLbl.setFont(new Font("Segoe UI", Font.BOLD, 12));
        userLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        formContainer.add(userLbl);
        formContainer.add(Box.createVerticalStrut(5));

        usernameField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Nhập tên đăng nhập (3-32 ký tự)");
        usernameField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        usernameField.setAlignmentX(Component.LEFT_ALIGNMENT);
        formContainer.add(usernameField);
        formContainer.add(Box.createVerticalStrut(10));

        // Display name (register mode)
        displayNameLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        displayNameLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        formContainer.add(displayNameLabel);
        formContainer.add(Box.createVerticalStrut(5));

        displayNameField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Tên hiển thị với bạn bè");
        displayNameField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        displayNameField.setAlignmentX(Component.LEFT_ALIGNMENT);
        formContainer.add(displayNameField);
        formContainer.add(Box.createVerticalStrut(10));

        // Password
        JLabel passLbl = new JLabel("Mật khẩu");
        passLbl.setFont(new Font("Segoe UI", Font.BOLD, 12));
        passLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        formContainer.add(passLbl);
        formContainer.add(Box.createVerticalStrut(5));

        passwordField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Nhập mật khẩu");
        passwordField.putClientProperty(FlatClientProperties.STYLE, "showRevealButton: true");
        passwordField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        passwordField.setAlignmentX(Component.LEFT_ALIGNMENT);
        formContainer.add(passwordField);
        formContainer.add(Box.createVerticalStrut(18));

        // Primary CTA button
        submitBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        submitBtn.setPreferredSize(new Dimension(0, 42));
        submitBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        submitBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        submitBtn.putClientProperty(FlatClientProperties.STYLE,
                "background: #2563EB; foreground: #FFFFFF; font: bold 14 \"Segoe UI\"; arc: 14");
        formContainer.add(submitBtn);
        formContainer.add(Box.createVerticalGlue());

        rightPanel.add(formContainer, BorderLayout.CENTER);

        rootGbc.gridx = 1;
        rootGbc.weightx = 0.58;
        root.add(rightPanel, rootGbc);

        setContentPane(root);
        getRootPane().setDefaultButton(submitBtn);

        checkConnBtn.addActionListener(e -> testServerHealth());
        submitBtn.addActionListener(e -> submitForm());
    }

    private void styleModeTab(JButton btn) {
        btn.setFont(new Font("Segoe UI", Font.BOLD, 13));
        btn.setFocusPainted(false);
        btn.setBorderPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.putClientProperty(FlatClientProperties.STYLE, "arc: 10");
    }

    private void loadSavedConfig() {
        serverIpField.setText(context.getConfig().getProperty("server.ip", ""));
        usernameField.setText(context.getConfig().getProperty("last.username", ""));
    }

    private void applyModeUi() {
        displayNameLabel.setVisible(registerMode);
        displayNameField.setVisible(registerMode);
        submitBtn.setText(registerMode ? "Đăng ký tài khoản" : "Đăng nhập hệ thống");
        setTitle(registerMode ? "Hybrid P2P Messenger - Đăng ký" : "Hybrid P2P Messenger - Đăng nhập");
        updateTabStyles();
        revalidate();
        repaint();
    }

    private void updateTabStyles() {
        if (!registerMode) {
            loginTabBtn.setBackground(UiTheme.cardBg());
            loginTabBtn.setForeground(UiTheme.accent());
            loginTabBtn.setOpaque(true);
            registerTabBtn.setBackground(new Color(0, 0, 0, 0));
            registerTabBtn.setForeground(UiTheme.textSecondary());
            registerTabBtn.setOpaque(false);
        } else {
            registerTabBtn.setBackground(UiTheme.cardBg());
            registerTabBtn.setForeground(UiTheme.accent());
            registerTabBtn.setOpaque(true);
            loginTabBtn.setBackground(new Color(0, 0, 0, 0));
            loginTabBtn.setForeground(UiTheme.textSecondary());
            loginTabBtn.setOpaque(false);
        }
    }

    private void toggleTheme() {
        boolean nextDark = !ClientThemeManager.isDarkMode();
        ClientThemeManager.applyTheme(nextDark);
        context.getConfig().setProperty("theme", nextDark ? "dark" : "light");
        applyThemeColors();
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                ConfigUtil.save(ClientSessionContext.CONFIG_FILE, context.getConfig(), "Hybrid P2P Client Configuration");
                return null;
            }
        }.execute();
    }

    private void applyThemeColors() {
        boolean dark = ClientThemeManager.isDarkMode();
        rightPanel.setBackground(UiTheme.sidebarBg());
        themeToggleBtn.setText(dark ? "Sáng" : "Tối");
        themeToggleBtn.setIcon(VectorIcons.getThemed(
                dark ? VectorIcons.Type.SUN : VectorIcons.Type.MOON, 15, UiTheme::textPrimary));
        updateTabStyles();
        repaint();
    }

    private void testServerHealth() {
        String ip = serverIpField.getText().trim();
        if (ip.isEmpty()) {
            ipStatusDot.setDotColor(UiTheme.danger());
            setStatus("Vui lòng nhập địa chỉ IP Server trước.", UiTheme.danger());
            return;
        }
        checkConnBtn.setEnabled(false);
        ipStatusDot.setDotColor(UiTheme.warning());
        setStatus("Đang kiểm tra HTTP GET http://" + ip + ":8080/api/health ...", UiTheme.accent());

        new SwingWorker<HealthResponse, Void>() {
            private long elapsedMs;

            @Override
            protected HealthResponse doInBackground() throws Exception {
                long start = System.currentTimeMillis();
                HealthResponse res = httpClient.checkHealth(ip);
                elapsedMs = System.currentTimeMillis() - start;
                context.setServerIp(ip);
                context.saveConfig();
                return res;
            }

            @Override
            protected void done() {
                checkConnBtn.setEnabled(true);
                try {
                    HealthResponse res = get();
                    ipStatusDot.setDotColor(UiTheme.online());
                    setStatus("Kết nối HTTP OK (" + elapsedMs + " ms) • Server LAN: " + res.getLanIp(),
                            UiTheme.online());
                } catch (Exception ex) {
                    ipStatusDot.setDotColor(UiTheme.danger());
                    setStatus("Kết nối thất bại: " + extractError(ex), UiTheme.danger());
                }
            }
        }.execute();
    }

    private void submitForm() {
        String ip = serverIpField.getText().trim();
        String username = usernameField.getText().trim();
        String displayName = displayNameField.getText().trim();
        String password = new String(passwordField.getPassword());

        if (ip.isEmpty() || username.isEmpty() || password.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Vui lòng nhập đầy đủ IP Server, tên đăng nhập và mật khẩu.",
                    "Thiếu thông tin", JOptionPane.WARNING_MESSAGE);
            return;
        }

        submitBtn.setEnabled(false);
        checkConnBtn.setEnabled(false);

        if (registerMode) {
            setStatus("Đang đăng ký tài khoản qua HTTP...", UiTheme.accent());
            new SwingWorker<AuthResponse, Void>() {
                @Override
                protected AuthResponse doInBackground() throws Exception {
                    AuthResponse resp = httpClient.register(ip, username, displayName, password);
                    if (resp != null && resp.isSuccess()) {
                        context.setServerIp(ip);
                        context.setUsername(username);
                        context.saveConfig();
                    }
                    return resp;
                }

                @Override
                protected void done() {
                    submitBtn.setEnabled(true);
                    checkConnBtn.setEnabled(true);
                    try {
                        AuthResponse resp = get();
                        if (resp.isSuccess()) {
                            ipStatusDot.setDotColor(UiTheme.online());
                            setStatus("Đăng ký thành công! Vui lòng đăng nhập.", UiTheme.online());
                            JOptionPane.showMessageDialog(ClientLoginFrame.this,
                                    "Đăng ký tài khoản '" + username + "' thành công! Hãy đăng nhập ngay.",
                                    "Đăng ký thành công", JOptionPane.INFORMATION_MESSAGE);
                            registerMode = false;
                            applyModeUi();
                        } else {
                            setStatus(resp.getMessage(), UiTheme.danger());
                        }
                    } catch (Exception ex) {
                        ipStatusDot.setDotColor(UiTheme.danger());
                        setStatus("Lỗi đăng ký: " + extractError(ex), UiTheme.danger());
                    }
                }
            }.execute();
        } else {
            setStatus("Đang xác thực và khởi tạo kênh P2P...", UiTheme.accent());
            new SwingWorker<BootstrappedClient, Void>() {
                @Override
                protected BootstrappedClient doInBackground() throws Exception {
                    AuthResponse auth = httpClient.login(ip, username, password);
                    if (!auth.isSuccess()) {
                        throw new IllegalStateException(auth.getMessage());
                    }
                    context.setServerIp(ip);
                    context.setUsername(auth.getUsername());
                    context.setDisplayName(auth.getDisplayName());
                    context.setAvatarColor(auth.getAvatarColor());
                    context.setSessionToken(auth.getSessionToken());
                    context.saveConfig();

                    ServerControlClient serverClient = new ServerControlClient(context);
                    ClientUdpService udpService = new ClientUdpService(context);
                    PeerNetworkManager peerNetwork = new PeerNetworkManager(context, serverClient);

                    try {
                        udpService.startDynamicSocket();
                        peerNetwork.start();
                        TcpPacket registerResp = serverClient.connectAndRegister();
                        udpService.startHeartbeat();
                        return new BootstrappedClient(serverClient, udpService, peerNetwork, registerResp);
                    } catch (Exception e) {
                        udpService.stop();
                        peerNetwork.stop();
                        serverClient.close();
                        throw e;
                    }
                }

                @Override
                protected void done() {
                    submitBtn.setEnabled(true);
                    checkConnBtn.setEnabled(true);
                    try {
                        BootstrappedClient boot = get();
                        ClientMainFrame mainFrame = new ClientMainFrame(
                                context, httpClient, boot.serverClient, boot.udpService, boot.peerNetwork, boot.registerResp);
                        mainFrame.setVisible(true);
                        dispose();
                    } catch (Exception ex) {
                        ipStatusDot.setDotColor(UiTheme.danger());
                        String msg = extractError(ex);
                        setStatus("Đăng nhập thất bại: " + msg, UiTheme.danger());
                        JOptionPane.showMessageDialog(ClientLoginFrame.this,
                                "Không thể đăng nhập:\n" + msg,
                                "Lỗi đăng nhập", JOptionPane.ERROR_MESSAGE);
                    }
                }
            }.execute();
        }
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

    private static class BootstrappedClient {
        final ServerControlClient serverClient;
        final ClientUdpService udpService;
        final PeerNetworkManager peerNetwork;
        final TcpPacket registerResp;

        BootstrappedClient(ServerControlClient serverClient, ClientUdpService udpService,
                           PeerNetworkManager peerNetwork, TcpPacket registerResp) {
            this.serverClient = serverClient;
            this.udpService = udpService;
            this.peerNetwork = peerNetwork;
            this.registerResp = registerResp;
        }
    }
}
