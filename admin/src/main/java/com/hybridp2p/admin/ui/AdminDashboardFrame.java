package com.hybridp2p.admin.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.hybridp2p.admin.net.AdminRmiClient;
import com.hybridp2p.common.model.AdminChatMessage;
import com.hybridp2p.common.model.AdminOnlineUser;
import com.hybridp2p.common.model.AdminStats;
import com.hybridp2p.common.model.GroupInfo;
import com.hybridp2p.common.ui.UiTheme;
import com.hybridp2p.common.ui.VectorIcons;
import com.hybridp2p.common.util.ConfigUtil;

import javax.swing.AbstractCellEditor;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Properties;

/**
 * Modern Admin Dashboard over Java RMI:
 * - Header with live RMI status badge, Refresh, Light/Dark toggle, Logout
 * - 4 rounded KPI Cards with left accent stripe + vector icon + bold counter
 * - Flat 44px zebra-striped JTable with green "Online" pill badge and inline red "Kick" button per row
 * - Collapsible dark console Activity Log at the bottom.
 */
public class AdminDashboardFrame extends JFrame {

    private final AdminRmiClient rmiClient;
    private final Properties config;
    private final String configFile;

    private final JLabel totalUsersVal = new JLabel("0");
    private final JLabel onlineUsersVal = new JLabel("0");
    private final JLabel totalGroupsVal = new JLabel("0");
    private final JLabel totalBlocksVal = new JLabel("0");
    private final JLabel totalConnVal = new JLabel("0");
    private final JLabel rmiStatusBadge = new JLabel();
    private final JLabel lastSyncLabel = new JLabel("Đang đồng bộ...");

    private final DefaultTableModel onlineTableModel;
    private final JTable onlineTable;
    private final TableRowSorter<DefaultTableModel> onlineSorter;
    private final JTextField searchField = new JTextField(22);

    private final DefaultTableModel groupsTableModel;
    private final DefaultListModel<String> registeredUsersModel = new DefaultListModel<>();

    // Tab 3: Support 2-way Chat Admin <-> Client
    private final JTabbedPane tabs = new JTabbedPane();
    private final JLabel supportTabBadge = new JLabel("0", SwingConstants.CENTER);
    private final DefaultListModel<SupportThread> supportListModel = new DefaultListModel<>();
    private final JList<SupportThread> supportUserList = new JList<>(supportListModel);
    private final JLabel supportChatHeaderTitle = new JLabel("Chọn người dùng để hỗ trợ");
    private final JLabel supportChatHeaderSub = new JLabel("Tin nhắn đi qua TCP Server 8888 <-> Java RMI");
    private final JPanel supportMessagesPanel = new JPanel();
    private final JScrollPane supportScrollPane = new JScrollPane(supportMessagesPanel);
    private final JTextField supportInputField = new JTextField();
    private final JButton supportSendBtn = new JButton("Gửi");
    private final java.util.Map<String, Long> lastReadTsByUser = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Set<String> seenSupportMsgIds = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.Map<String, Boolean> onlineUsersSet = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.List<AdminChatMessage> cachedAdminMessages = new java.util.concurrent.CopyOnWriteArrayList<>();
    private String selectedSupportUser = null;
    private boolean isUpdatingSupportList = false;

    private final JButton announceBtn = new JButton("Thông báo");
    private final JButton refreshBtn = new JButton("Làm mới");
    private final JButton themeBtn = new JButton();
    private final JButton logoutBtn = new JButton("Đăng xuất");
    private final JButton toggleLogBtn = new JButton("Thu gọn Log");

    private final JTextArea activityLogArea = new JTextArea();
    private JPanel rootPanel;
    private JPanel logBodyPanel;
    private JSplitPane mainVerticalSplit;
    private boolean logExpanded = true;

    private final Timer refreshTimer;
    private final Timer supportPollTimer;
    private volatile boolean refreshInFlight = false;
    private volatile boolean supportSyncInFlight = false;
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss dd/MM");
    private final SimpleDateFormat logTimeFormat = new SimpleDateFormat("HH:mm:ss");
    private final UiTheme.ThemeListener themeListener = dark -> applyDesignSystemColors();

