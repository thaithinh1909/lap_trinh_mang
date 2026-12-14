package com.hybridp2p.client.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.hybridp2p.client.history.LocalHistoryManager;
import com.hybridp2p.common.model.ChatMessage;
import com.hybridp2p.common.model.GroupInfo;
import com.hybridp2p.common.ui.UiTheme;
import com.hybridp2p.common.ui.VectorIcons;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Dialog to search, export (.txt), and clear local P2P chat history stored in client-data/.
 */
public class HistorySearchDialog extends JDialog {

    private static final SimpleDateFormat TIME_FMT = new SimpleDateFormat("dd/MM HH:mm:ss");

    private final LocalHistoryManager historyManager;
    private final Map<String, GroupInfo> groupsById;
    private final Consumer<String> onConversationCleared;
    private final Map<String, String> displayToKey = new LinkedHashMap<>();

    private final JComboBox<String> conversationCombo = new JComboBox<>();
    private final JTextField keywordField = new JTextField();
    private final DefaultTableModel tableModel;
    private final JLabel statusLabel = new JLabel(" ");

    public HistorySearchDialog(Window owner,
                               LocalHistoryManager historyManager,
                               String activeConversationKey,
                               Map<String, GroupInfo> groupsById,
                               Consumer<String> onConversationCleared) {
        super(owner, "Lịch sử Chat P2P cục bộ", ModalityType.APPLICATION_MODAL);
        this.historyManager = historyManager;
        this.groupsById = groupsById != null ? groupsById : Map.of();
        this.onConversationCleared = onConversationCleared;

        this.tableModel = new DefaultTableModel(new String[]{"Thời gian", "Hội thoại", "Người gửi", "Nội dung"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        buildUi(activeConversationKey);
        performSearch();
    }

    private void buildUi(String activeConversationKey) {
        setSize(820, 540);
        setMinimumSize(new Dimension(660, 420));
        setLocationRelativeTo(getOwner());

        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(UiTheme.sidebarBg());
        root.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));

        JPanel topBar = new JPanel();
        topBar.setOpaque(false);
        topBar.setLayout(new BoxLayout(topBar, BoxLayout.Y_AXIS));

        JLabel title = new JLabel("Tra cứu lịch sử tin nhắn cục bộ");
        title.setIcon(VectorIcons.get(VectorIcons.Type.HISTORY, 18, UiTheme.accent()));
        title.setFont(new Font("Segoe UI", Font.BOLD, 16));
        title.setForeground(UiTheme.textPrimary());
        title.setAlignmentX(LEFT_ALIGNMENT);
        topBar.add(title);
        topBar.add(Box.createVerticalStrut(10));

        JPanel filterRow = new JPanel(new BorderLayout(8, 0));
        filterRow.setOpaque(false);
        filterRow.setAlignmentX(LEFT_ALIGNMENT);

        populateConversations(activeConversationKey);
        conversationCombo.setPreferredSize(new Dimension(230, 34));
        conversationCombo.addActionListener(e -> performSearch());

        keywordField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Nhập từ khóa cần tìm trong nội dung, người gửi, tên ảnh...");
        keywordField.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        keywordField.addActionListener(e -> performSearch());

        JButton searchBtn = new JButton("Tìm kiếm");
        searchBtn.setIcon(VectorIcons.get(VectorIcons.Type.SEARCH, 15, java.awt.Color.WHITE));
        searchBtn.setBackground(UiTheme.accent());
        searchBtn.setForeground(java.awt.Color.WHITE);
        searchBtn.setFocusPainted(false);
        searchBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        searchBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 10; font: bold 12 \"Segoe UI\"; margin: 6,14,6,14");
        searchBtn.addActionListener(e -> performSearch());

        filterRow.add(conversationCombo, BorderLayout.WEST);
        filterRow.add(keywordField, BorderLayout.CENTER);
        filterRow.add(searchBtn, BorderLayout.EAST);
        topBar.add(filterRow);
        root.add(topBar, BorderLayout.NORTH);

