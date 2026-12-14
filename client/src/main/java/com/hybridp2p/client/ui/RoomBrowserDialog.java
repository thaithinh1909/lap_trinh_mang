package com.hybridp2p.client.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.hybridp2p.client.net.ServerControlClient;
import com.hybridp2p.common.model.GroupInfo;
import com.hybridp2p.common.ui.UiTheme;
import com.hybridp2p.common.ui.VectorIcons;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Dialog showing all available rooms from Server so user can browse, join by ID or row click, or create a room.
 */
public class RoomBrowserDialog extends JDialog {

    private final ServerControlClient serverClient;
    private final String currentUsername;
    private final Consumer<GroupInfo> onRoomJoinedOrSelected;
    private final DefaultTableModel tableModel;
    private final JTable table;
    private final JTextField manualIdField = new JTextField();
    private final List<GroupInfo> loadedGroups = new ArrayList<>();

    public RoomBrowserDialog(Window owner,
                             ServerControlClient serverClient,
                             String currentUsername,
                             Consumer<GroupInfo> onRoomJoinedOrSelected) {
        super(owner, "Vào phòng / Quản lý phòng Chat", ModalityType.APPLICATION_MODAL);
        this.serverClient = serverClient;
        this.currentUsername = currentUsername;
        this.onRoomJoinedOrSelected = onRoomJoinedOrSelected;

        this.tableModel = new DefaultTableModel(
                new String[]{"Mã phòng", "Tên phòng", "Chủ phòng", "Thành viên", "Trạng thái"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        this.table = new JTable(tableModel);
        buildUi();
        loadRoomsAsync();
    }

    private void buildUi() {
        setSize(720, 480);
        setMinimumSize(new Dimension(560, 380));
        setLocationRelativeTo(getOwner());

        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(UiTheme.sidebarBg());
        root.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));

        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));

        JPanel headRow = new JPanel(new BorderLayout());
        headRow.setOpaque(false);
        headRow.setAlignmentX(LEFT_ALIGNMENT);

        JLabel title = new JLabel("Danh sách phòng hiện có trên Server");
        title.setIcon(VectorIcons.get(VectorIcons.Type.DOOR_IN, 18, UiTheme.accent()));
        title.setFont(new Font("Segoe UI", Font.BOLD, 16));
        title.setForeground(UiTheme.textPrimary());
        headRow.add(title, BorderLayout.WEST);

        JButton refreshBtn = new JButton("Làm mới");
        refreshBtn.setIcon(VectorIcons.getThemed(VectorIcons.Type.REFRESH, 14, UiTheme::textPrimary));
        refreshBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 10; margin: 5,10,5,10");
        refreshBtn.addActionListener(e -> loadRoomsAsync());
        headRow.add(refreshBtn, BorderLayout.EAST);
        top.add(headRow);
        top.add(Box.createVerticalStrut(10));

        JPanel manualRow = new JPanel(new BorderLayout(8, 0));
        manualRow.setOpaque(false);
        manualRow.setAlignmentX(LEFT_ALIGNMENT);
        manualIdField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Hoặc nhập trực tiếp Mã phòng (Group ID) để tham gia...");
        manualIdField.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        manualIdField.addActionListener(e -> joinManualOrSelected());

        JButton joinBtn = new JButton("Vào phòng ngay");
        joinBtn.setIcon(VectorIcons.get(VectorIcons.Type.DOOR_IN, 15, java.awt.Color.WHITE));
        joinBtn.setBackground(UiTheme.accent());
        joinBtn.setForeground(java.awt.Color.WHITE);
        joinBtn.setFocusPainted(false);
        joinBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        joinBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 10; font: bold 12 \"Segoe UI\"; margin: 6,14,6,14");
        joinBtn.addActionListener(e -> joinManualOrSelected());

        manualRow.add(manualIdField, BorderLayout.CENTER);
        manualRow.add(joinBtn, BorderLayout.EAST);
        top.add(manualRow);
        root.add(top, BorderLayout.NORTH);

        table.setRowHeight(32);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        table.getTableHeader().setFont(new Font("Segoe UI", Font.BOLD, 12));
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                int row = table.getSelectedRow();
                if (row >= 0 && row < loadedGroups.size()) {
                    manualIdField.setText(loadedGroups.get(row).getGroupId());
                }
            }
        });

        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createLineBorder(UiTheme.borderHairline(), 1));
        root.add(scroll, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        bottom.setOpaque(false);
        JButton closeBtn = new JButton("Đóng");
        closeBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 10; margin: 6,14,6,14");
        closeBtn.addActionListener(e -> dispose());
        bottom.add(closeBtn);
        root.add(bottom, BorderLayout.SOUTH);

        setContentPane(root);
    }

    private void loadRoomsAsync() {
        new SwingWorker<List<GroupInfo>, Void>() {
            @Override
            protected List<GroupInfo> doInBackground() throws Exception {
                return serverClient.getGroups();
            }

            @Override
            protected void done() {
                try {
                    loadedGroups.clear();
                    loadedGroups.addAll(get());
                    tableModel.setRowCount(0);
                    for (GroupInfo g : loadedGroups) {
                        boolean isMember = g.getMembers().stream().anyMatch(m -> m.equalsIgnoreCase(currentUsername));
                        tableModel.addRow(new Object[]{
                                g.getGroupId(),
                                g.getGroupName(),
                                g.getOwner(),
                                g.getMembers().size() + " người",
                                isMember ? "Đã tham gia" : "Chưa tham gia"
                        });
                    }
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(RoomBrowserDialog.this,
                            "Không thể tải danh sách phòng: " + ex.getMessage(),
                            "Lỗi", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void joinManualOrSelected() {
        String id = manualIdField.getText().trim();
        if (id.isEmpty()) {
            int row = table.getSelectedRow();
            if (row >= 0 && row < loadedGroups.size()) {
                id = loadedGroups.get(row).getGroupId();
            }
        }
        if (id.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Vui lòng chọn một phòng hoặc nhập mã phòng.", "Chưa chọn phòng", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        final String targetId = id;
        new SwingWorker<GroupInfo, Void>() {
            @Override
            protected GroupInfo doInBackground() throws Exception {
                return serverClient.joinGroup(targetId);
            }

            @Override
            protected void done() {
                try {
                    GroupInfo joined = get();
                    if (onRoomJoinedOrSelected != null) {
                        onRoomJoinedOrSelected.accept(joined);
                    }
                    dispose();
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(RoomBrowserDialog.this,
                            "Không thể vào phòng '" + targetId + "': " + ex.getMessage(),
                            "Lỗi", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }
}