    public AdminDashboardFrame(AdminRmiClient rmiClient, Properties config, String configFile) {
        this.rmiClient = rmiClient;
        this.config = config;
        this.configFile = configFile;

        setTitle("Hybrid P2P Admin Dashboard - " + rmiClient.getServerIp());
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setSize(1160, 740);
        setMinimumSize(new Dimension(960, 620));
        setLocationRelativeTo(null);

        onlineTableModel = new DefaultTableModel(
                new Object[]{"Username", "Tên hiển thị", "Địa chỉ IP", "TCP Port", "UDP Port", "Trạng thái", "Hành động"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return column == 6; // Inline Kick button column
            }
        };
        onlineTable = new JTable(onlineTableModel);
        onlineTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        onlineTable.setRowHeight(44);
        onlineTable.setShowGrid(false);
        onlineTable.setFillsViewportHeight(true);
        onlineSorter = new TableRowSorter<>(onlineTableModel);
        onlineTable.setRowSorter(onlineSorter);

        groupsTableModel = new DefaultTableModel(
                new Object[]{"Group ID", "Tên nhóm", "Chủ nhóm", "Số TV", "Danh sách thành viên"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        UiTheme.addThemeListener(themeListener);
        buildUi();
        applyDesignSystemColors();

        appendLog("INFO", "Đăng nhập RMI thành công tới " + rmiClient.getServerIp() + ":1099/1100 (Admin: "
                + rmiClient.getAdminUsername() + ")");

        refreshTimer = new Timer(3000, e -> refreshData(false));
        refreshTimer.start();
        supportPollTimer = new Timer(1700, e -> pollAdminMessagesAsync());
        supportPollTimer.start();
        refreshData(true);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                performLogout(true);
            }
        });
    }

    private void buildUi() {
        rootPanel = new JPanel(new BorderLayout(14, 14));
        rootPanel.setBorder(BorderFactory.createEmptyBorder(18, 22, 16, 22));

        // Top Bar
        JPanel topBar = new JPanel(new BorderLayout(12, 0));
        topBar.setOpaque(false);

        JPanel leftTitle = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        leftTitle.setOpaque(false);
        JLabel titleLabel = new JLabel("Dashboard Quản trị P2P");
        titleLabel.setFont(new Font("Segoe UI", Font.BOLD, 21));

        rmiStatusBadge.setIcon(VectorIcons.get(VectorIcons.Type.DOT_ONLINE, 10, UiTheme.online()));
        rmiStatusBadge.setText("RMI Online • " + rmiClient.getServerIp() + ":1099/1100");
        rmiStatusBadge.setFont(new Font("Segoe UI", Font.BOLD, 11));
        rmiStatusBadge.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        JPanel rmiBadgeWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(rmiStatusBadge.getBackground());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 999, 999);
                g2.dispose();
            }
        };
        rmiBadgeWrap.setOpaque(false);
        rmiBadgeWrap.add(rmiStatusBadge);

        leftTitle.add(titleLabel);
        leftTitle.add(rmiBadgeWrap);

        JPanel rightActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        rightActions.setOpaque(false);
        announceBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        announceBtn.setToolTipText("Gửi thông báo hệ thống tới tất cả Client online");
        refreshBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        themeBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        logoutBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        announceBtn.addActionListener(e -> openBroadcastAnnouncementDialog());
        refreshBtn.addActionListener(e -> refreshData(true));
        themeBtn.addActionListener(e -> toggleTheme());
        logoutBtn.putClientProperty(FlatClientProperties.STYLE, "foreground: #EF4444");
        logoutBtn.addActionListener(e -> performLogout(false));

        rightActions.add(announceBtn);
        rightActions.add(refreshBtn);
        rightActions.add(themeBtn);
        rightActions.add(logoutBtn);

        topBar.add(leftTitle, BorderLayout.WEST);
        topBar.add(rightActions, BorderLayout.EAST);

        // 5 KPI Cards (added Room / Block awareness)
        JPanel kpiGrid = new JPanel(new GridLayout(1, 5, 12, 0));
        kpiGrid.setOpaque(false);
        kpiGrid.add(createKpiCard("Tổng tài khoản", totalUsersVal, UiTheme.accent(), VectorIcons.Type.USERS));
        kpiGrid.add(createKpiCard("Đang Online", onlineUsersVal, UiTheme.online(), VectorIcons.Type.SIGNAL));
        kpiGrid.add(createKpiCard("Phòng Chat", totalGroupsVal, UiTheme.purple(), VectorIcons.Type.GROUP));
        kpiGrid.add(createKpiCard("Lượt chặn", totalBlocksVal, UiTheme.danger(), VectorIcons.Type.BLOCK));
        kpiGrid.add(createKpiCard("Phiên hoạt động", totalConnVal, UiTheme.warning(), VectorIcons.Type.BENCHMARK));

        JPanel headerWrapper = new JPanel(new BorderLayout(0, 14));
        headerWrapper.setOpaque(false);
        headerWrapper.add(topBar, BorderLayout.NORTH);
        headerWrapper.add(kpiGrid, BorderLayout.CENTER);
        rootPanel.add(headerWrapper, BorderLayout.NORTH);

        // Center Tabs + Collapsible Activity Log Console
        // Tab 1: Online Users flat modern table
        JPanel onlineCard = new JPanel(new BorderLayout(0, 10)) {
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
        onlineCard.setOpaque(false);
        onlineCard.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

        JPanel toolbar = new JPanel(new BorderLayout(10, 0));
        toolbar.setOpaque(false);
        searchField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Tìm theo username, tên hiển thị hoặc IP...");
        searchField.setPreferredSize(new Dimension(280, 34));
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                applyFilter();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                applyFilter();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                applyFilter();
            }
        });
        toolbar.add(searchField, BorderLayout.WEST);
        lastSyncLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        toolbar.add(lastSyncLabel, BorderLayout.EAST);

        configureOnlineTableRenderers();
        onlineCard.add(toolbar, BorderLayout.NORTH);
        onlineCard.add(new JScrollPane(onlineTable), BorderLayout.CENTER);
        tabs.addTab("Người dùng Online", onlineCard);

        // Tab 2: Groups & All Users
        JTable groupsTable = new JTable(groupsTableModel);
        groupsTable.setRowHeight(38);
        groupsTable.setShowGrid(false);
        groupsTable.setFillsViewportHeight(true);
        groupsTable.setDefaultRenderer(Object.class, new ZebraTextRenderer());

        JList<String> registeredList = new JList<>(registeredUsersModel);
        JPanel regPanel = new JPanel(new BorderLayout(0, 6));
        regPanel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        regPanel.setOpaque(false);
        JLabel regTitle = new JLabel("Tài khoản đã đăng ký");
        regTitle.setFont(new Font("Segoe UI", Font.BOLD, 13));
        regPanel.add(regTitle, BorderLayout.NORTH);
        regPanel.add(new JScrollPane(registeredList), BorderLayout.CENTER);

        JSplitPane groupsSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(groupsTable), regPanel);
        groupsSplit.setResizeWeight(0.75);
        groupsSplit.setOpaque(false);
        tabs.addTab("Nhóm & Danh sách Tài khoản", groupsSplit);

        // Tab 3: Support 2-way Chat Admin <-> Client
        JPanel supportTabPanel = buildSupportChatTabPanel();
        tabs.addTab("Hỗ trợ / Tin nhắn", supportTabPanel);
        tabs.setTabComponentAt(2, buildSupportTabHeader());
        tabs.addChangeListener(e -> {
            if (tabs.getSelectedIndex() == 2 && selectedSupportUser != null) {
                markSupportConversationRead(selectedSupportUser);
                refreshSupportThreadList();
                renderSelectedSupportConversation();
            }
        });

        // Bottom Console Activity Log
        JPanel consolePanel = buildConsoleLogPanel();

        mainVerticalSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, tabs, consolePanel);
        mainVerticalSplit.setResizeWeight(0.74);
        mainVerticalSplit.setOpaque(false);
        mainVerticalSplit.setBorder(BorderFactory.createEmptyBorder());
        rootPanel.add(mainVerticalSplit, BorderLayout.CENTER);

        setContentPane(rootPanel);
    }

    private JPanel buildConsoleLogPanel() {
        JPanel wrapper = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(UiTheme.consoleBg());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                g2.setColor(UiTheme.consoleBorder());
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
                g2.dispose();
            }
        };
        wrapper.setOpaque(false);
        wrapper.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));

        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        JLabel consoleTitle = new JLabel("NHẬT KÝ SỰ KIỆN QUẢN TRỊ (LIVE CONSOLE)");
        consoleTitle.setFont(new Font("Consolas", Font.BOLD, 11));
        consoleTitle.setForeground(new Color(0x38BDF8));
        header.add(consoleTitle, BorderLayout.WEST);

        toggleLogBtn.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        toggleLogBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        toggleLogBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 999; margin: 2,10,2,10");
        toggleLogBtn.addActionListener(e -> toggleLogConsole());
        header.add(toggleLogBtn, BorderLayout.EAST);
        wrapper.add(header, BorderLayout.NORTH);

        activityLogArea.setEditable(false);
        activityLogArea.setOpaque(false);
        activityLogArea.setFont(new Font("Consolas", Font.PLAIN, 12));
        activityLogArea.setForeground(new Color(0xE2E8F0));
        activityLogArea.setBorder(BorderFactory.createEmptyBorder(6, 2, 2, 2));

        logBodyPanel = new JPanel(new BorderLayout());
        logBodyPanel.setOpaque(false);
        JScrollPane logScroll = new JScrollPane(activityLogArea);
        logScroll.setOpaque(false);
        logScroll.getViewport().setOpaque(false);
        logBodyPanel.add(logScroll, BorderLayout.CENTER);
        wrapper.add(logBodyPanel, BorderLayout.CENTER);
        return wrapper;
    }

    private void toggleLogConsole() {
        logExpanded = !logExpanded;
        logBodyPanel.setVisible(logExpanded);
        toggleLogBtn.setText(logExpanded ? "Thu gọn Log" : "Mở rộng Log");
        if (logExpanded) {
            mainVerticalSplit.setDividerLocation(0.72);
        } else {
            mainVerticalSplit.setDividerLocation(mainVerticalSplit.getHeight() - 46);
        }
        revalidate();
        repaint();
    }

    private JPanel createKpiCard(String title, JLabel valueLabel, Color accentColor, VectorIcons.Type iconType) {
        JPanel card = new JPanel(new BorderLayout(12, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int w = getWidth();
                int h = getHeight();
                g2.setColor(UiTheme.cardBg());
                g2.fillRoundRect(0, 0, w, h, 14, 14);
                g2.setColor(UiTheme.borderHairline());
                g2.drawRoundRect(0, 0, w - 1, h - 1, 14, 14);
                // Left 4px accent bar clipped cleanly
                g2.setColor(accentColor);
                g2.fillRoundRect(0, 8, 5, h - 16, 4, 4);
                g2.dispose();
            }
        };
        card.setOpaque(false);
        card.setBorder(BorderFactory.createEmptyBorder(14, 18, 14, 16));

        JPanel textCol = new JPanel();
        textCol.setOpaque(false);
        textCol.setLayout(new BoxLayout(textCol, BoxLayout.Y_AXIS));

        JLabel titleLbl = new JLabel(title);
        titleLbl.setFont(new Font("Segoe UI", Font.BOLD, 12));
        titleLbl.setForeground(UiTheme.textSecondary());

        valueLabel.setFont(new Font("Segoe UI", Font.BOLD, 28));
        valueLabel.setForeground(UiTheme.textPrimary());

        textCol.add(titleLbl);
        textCol.add(Box.createVerticalStrut(4));
        textCol.add(valueLabel);

        JLabel iconBadge = new JLabel(VectorIcons.get(iconType, 22, accentColor), SwingConstants.CENTER) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(new Color(accentColor.getRed(), accentColor.getGreen(), accentColor.getBlue(), 28));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        iconBadge.setPreferredSize(new Dimension(44, 44));

        JPanel iconWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 8));
        iconWrap.setOpaque(false);
        iconWrap.add(iconBadge);

        card.add(textCol, BorderLayout.CENTER);
        card.add(iconWrap, BorderLayout.EAST);
        return card;
    }

    private void configureOnlineTableRenderers() {
        JTableHeader header = onlineTable.getTableHeader();
        header.setFont(new Font("Segoe UI", Font.BOLD, 12));
        header.setPreferredSize(new Dimension(0, 36));

        ZebraTextRenderer textRenderer = new ZebraTextRenderer();
        for (int i = 0; i <= 4; i++) {
            onlineTable.getColumnModel().getColumn(i).setCellRenderer(textRenderer);
        }
        onlineTable.getColumnModel().getColumn(5).setCellRenderer(new OnlineStatusBadgeRenderer());
        onlineTable.getColumnModel().getColumn(5).setPreferredWidth(100);
        onlineTable.getColumnModel().getColumn(6).setCellRenderer(new KickButtonRenderer());
        onlineTable.getColumnModel().getColumn(6).setCellEditor(new KickButtonEditor());
        onlineTable.getColumnModel().getColumn(6).setPreferredWidth(95);
    }

    private void applyDesignSystemColors() {
        boolean dark = UiTheme.isDarkMode();
        rootPanel.setBackground(UiTheme.chatBg());
        rmiStatusBadge.setBackground(UiTheme.onlineSoft());
        rmiStatusBadge.setForeground(UiTheme.onlineText());
        lastSyncLabel.setForeground(UiTheme.textSecondary());

        announceBtn.setIcon(VectorIcons.getThemed(VectorIcons.Type.MEGAPHONE, 15, UiTheme::accent));
        refreshBtn.setIcon(VectorIcons.getThemed(VectorIcons.Type.REFRESH, 15, UiTheme::textPrimary));
        themeBtn.setText(dark ? "Sáng" : "Tối");
        themeBtn.setIcon(VectorIcons.getThemed(
                dark ? VectorIcons.Type.SUN : VectorIcons.Type.MOON, 15, UiTheme::textPrimary));
        logoutBtn.setIcon(VectorIcons.get(VectorIcons.Type.LOGOUT, 15, UiTheme.danger()));

        onlineTable.setBackground(UiTheme.cardBg());
        onlineTable.setForeground(UiTheme.textPrimary());
        onlineTable.repaint();
        supportUserList.repaint();
        supportMessagesPanel.setBackground(UiTheme.chatBg());
        supportInputField.setForeground(UiTheme.textPrimary());
        supportInputField.setCaretColor(UiTheme.textPrimary());
        supportChatHeaderTitle.setForeground(UiTheme.textPrimary());
        supportChatHeaderSub.setForeground(UiTheme.textSecondary());
        renderSelectedSupportConversation();
        rootPanel.repaint();
    }

    private void applyFilter() {
        String text = searchField.getText().trim();
        if (text.isEmpty()) {
            onlineSorter.setRowFilter(null);
        } else {
            onlineSorter.setRowFilter(RowFilter.regexFilter("(?i)" + java.util.regex.Pattern.quote(text)));
        }
    }

    private void refreshData(boolean userTriggered) {
        if (refreshInFlight) {
            return;
        }
        refreshInFlight = true;

        new SwingWorker<DashboardSnapshot, Void>() {
            @Override
            protected DashboardSnapshot doInBackground() throws Exception {
                AdminStats stats = rmiClient.getStats();
                List<AdminOnlineUser> onlineUsers = rmiClient.getOnlineUsers();
                List<GroupInfo> groups = rmiClient.getGroups();
                List<String> allUsernames = rmiClient.getAllRegisteredUsernames();
                List<AdminChatMessage> adminMsgs = rmiClient.getAdminMessages();
                return new DashboardSnapshot(stats, onlineUsers, groups, allUsernames, adminMsgs);
            }

            @Override
            protected void done() {
                refreshInFlight = false;
                try {
                    DashboardSnapshot snap = get();
                    applySnapshot(snap);
                    if (userTriggered) {
                        appendLog("SYNC", "Làm mới thủ công: " + snap.onlineUsers.size() + " user online, "
                                + snap.groups.size() + " nhóm.");
                    }
                } catch (Exception ex) {
                    rmiStatusBadge.setIcon(VectorIcons.get(VectorIcons.Type.DOT_OFFLINE, 10, UiTheme.danger()));
                    rmiStatusBadge.setText("RMI Lỗi kết nối");
                    rmiStatusBadge.setBackground(UiTheme.dangerSoft());
                    rmiStatusBadge.setForeground(UiTheme.dangerText());
                    lastSyncLabel.setText("Lỗi đồng bộ RMI: " + ex.getMessage());
                    if (userTriggered) {
                        appendLog("ERROR", "Lỗi đồng bộ RMI: " + ex.getMessage());
                    }
                }
            }
        }.execute();
    }

    private void applySnapshot(DashboardSnapshot snap) {
        AdminStats stats = snap.stats;
        totalUsersVal.setText(String.valueOf(stats.getTotalUsers()));
        onlineUsersVal.setText(String.valueOf(stats.getOnlineUsers()));
        totalGroupsVal.setText(String.valueOf(stats.getTotalRooms()));
        totalBlocksVal.setText(String.valueOf(stats.getTotalBlocks()));
        totalConnVal.setText(String.valueOf(stats.getTotalActiveConnections()));

        rmiStatusBadge.setBackground(UiTheme.onlineSoft());
        rmiStatusBadge.setForeground(UiTheme.onlineText());
        rmiStatusBadge.setIcon(VectorIcons.get(VectorIcons.Type.DOT_ONLINE, 10, UiTheme.online()));
        rmiStatusBadge.setText(String.format("RMI Online • %s • Uptime %ds • Admin: %s",
                stats.getServerLanIp(), stats.getUptimeSeconds(), rmiClient.getAdminUsername()));

        if (onlineTable.isEditing() && onlineTable.getCellEditor() != null) {
            onlineTable.getCellEditor().cancelCellEditing();
        }
        String selectedUsername = getSelectedUsername();
        onlineTableModel.setRowCount(0);
        for (AdminOnlineUser u : snap.onlineUsers) {
            onlineTableModel.addRow(new Object[]{
                    u.getUsername(),
                    u.getDisplayName(),
                    u.getIp(),
                    u.getTcpPort(),
                    u.getUdpPort(),
                    "Online",
                    "Kick"
            });
        }
        if (selectedUsername != null) {
            for (int r = 0; r < onlineTableModel.getRowCount(); r++) {
                if (selectedUsername.equals(onlineTableModel.getValueAt(r, 0))) {
                    int viewRow = onlineTable.convertRowIndexToView(r);
                    if (viewRow >= 0) {
                        onlineTable.setRowSelectionInterval(viewRow, viewRow);
                    }
                    break;
                }
            }
        }

        groupsTableModel.setRowCount(0);
        for (GroupInfo g : snap.groups) {
            groupsTableModel.addRow(new Object[]{
                    g.getGroupId(),
                    g.getGroupName(),
                    g.getOwner(),
                    g.getMembers().size(),
                    String.join(", ", g.getMembers())
            });
        }

        registeredUsersModel.clear();
        for (String name : snap.registeredUsers) {
            registeredUsersModel.addElement(name);
        }

        onlineUsersSet.clear();
        for (AdminOnlineUser u : snap.onlineUsers) {
            if (u.getUsername() != null) {
                onlineUsersSet.put(u.getUsername().toLowerCase(), Boolean.TRUE);
            }
        }
        processPolledAdminMessages(snap.adminMessages);

        lastSyncLabel.setText("Đồng bộ lúc " + timeFormat.format(new Date()));
    }

    private String getSelectedUsername() {
        int viewRow = onlineTable.getSelectedRow();
        if (viewRow < 0) {
            return null;
        }
        int modelRow = onlineTable.convertRowIndexToModel(viewRow);
        return String.valueOf(onlineTableModel.getValueAt(modelRow, 0));
    }

    private void kickUserByUsername(String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        String reason = JOptionPane.showInputDialog(this,
                "Nhập lý do kick tài khoản '" + username + "':",
                "Vi phạm quy định phòng chat");
        if (reason == null) {
            return;
        }

        new SwingWorker<Boolean, Void>() {
            @Override
            protected Boolean doInBackground() throws Exception {
                return rmiClient.kickUser(username, reason);
            }

            @Override
            protected void done() {
                try {
                    if (get()) {
                        appendLog("KICK", "Đã kick @" + username + " (Lý do: " + reason + ")");
                        JOptionPane.showMessageDialog(AdminDashboardFrame.this,
                                "Đã kick người dùng '" + username + "' và hủy session thành công.",
                                "Thành công", JOptionPane.INFORMATION_MESSAGE);
                        refreshData(false);
                    } else {
                        appendLog("WARN", "Không thể kick @" + username + " (user đã offline).");
                        JOptionPane.showMessageDialog(AdminDashboardFrame.this,
                                "Người dùng '" + username + "' hiện không còn online.",
                                "Không thể kick", JOptionPane.WARNING_MESSAGE);
                    }
                } catch (Exception ex) {
                    appendLog("ERROR", "Lỗi RMI khi kick @" + username + ": " + ex.getMessage());
                    JOptionPane.showMessageDialog(AdminDashboardFrame.this,
                            "Lỗi RMI khi kick user: " + ex.getMessage(),
                            "Lỗi", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void openBroadcastAnnouncementDialog() {
        String msg = JOptionPane.showInputDialog(this,
                "Nhập nội dung Thông báo Hệ thống gửi xuống tất cả Client đang online:",
                "Phát Thông báo Toàn Hệ thống",
                JOptionPane.PLAIN_MESSAGE);
        if (msg == null || msg.isBlank()) {
            return;
        }
        final String text = msg.trim();
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                rmiClient.broadcastAnnouncement(text);
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    appendLog("ANNOUNCE", "Đã gửi thông báo hệ thống: " + text);
                    JOptionPane.showMessageDialog(AdminDashboardFrame.this,
                            "Đã phát thông báo xuống tất cả Client online qua RMI -> TCP Push!",
                            "Thành công", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    appendLog("ERROR", "Lỗi gửi thông báo RMI: " + ex.getMessage());
                    JOptionPane.showMessageDialog(AdminDashboardFrame.this,
                            "Không thể gửi thông báo: " + ex.getMessage(),
                            "Lỗi", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void appendLog(String level, String message) {
        String line = String.format("[%s] [%-5s] %s%n", logTimeFormat.format(new Date()), level, message);
        activityLogArea.append(line);
        activityLogArea.setCaretPosition(activityLogArea.getDocument().getLength());
    }

    private void toggleTheme() {
        boolean nextDark = !AdminThemeManager.isDarkMode();
        AdminThemeManager.applyTheme(nextDark);
        config.setProperty("theme", nextDark ? "dark" : "light");
        appendLog("UI", "Chuyển giao diện sang " + (nextDark ? "Dark Mode" : "Light Mode"));
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                ConfigUtil.save(configFile, config, "Hybrid P2P Admin Configuration");
                return null;
            }
        }.execute();
    }

    private void performLogout(boolean exitApp) {
        refreshTimer.stop();
        supportPollTimer.stop();
        UiTheme.removeThemeListener(themeListener);
        new Thread(rmiClient::logout, "admin-logout").start();
        dispose();
        if (exitApp) {
            System.exit(0);
        } else {
            new AdminLoginFrame().setVisible(true);
        }
    }

    private static class ZebraTextRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                      boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
            if (isSelected) {
                setBackground(UiTheme.selectedRowBg());
                setForeground(UiTheme.textPrimary());
            } else {
                setBackground(row % 2 == 0 ? UiTheme.cardBg() : UiTheme.zebraRowBg());
                setForeground(UiTheme.textPrimary());
            }
            return this;
        }
    }

    private static class OnlineStatusBadgeRenderer extends JPanel implements TableCellRenderer {
        private final JLabel pill = new JLabel("Online", VectorIcons.get(VectorIcons.Type.DOT_ONLINE, 9, UiTheme.online()), SwingConstants.CENTER) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(UiTheme.onlineSoft());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 999, 999);
                g2.dispose();
                super.paintComponent(g);
            }
        };

        OnlineStatusBadgeRenderer() {
            setLayout(new FlowLayout(FlowLayout.LEFT, 8, 9));
            pill.setFont(new Font("Segoe UI", Font.BOLD, 11));
            pill.setForeground(UiTheme.onlineText());
            pill.setBorder(BorderFactory.createEmptyBorder(3, 10, 3, 10));
            add(pill);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                      boolean hasFocus, int row, int column) {
            setBackground(isSelected ? UiTheme.selectedRowBg() : (row % 2 == 0 ? UiTheme.cardBg() : UiTheme.zebraRowBg()));
            pill.setForeground(UiTheme.onlineText());
            return this;
        }
    }

    private static JButton createKickPillButton() {
        JButton btn = new JButton("Kick", VectorIcons.get(VectorIcons.Type.KICK, 13, Color.WHITE)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(getModel().isRollover() ? UiTheme.danger().darker() : UiTheme.danger());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 999, 999);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        btn.setFont(new Font("Segoe UI", Font.BOLD, 11));
        btn.setForeground(Color.WHITE);
        btn.setOpaque(false);
        btn.setContentAreaFilled(false);
        btn.setBorderPainted(false);
        btn.setFocusPainted(false);
        btn.setPreferredSize(new Dimension(74, 26));
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return btn;
    }

    private static class KickButtonRenderer extends JPanel implements TableCellRenderer {
        private final JButton btn = createKickPillButton();

        KickButtonRenderer() {
            setLayout(new FlowLayout(FlowLayout.CENTER, 4, 8));
            add(btn);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                      boolean hasFocus, int row, int column) {
            setBackground(isSelected ? UiTheme.selectedRowBg() : (row % 2 == 0 ? UiTheme.cardBg() : UiTheme.zebraRowBg()));
            return this;
        }
    }

    private class KickButtonEditor extends AbstractCellEditor implements TableCellEditor {
        private final JPanel holder = new JPanel(new FlowLayout(FlowLayout.CENTER, 4, 8));
        private final JButton btn = createKickPillButton();
        private String currentUsername;

        KickButtonEditor() {
            holder.add(btn);
            btn.addActionListener(e -> {
                String target = currentUsername;
                fireEditingStopped();
                kickUserByUsername(target);
            });
        }

        @Override
        public Component getTableCellEditorComponent(JTable table, Object value, boolean isSelected, int row, int column) {
            int modelRow = table.convertRowIndexToModel(row);
            currentUsername = String.valueOf(onlineTableModel.getValueAt(modelRow, 0));
            holder.setBackground(UiTheme.selectedRowBg());
            return holder;
        }

        @Override
        public Object getCellEditorValue() {
            return "Kick";
        }
    }

    private static class DashboardSnapshot {
        final AdminStats stats;
        final List<AdminOnlineUser> onlineUsers;
        final List<GroupInfo> groups;
        final List<String> registeredUsers;
        final List<AdminChatMessage> adminMessages;

        DashboardSnapshot(AdminStats stats, List<AdminOnlineUser> onlineUsers,
                          List<GroupInfo> groups, List<String> registeredUsers,
                          List<AdminChatMessage> adminMessages) {
            this.stats = stats;
            this.onlineUsers = onlineUsers;
            this.groups = groups;
            this.registeredUsers = registeredUsers;
            this.adminMessages = adminMessages;
        }
    }

    // --- Tab 3: Support 2-Way Chat Implementation ---

    private JPanel buildSupportTabHeader() {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        p.setOpaque(false);
        JLabel title = new JLabel("Hỗ trợ / Tin nhắn");
        title.setIcon(VectorIcons.getThemed(VectorIcons.Type.CHAT, 14, UiTheme::accent));
        title.setFont(new Font("Segoe UI", Font.BOLD, 12));

        supportTabBadge.setFont(new Font("Segoe UI", Font.BOLD, 10));
        supportTabBadge.setForeground(Color.WHITE);
        supportTabBadge.setOpaque(true);
        supportTabBadge.setBackground(UiTheme.danger());
        supportTabBadge.setBorder(BorderFactory.createEmptyBorder(1, 6, 1, 6));
        supportTabBadge.setVisible(false);

        p.add(title);
        p.add(supportTabBadge);
        return p;
    }

    private JPanel buildSupportChatTabPanel() {
        JPanel card = new JPanel(new BorderLayout()) {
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
        card.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

        // Left: Client conversation threads
        JPanel leftCol = new JPanel(new BorderLayout(0, 8));
        leftCol.setOpaque(false);
        leftCol.setPreferredSize(new Dimension(280, 0));
        JLabel leftTitle = new JLabel("DANH SÁCH HỖ TRỢ CLIENT");
        leftTitle.setFont(new Font("Segoe UI", Font.BOLD, 11));
        leftTitle.setForeground(UiTheme.textSecondary());
        leftCol.add(leftTitle, BorderLayout.NORTH);

        supportUserList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        supportUserList.setFixedCellHeight(62);
        supportUserList.setOpaque(false);
        supportUserList.setCellRenderer(new SupportThreadRenderer());
        supportUserList.addListSelectionListener(e -> {
            if (isUpdatingSupportList || e.getValueIsAdjusting()) {
                return;
            }
            SupportThread sel = supportUserList.getSelectedValue();
            if (sel != null) {
                selectedSupportUser = sel.username;
                markSupportConversationRead(sel.username);
                refreshSupportThreadList();
                renderSelectedSupportConversation();
            }
        });
        JScrollPane leftScroll = new JScrollPane(supportUserList);
        leftScroll.setBorder(BorderFactory.createLineBorder(UiTheme.borderHairline(), 1));
        leftCol.add(leftScroll, BorderLayout.CENTER);

        // Right: Active support conversation
        JPanel rightCol = new JPanel(new BorderLayout(0, 8));
        rightCol.setOpaque(false);

        JPanel chatHead = new JPanel(new BorderLayout());
        chatHead.setOpaque(false);
        chatHead.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UiTheme.borderHairline()),
                BorderFactory.createEmptyBorder(6, 12, 8, 12)
        ));
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        supportChatHeaderTitle.setFont(new Font("Segoe UI", Font.BOLD, 14));
        supportChatHeaderSub.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        titles.add(supportChatHeaderTitle);
        titles.add(supportChatHeaderSub);
        chatHead.add(titles, BorderLayout.WEST);
        rightCol.add(chatHead, BorderLayout.NORTH);

        supportMessagesPanel.setLayout(new BoxLayout(supportMessagesPanel, BoxLayout.Y_AXIS));
        supportMessagesPanel.setBackground(UiTheme.chatBg());
        supportScrollPane.getVerticalScrollBar().setUnitIncrement(16);
        supportScrollPane.setBorder(BorderFactory.createLineBorder(UiTheme.borderHairline(), 1));
        rightCol.add(supportScrollPane, BorderLayout.CENTER);

        JPanel composer = new JPanel(new BorderLayout(8, 0));
        composer.setOpaque(false);
        supportInputField.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        supportInputField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Nhập phản hồi trực tiếp cho Client...");
        supportInputField.setEnabled(false);
        supportInputField.addActionListener(e -> sendSupportReply());

        supportSendBtn.setIcon(VectorIcons.get(VectorIcons.Type.SEND, 15, Color.WHITE));
        supportSendBtn.setBackground(UiTheme.accent());
        supportSendBtn.setForeground(Color.WHITE);
        supportSendBtn.setEnabled(false);
        supportSendBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        supportSendBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 10; font: bold 12 \"Segoe UI\"; margin: 7,14,7,14");
        supportSendBtn.addActionListener(e -> sendSupportReply());

        composer.add(supportInputField, BorderLayout.CENTER);
        composer.add(supportSendBtn, BorderLayout.EAST);
        rightCol.add(composer, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftCol, rightCol);
        split.setResizeWeight(0.28);
        split.setOpaque(false);
        split.setBorder(BorderFactory.createEmptyBorder());
        card.add(split, BorderLayout.CENTER);
        return card;
    }

    private void pollAdminMessagesAsync() {
        if (supportSyncInFlight) {
            return;
        }
        supportSyncInFlight = true;
        new SwingWorker<List<AdminChatMessage>, Void>() {
            @Override
            protected List<AdminChatMessage> doInBackground() throws Exception {
                return rmiClient.getAdminMessages();
            }

            @Override
            protected void done() {
                supportSyncInFlight = false;
                try {
                    processPolledAdminMessages(get());
                } catch (Exception ignored) {
                }
            }
        }.execute();
    }

    private void processPolledAdminMessages(List<AdminChatMessage> latest) {
        if (latest == null) {
            return;
        }
        boolean hasNewIncoming = false;
        boolean anyChanged = latest.size() != cachedAdminMessages.size();
        for (AdminChatMessage m : latest) {
            if (m.getId() != null && seenSupportMsgIds.add(m.getId())) {
                anyChanged = true;
                if (!m.isFromAdmin()) {
                    hasNewIncoming = true;
                    String snippet = m.getContent().length() > 60 ? m.getContent().substring(0, 57) + "..." : m.getContent();
                    appendLog("SUPPORT", "Tin nhắn từ @" + m.getSender() + ": " + snippet);
                }
            }
        }
        if (!anyChanged && !latest.isEmpty()) {
            refreshSupportUnreadBadgeOnly();
            return;
        }
        cachedAdminMessages.clear();
        cachedAdminMessages.addAll(latest);

        if (tabs.getSelectedIndex() == 2 && selectedSupportUser != null) {
            markSupportConversationRead(selectedSupportUser);
        }
        refreshSupportThreadList();
        if (hasNewIncoming || tabs.getSelectedIndex() == 2) {
            renderSelectedSupportConversation();
        }
    }

    private void markSupportConversationRead(String username) {
        if (username == null) {
            return;
        }
        long maxTs = System.currentTimeMillis();
        for (AdminChatMessage m : cachedAdminMessages) {
            String peer = m.isFromAdmin() ? m.getReceiver() : m.getSender();
            if (username.equalsIgnoreCase(peer)) {
                maxTs = Math.max(maxTs, m.getTimestamp());
            }
        }
        lastReadTsByUser.put(username.toLowerCase(), maxTs);
        refreshSupportUnreadBadgeOnly();
    }

    private void refreshSupportThreadList() {
        java.util.Map<String, SupportThread> threads = new java.util.LinkedHashMap<>();
        for (String onlineUser : onlineUsersSet.keySet()) {
            threads.put(onlineUser.toLowerCase(), new SupportThread(onlineUser, "", 0L, 0, true));
        }
        for (AdminChatMessage m : cachedAdminMessages) {
            String user = m.isFromAdmin() ? m.getReceiver() : m.getSender();
            if (user == null || user.isBlank()) {
                continue;
            }
            String key = user.toLowerCase();
            boolean online = Boolean.TRUE.equals(onlineUsersSet.get(key));
            SupportThread existing = threads.computeIfAbsent(key, k -> new SupportThread(user, "", 0L, 0, online));
            existing.online = online;
            if (m.getTimestamp() >= existing.lastTimestamp) {
                existing.lastTimestamp = m.getTimestamp();
                existing.lastPreview = (m.isFromAdmin() ? "Admin: " : "") + m.getContent();
            }
            long readTs = lastReadTsByUser.getOrDefault(key, 0L);
            if (!m.isFromAdmin() && m.getTimestamp() > readTs) {
                existing.unreadCount++;
            }
        }

        java.util.List<SupportThread> sorted = new java.util.ArrayList<>(threads.values());
        sorted.sort((a, b) -> {
            int cmpUnread = Integer.compare(b.unreadCount > 0 ? 1 : 0, a.unreadCount > 0 ? 1 : 0);
            if (cmpUnread != 0) {
                return cmpUnread;
            }
            int cmpTs = Long.compare(b.lastTimestamp, a.lastTimestamp);
            if (cmpTs != 0) {
                return cmpTs;
            }
            return a.username.compareToIgnoreCase(b.username);
        });

        isUpdatingSupportList = true;
        try {
            supportListModel.clear();
            int selIdx = -1;
            for (int i = 0; i < sorted.size(); i++) {
                SupportThread st = sorted.get(i);
                supportListModel.addElement(st);
                if (selectedSupportUser != null && st.username.equalsIgnoreCase(selectedSupportUser)) {
                    selIdx = i;
                }
            }
            if (selIdx >= 0) {
                supportUserList.setSelectedIndex(selIdx);
            }
        } finally {
            isUpdatingSupportList = false;
        }
        refreshSupportUnreadBadgeOnly();
    }

    private void refreshSupportUnreadBadgeOnly() {
        int totalUnread = 0;
        for (AdminChatMessage m : cachedAdminMessages) {
            if (!m.isFromAdmin() && m.getSender() != null) {
                long readTs = lastReadTsByUser.getOrDefault(m.getSender().toLowerCase(), 0L);
                if (m.getTimestamp() > readTs) {
                    totalUnread++;
                }
            }
        }
        supportTabBadge.setText(totalUnread > 99 ? "99+" : String.valueOf(totalUnread));
        supportTabBadge.setVisible(totalUnread > 0);
    }

    private void renderSelectedSupportConversation() {
        supportMessagesPanel.removeAll();
        if (selectedSupportUser == null || selectedSupportUser.isBlank()) {
            supportChatHeaderTitle.setText("Chọn người dùng để hỗ trợ");
            supportChatHeaderSub.setText("Chọn một Client bên trái để xem lịch sử & nhắn tin 2 chiều");
            supportInputField.setEnabled(false);
            supportSendBtn.setEnabled(false);
        } else {
            boolean online = Boolean.TRUE.equals(onlineUsersSet.get(selectedSupportUser.toLowerCase()));
            supportChatHeaderTitle.setText("@" + selectedSupportUser);
            supportChatHeaderSub.setIcon(VectorIcons.get(online ? VectorIcons.Type.DOT_ONLINE : VectorIcons.Type.DOT_OFFLINE,
                    9, online ? UiTheme.online() : UiTheme.textSecondary()));
            supportChatHeaderSub.setText(online ? "Đang online • Nhận tin tức thì qua TCP Server" : "Đang offline • Lưu hàng đợi DB JSON");
            supportInputField.setEnabled(true);
            supportSendBtn.setEnabled(true);

            for (AdminChatMessage m : cachedAdminMessages) {
                String peer = m.isFromAdmin() ? m.getReceiver() : m.getSender();
                if (selectedSupportUser.equalsIgnoreCase(peer)) {
                    supportMessagesPanel.add(createAdminBubbleRow(m));
                }
            }
        }
        supportMessagesPanel.add(Box.createVerticalGlue());
        supportMessagesPanel.revalidate();
        supportMessagesPanel.repaint();
        javax.swing.SwingUtilities.invokeLater(() -> {
            javax.swing.JScrollBar bar = supportScrollPane.getVerticalScrollBar();
            bar.setValue(bar.getMaximum());
        });
    }

    private JPanel createAdminBubbleRow(AdminChatMessage m) {
        boolean outgoing = m.isFromAdmin();
        JPanel row = new JPanel(new FlowLayout(outgoing ? FlowLayout.RIGHT : FlowLayout.LEFT, 12, 4));
        row.setOpaque(false);

        JPanel bubble = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(outgoing ? UiTheme.accent() : UiTheme.cardBg());
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
                if (!outgoing) {
                    g2.setColor(UiTheme.borderHairline());
                    g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
                }
                g2.dispose();
            }
        };
        bubble.setOpaque(false);
        bubble.setLayout(new BoxLayout(bubble, BoxLayout.Y_AXIS));
        bubble.setBorder(BorderFactory.createEmptyBorder(8, 12, 6, 12));

        JTextArea ta = new JTextArea(m.getContent());
        ta.setEditable(false);
        ta.setOpaque(false);
        ta.setLineWrap(true);
        ta.setWrapStyleWord(true);
        ta.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        ta.setForeground(outgoing ? Color.WHITE : UiTheme.textPrimary());
        int textW = Math.min(420, Math.max(120, m.getContent().length() * 7 + 16));
        ta.setSize(new Dimension(textW, Short.MAX_VALUE));
        Dimension pref = ta.getPreferredSize();
        ta.setPreferredSize(new Dimension(textW, pref.height));

        JLabel timeLbl = new JLabel(logTimeFormat.format(new Date(m.getTimestamp())));
        timeLbl.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        timeLbl.setForeground(outgoing ? new Color(219, 234, 254) : UiTheme.textSecondary());

        bubble.add(ta);
        bubble.add(Box.createVerticalStrut(3));
        bubble.add(timeLbl);
        row.add(bubble);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, bubble.getPreferredSize().height + 12));
        return row;
    }

    private void sendSupportReply() {
        String target = selectedSupportUser;
        String text = supportInputField.getText().trim();
        if (target == null || target.isBlank() || text.isEmpty()) {
            return;
        }
        supportInputField.setText("");
        supportSendBtn.setEnabled(false);
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                rmiClient.sendDirectMessageToUser(target, text);
                return null;
            }

            @Override
            protected void done() {
                supportSendBtn.setEnabled(true);
                try {
                    get();
                    appendLog("SUPPORT", "Admin -> @" + target + ": " + text);
                    pollAdminMessagesAsync();
                } catch (Exception ex) {
                    appendLog("ERROR", "Lỗi gửi phản hồi tới @" + target + ": " + ex.getMessage());
                    JOptionPane.showMessageDialog(AdminDashboardFrame.this,
                            "Không thể gửi tin nhắn tới @" + target + ": " + ex.getMessage(),
                            "Lỗi", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private static class SupportThread {
        final String username;
        String lastPreview;
        long lastTimestamp;
        int unreadCount;
        boolean online;

        SupportThread(String username, String lastPreview, long lastTimestamp, int unreadCount, boolean online) {
            this.username = username;
            this.lastPreview = lastPreview;
            this.lastTimestamp = lastTimestamp;
            this.unreadCount = unreadCount;
            this.online = online;
        }
    }

    private class SupportThreadRenderer implements javax.swing.ListCellRenderer<SupportThread> {
        @Override
        public Component getListCellRendererComponent(JList<? extends SupportThread> list, SupportThread st,
                                                      int index, boolean isSelected, boolean cellHasFocus) {
            JPanel row = new JPanel(new BorderLayout(8, 0)) {
                @Override
                protected void paintComponent(Graphics g) {
                    if (isSelected) {
                        Graphics2D g2 = (Graphics2D) g.create();
                        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        g2.setColor(UiTheme.selectedRowBg());
                        g2.fillRoundRect(2, 2, getWidth() - 4, getHeight() - 4, 10, 10);
                        g2.dispose();
                    }
                }
            };
            row.setOpaque(false);
            row.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

            JPanel info = new JPanel();
            info.setOpaque(false);
            info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));

            JLabel name = new JLabel("@" + st.username);
            name.setIcon(VectorIcons.get(st.online ? VectorIcons.Type.DOT_ONLINE : VectorIcons.Type.DOT_OFFLINE,
                    9, st.online ? UiTheme.online() : UiTheme.textSecondary()));
            name.setFont(new Font("Segoe UI", Font.BOLD, 13));
            name.setForeground(isSelected ? UiTheme.accent() : UiTheme.textPrimary());

            String prev = (st.lastPreview == null || st.lastPreview.isBlank()) ? "Chưa có tin nhắn" : st.lastPreview;
            if (prev.length() > 34) {
                prev = prev.substring(0, 31) + "...";
            }
            JLabel sub = new JLabel(prev);
            sub.setFont(new Font("Segoe UI", Font.PLAIN, 11));
            sub.setForeground(UiTheme.textSecondary());

            info.add(name);
            info.add(Box.createVerticalStrut(2));
            info.add(sub);
            row.add(info, BorderLayout.CENTER);

            if (st.unreadCount > 0) {
                JLabel badge = new JLabel(String.valueOf(st.unreadCount), SwingConstants.CENTER);
                badge.setOpaque(true);
                badge.setBackground(UiTheme.danger());
                badge.setForeground(Color.WHITE);
                badge.setFont(new Font("Segoe UI", Font.BOLD, 11));
                badge.setBorder(BorderFactory.createEmptyBorder(2, 7, 2, 7));
                JPanel holder = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 10));
                holder.setOpaque(false);
                holder.add(badge);
                row.add(holder, BorderLayout.EAST);
            }
            return row;
        }
    }
}