        JTable table = new JTable(tableModel);
        table.setRowHeight(30);
        table.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        table.getTableHeader().setFont(new Font("Segoe UI", Font.BOLD, 12));
        table.getColumnModel().getColumn(0).setPreferredWidth(115);
        table.getColumnModel().getColumn(1).setPreferredWidth(155);
        table.getColumnModel().getColumn(2).setPreferredWidth(120);
        table.getColumnModel().getColumn(3).setPreferredWidth(360);

        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createLineBorder(UiTheme.borderHairline(), 1));
        root.add(scroll, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout(8, 0));
        footer.setOpaque(false);

        statusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        statusLabel.setForeground(UiTheme.textSecondary());
        footer.add(statusLabel, BorderLayout.WEST);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btns.setOpaque(false);

        JButton exportBtn = new JButton("Xuất lịch sử (.txt)");
        exportBtn.setIcon(VectorIcons.getThemed(VectorIcons.Type.FILE, 15, UiTheme::accent));
        exportBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        exportBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 10; font: bold 12 \"Segoe UI\"; margin: 6,12,6,12");
        exportBtn.addActionListener(e -> exportHistory());

        JButton clearBtn = new JButton("Xóa lịch sử hội thoại này");
        clearBtn.setIcon(VectorIcons.get(VectorIcons.Type.TRASH, 15, UiTheme.danger()));
        clearBtn.setForeground(UiTheme.danger());
        clearBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        clearBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 10; font: bold 12 \"Segoe UI\"; margin: 6,12,6,12");
        clearBtn.addActionListener(e -> clearSelectedConversation());

        JButton closeBtn = new JButton("Đóng");
        closeBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 10; margin: 6,14,6,14");
        closeBtn.addActionListener(e -> dispose());

        btns.add(clearBtn);
        btns.add(exportBtn);
        btns.add(closeBtn);
        footer.add(btns, BorderLayout.EAST);

        root.add(footer, BorderLayout.SOUTH);
        setContentPane(root);
    }

    private void populateConversations(String activeConversationKey) {
        displayToKey.clear();
        DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
        String allLabel = "Tất cả hội thoại";
        displayToKey.put(allLabel, "");
        model.addElement(allLabel);

        String preselectLabel = allLabel;
        if (activeConversationKey != null && !activeConversationKey.isBlank()) {
            String lbl = formatConvLabel(activeConversationKey);
            displayToKey.put(lbl, activeConversationKey.toLowerCase());
            model.addElement(lbl);
            preselectLabel = lbl;
        }
        for (String key : historyManager.getConversationKeys()) {
            String lbl = formatConvLabel(key);
            if (!displayToKey.containsValue(key.toLowerCase())) {
                displayToKey.put(lbl, key.toLowerCase());
                model.addElement(lbl);
            }
        }
        conversationCombo.setModel(model);
        conversationCombo.setSelectedItem(preselectLabel);
    }

    private String formatConvLabel(String key) {
        if (LocalHistoryManager.PUBLIC_CHANNEL_KEY.equalsIgnoreCase(key)) {
            return "Kênh Chat Chung (Tất cả)";
        }
        if ("admin:__SUPPORT__".equalsIgnoreCase(key)) {
            return "Hỗ trợ Admin";
        }
        if (key.toLowerCase().startsWith("group:")) {
            String gid = key.substring(6);
            GroupInfo g = groupsById.get(gid);
            return "Phòng: " + (g != null ? g.getGroupName() : gid);
        }
        if (key.toLowerCase().startsWith("peer:")) {
            return "Peer @" + key.substring(5);
        }
        return key;
    }

    private String getSelectedKeyOrEmpty() {
        Object sel = conversationCombo.getSelectedItem();
        if (sel == null) {
            return "";
        }
        return displayToKey.getOrDefault(sel.toString(), "");
    }

    private void performSearch() {
        String key = getSelectedKeyOrEmpty();
        String kw = keywordField.getText();
        new SwingWorker<List<LocalHistoryManager.HistorySearchHit>, Void>() {
            @Override
            protected List<LocalHistoryManager.HistorySearchHit> doInBackground() {
                return historyManager.search(key.isEmpty() ? null : key, kw);
            }

            @Override
            protected void done() {
                try {
                    List<LocalHistoryManager.HistorySearchHit> hits = get();
                    tableModel.setRowCount(0);
                    for (LocalHistoryManager.HistorySearchHit hit : hits) {
                        ChatMessage m = hit.getMessage();
                        String time = TIME_FMT.format(new Date(m.getTimestamp()));
                        String conv = formatConvLabel(hit.getConversationKey());
                        String who = m.getSenderDisplayName() != null ? m.getSenderDisplayName() : m.getSender();
                        String body = buildDisplayBody(m);
                        tableModel.addRow(new Object[]{time, conv, who, body});
                    }
                    statusLabel.setText("Tìm thấy " + hits.size() + " mục.");
                } catch (Exception ex) {
                    statusLabel.setText("Lỗi tìm kiếm: " + ex.getMessage());
                }
            }
        }.execute();
    }

    private String buildDisplayBody(ChatMessage m) {
        StringBuilder sb = new StringBuilder();
        if (m.getImageName() != null && !m.getImageName().isBlank()) {
            sb.append("[Ảnh: ").append(m.getImageName()).append("] ");
        }
        if (m.getReplyPreview() != null && !m.getReplyPreview().isBlank()) {
            sb.append("(Trả lời: ").append(m.getReplyPreview()).append(") ");
        }
        if (m.getContent() != null) {
            sb.append(m.getContent());
        }
        return sb.toString().trim();
    }

    private void exportHistory() {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File("p2p-history.txt"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File outFile = chooser.getSelectedFile();
        String key = getSelectedKeyOrEmpty();
        String kw = keywordField.getText();
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                historyManager.exportToTextFile(outFile.toPath(), key.isEmpty() ? null : key, kw);
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    JOptionPane.showMessageDialog(HistorySearchDialog.this,
                            "Đã xuất lịch sử ra tệp:\n" + outFile.getAbsolutePath(),
                            "Xuất thành công", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(HistorySearchDialog.this,
                            "Không thể xuất lịch sử: " + ex.getMessage(),
                            "Lỗi", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void clearSelectedConversation() {
        String key = getSelectedKeyOrEmpty();
        if (key.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                    "Vui lòng chọn một cuộc hội thoại cụ thể để xóa lịch sử.",
                    "Chưa chọn hội thoại", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int confirm = JOptionPane.showConfirmDialog(this,
                "Bạn có chắc muốn xóa toàn bộ lịch sử cục bộ của:\n" + formatConvLabel(key) + "?",
                "Xác nhận xóa lịch sử", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (confirm != JOptionPane.YES_OPTION) {
            return;
        }
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                historyManager.clearConversation(key);
                return null;
            }

            @Override
            protected void done() {
                if (onConversationCleared != null) {
                    onConversationCleared.accept(key);
                }
                SwingUtilities.invokeLater(() -> performSearch());
            }
        }.execute();
    }
}
