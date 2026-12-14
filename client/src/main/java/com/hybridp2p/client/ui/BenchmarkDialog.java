package com.hybridp2p.client.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.hybridp2p.client.net.ClientUdpService;
import com.hybridp2p.client.net.PeerNetworkManager;
import com.hybridp2p.client.net.ServerControlClient;
import com.hybridp2p.common.model.PeerInfo;
import com.hybridp2p.common.ui.UiTheme;
import com.hybridp2p.common.ui.VectorIcons;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Interactive Benchmark dialog measuring real P2P TCP vs UDP latency/jitter/loss,
 * P2P binary framing throughput (MB/s), live Graphics2D bar charts, and Markdown/TXT/CSV export.
 */
public class BenchmarkDialog extends JDialog {

    private final PeerNetworkManager peerNetwork;
    private final ClientUdpService udpService;
    private final ServerControlClient serverClient;

    private final JComboBox<PeerInfo> peerCombo = new JComboBox<>();
    private final JComboBox<String> sizeCombo = new JComboBox<>(new String[]{"1 MB", "5 MB", "10 MB"});
    private final JComboBox<Integer> pingCountCombo = new JComboBox<>(new Integer[]{30, 50, 100});
    private final JButton runBtn = new JButton("Chạy Benchmark");
    private final JButton copyMdBtn = new JButton("Copy Markdown");
    private final JButton exportTxtBtn = new JButton("Xuất .txt");
    private final JButton exportCsvBtn = new JButton("Xuất .csv");
    private final JProgressBar progressBar = new JProgressBar(0, 100);
    private final JLabel statusLabel = new JLabel("Chọn peer online và bấm Chạy Benchmark để đo thực tế.");

    private final BenchmarkChartPanel chartPanel = new BenchmarkChartPanel();
    private final DefaultTableModel tcpUdpModel;
    private final DefaultTableModel archModel;

    public BenchmarkDialog(JFrame owner, PeerNetworkManager peerNetwork, ClientUdpService udpService,
                           ServerControlClient serverClient, List<PeerInfo> onlinePeers, PeerInfo preselected) {
        super(owner, "Benchmark Thực nghiệm: TCP vs UDP & P2P Lai vs Client-Server", true);
        this.peerNetwork = peerNetwork;
        this.udpService = udpService;
        this.serverClient = serverClient;

        setSize(980, 720);
        setMinimumSize(new Dimension(840, 620));
        setLocationRelativeTo(owner);

        tcpUdpModel = new DefaultTableModel(
                new Object[]{"Tiêu chí đo", "TCP (Peer 0x01/0x02)", "UDP (Peer Dynamic)", "Đánh giá kỹ thuật"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        archModel = new DefaultTableModel(
                new Object[]{"Tiêu chí kiến trúc", "P2P Lai (Direct Peer)", "Client-Server (2-Hop Relay)", "Lợi ích P2P Lai"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        for (PeerInfo p : onlinePeers) {
            if (p.isOnline()) {
                peerCombo.addItem(p);
            }
        }
        if (preselected != null) {
            for (int i = 0; i < peerCombo.getItemCount(); i++) {
                if (peerCombo.getItemAt(i).getUsername().equalsIgnoreCase(preselected.getUsername())) {
                    peerCombo.setSelectedIndex(i);
                    break;
                }
            }
        }
        sizeCombo.setSelectedIndex(1);
        pingCountCombo.setSelectedIndex(1);

        buildUi();
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBackground(UiTheme.chatBg());
        root.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));

        // Top controls card
        JPanel topCard = new JPanel(new BorderLayout(8, 8)) {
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
        topCard.setOpaque(false);
        topCard.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

        JPanel configRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 2));
        configRow.setOpaque(false);
        configRow.add(new JLabel("Peer đích:"));
        peerCombo.setPreferredSize(new Dimension(210, 32));
        configRow.add(peerCombo);
        configRow.add(new JLabel("Dữ liệu TCP:"));
        configRow.add(sizeCombo);
        configRow.add(new JLabel("Số gói Ping:"));
        configRow.add(pingCountCombo);

        runBtn.setIcon(VectorIcons.get(VectorIcons.Type.BENCHMARK, 16, Color.WHITE));
        runBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        runBtn.putClientProperty(FlatClientProperties.STYLE,
                "background: #2563EB; foreground: #FFFFFF; font: bold 13 \"Segoe UI\"; arc: 12");
        runBtn.addActionListener(e -> startBenchmark());
        configRow.add(runBtn);

        topCard.add(configRow, BorderLayout.NORTH);

        JPanel progressRow = new JPanel(new BorderLayout(10, 5));
        progressRow.setOpaque(false);
        progressBar.setStringPainted(true);
        progressBar.setPreferredSize(new Dimension(0, 18));
        statusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        statusLabel.setForeground(UiTheme.textSecondary());
        progressRow.add(progressBar, BorderLayout.NORTH);
        progressRow.add(statusLabel, BorderLayout.SOUTH);
        topCard.add(progressRow, BorderLayout.SOUTH);

        root.add(topCard, BorderLayout.NORTH);

        // Center: Graphics2D Bar Charts + Comparison Tables
        JPanel centerPanel = new JPanel(new BorderLayout(0, 12));
        centerPanel.setOpaque(false);

        chartPanel.setPreferredSize(new Dimension(0, 210));
        centerPanel.add(chartPanel, BorderLayout.NORTH);

        JTable t1 = createStyledTable(tcpUdpModel);
        JPanel p1 = createTableCard("1. Bảng so sánh thực nghiệm TCP vs UDP", t1);

        JTable t2 = createStyledTable(archModel);
        JPanel p2 = createTableCard("2. Bảng so sánh mô hình P2P Lai vs Client-Server", t2);

        JSplitPane tablesSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, p1, p2);
        tablesSplit.setResizeWeight(0.5);
        tablesSplit.setOpaque(false);
        tablesSplit.setBorder(BorderFactory.createEmptyBorder());
        centerPanel.add(tablesSplit, BorderLayout.CENTER);

        root.add(centerPanel, BorderLayout.CENTER);

        // Bottom export actions
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        bottom.setOpaque(false);
        copyMdBtn.addActionListener(e -> copyMarkdown());
        exportTxtBtn.addActionListener(e -> exportReportFile("txt"));
        exportCsvBtn.addActionListener(e -> exportReportFile("csv"));
        JButton closeBtn = new JButton("Đóng");
        closeBtn.addActionListener(e -> dispose());
        bottom.add(copyMdBtn);
        bottom.add(exportTxtBtn);
        bottom.add(exportCsvBtn);
        bottom.add(closeBtn);
        root.add(bottom, BorderLayout.SOUTH);

        setContentPane(root);
    }

    private JTable createStyledTable(DefaultTableModel model) {
        JTable table = new JTable(model);
        table.setRowHeight(30);
        table.setShowGrid(false);
        table.setFillsViewportHeight(true);
        return table;
    }

    private JPanel createTableCard(String title, JTable table) {
        JPanel card = new JPanel(new BorderLayout(0, 6)) {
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
        JLabel lbl = new JLabel(title);
        lbl.setFont(new Font("Segoe UI", Font.BOLD, 13));
        lbl.setForeground(UiTheme.textPrimary());
        card.add(lbl, BorderLayout.NORTH);
        card.add(new JScrollPane(table), BorderLayout.CENTER);
        return card;
    }

    private void startBenchmark() {
        PeerInfo peer = (PeerInfo) peerCombo.getSelectedItem();
        if (peer == null) {
            JOptionPane.showMessageDialog(this, "Cần ít nhất 1 peer khác đang online để chạy Benchmark.",
                    "Không có peer", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int pingCount = (Integer) pingCountCombo.getSelectedItem();
        int mb = switch ((String) sizeCombo.getSelectedItem()) {
            case "1 MB" -> 1;
            case "10 MB" -> 10;
            default -> 5;
        };
        int totalBytes = mb * 1024 * 1024;

        runBtn.setEnabled(false);
        progressBar.setValue(0);
        tcpUdpModel.setRowCount(0);
        archModel.setRowCount(0);
        statusLabel.setForeground(UiTheme.accent());
        statusLabel.setText("Đang đo độ trễ TCP (" + pingCount + " gói)...");

        new SwingWorker<BenchmarkReport, Integer>() {
            private String currentStep = "Đang đo...";

            @Override
            protected BenchmarkReport doInBackground() throws Exception {
                BenchmarkReport rep = new BenchmarkReport();
                rep.peerName = peer.getEffectiveDisplayName() + " (" + peer.getIp() + ")";
                rep.dataSizeMb = mb;
                rep.pingCount = pingCount;

                // 1. TCP Latency
                List<Double> tcpSamples = new ArrayList<>();
                int tcpLoss = 0;
                for (int i = 0; i < pingCount; i++) {
                    try {
                        long nanos = peerNetwork.measureTcpPingNanos(peer, 256);
                        tcpSamples.add(nanos / 1_000_000.0);
                    } catch (Exception ex) {
                        tcpLoss++;
                    }
                    publish((int) ((i + 1) * 25.0 / pingCount));
                }
                rep.tcpStats = LatencyStats.from(tcpSamples, tcpLoss, pingCount);

                // 2. UDP Latency
                currentStep = "Đang đo độ trễ UDP (" + pingCount + " gói)...";
                List<Double> udpSamples = new ArrayList<>();
                int udpLoss = 0;
                int baseSeq = (int) (System.currentTimeMillis() % 100_000) * 1000;
                for (int i = 0; i < pingCount; i++) {
                    try {
                        CompletableFuture<Long> fut = udpService.sendUdpBenchmarkPing(
                                peer.getIp(), peer.getUdpPort(), baseSeq + i, 256);
                        long nanos = fut.get(1000, TimeUnit.MILLISECONDS);
                        udpSamples.add(nanos / 1_000_000.0);
                    } catch (Exception ex) {
                        udpLoss++;
                    }
                    publish(25 + (int) ((i + 1) * 25.0 / pingCount));
                }
                rep.udpStats = LatencyStats.from(udpSamples, udpLoss, pingCount);

                // 3. P2P TCP Binary Throughput
                currentStep = "Đang đo tốc độ truyền " + mb + " MB qua TCP Framing (0x02)...";
                publish(55);
                long throughputNanos = peerNetwork.runTcpThroughputBenchmark(peer, totalBytes);
                double elapsedSec = Math.max(0.0001, throughputNanos / 1_000_000_000.0);
                rep.p2pThroughputMBps = mb / elapsedSec;
                rep.p2pTransferMs = throughputNanos / 1_000_000.0;
                publish(80);

                // 4. Server RTT baseline for Client-Server 2-Hop comparison
                currentStep = "Đang đo độ trễ tới Server (8888) để so sánh mô hình...";
                List<Double> srvSamples = new ArrayList<>();
                for (int i = 0; i < 10; i++) {
                    srvSamples.add(serverClient.measureServerControlRttMs());
                }
                rep.serverRttAvgMs = srvSamples.stream().mapToDouble(Double::doubleValue).average().orElse(1.0);
                publish(100);
                return rep;
            }

            @Override
            protected void process(List<Integer> chunks) {
                if (!chunks.isEmpty()) {
                    progressBar.setValue(chunks.get(chunks.size() - 1));
                    statusLabel.setText(currentStep);
                }
            }

            @Override
            protected void done() {
                runBtn.setEnabled(true);
                try {
                    BenchmarkReport rep = get();
                    populateTables(rep);
                    progressBar.setValue(100);
                    statusLabel.setForeground(UiTheme.online());
                    statusLabel.setText("Hoàn tất benchmark với " + rep.peerName + "!");
                } catch (Exception ex) {
                    statusLabel.setForeground(UiTheme.danger());
                    statusLabel.setText("Lỗi benchmark: " + ex.getMessage());
                    JOptionPane.showMessageDialog(BenchmarkDialog.this,
                            "Không thể hoàn tất benchmark: " + ex.getMessage(),
                            "Lỗi Benchmark", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void populateTables(BenchmarkReport rep) {
        double estimatedTwoHopRttMs = rep.serverRttAvgMs * 2.0;
        double estimatedRelayTimeMs = rep.p2pTransferMs * 2.0 + rep.serverRttAvgMs;
        double estimatedRelayMBps = rep.dataSizeMb / Math.max(0.001, estimatedRelayTimeMs / 1000.0);

        chartPanel.setData(
                rep.tcpStats.avgMs, rep.udpStats.avgMs, estimatedTwoHopRttMs,
                rep.p2pThroughputMBps, estimatedRelayMBps
        );

        tcpUdpModel.setRowCount(0);
        tcpUdpModel.addRow(new Object[]{
                "Độ trễ trung bình (RTT Avg)",
                String.format("%.2f ms", rep.tcpStats.avgMs),
                String.format("%.2f ms", rep.udpStats.avgMs),
                rep.udpStats.avgMs <= rep.tcpStats.avgMs
                        ? "UDP nhẹ hơn do không ACK/retransmit"
                        : "Tương đương trong mạng LAN ổn định"
        });
        tcpUdpModel.addRow(new Object[]{
                "RTT Min / Max",
                String.format("%.2f / %.2f ms", rep.tcpStats.minMs, rep.tcpStats.maxMs),
                String.format("%.2f / %.2f ms", rep.udpStats.minMs, rep.udpStats.maxMs),
                "UDP ít dao động hàng đợi TCP"
        });
        tcpUdpModel.addRow(new Object[]{
                "Jitter trung bình",
                String.format("%.2f ms", rep.tcpStats.jitterMs),
                String.format("%.2f ms", rep.udpStats.jitterMs),
                "Dùng cho điều chỉnh Jitter Buffer 20ms"
        });
        tcpUdpModel.addRow(new Object[]{
                "Tỉ lệ mất gói (" + rep.pingCount + " gói)",
                String.format("%.1f%%", rep.tcpStats.lossPercent),
                String.format("%.1f%%", rep.udpStats.lossPercent),
                "TCP đảm bảo 0% mất; UDP chấp nhận rơi nhẹ"
        });
        tcpUdpModel.addRow(new Object[]{
                "Thông lượng dữ liệu (" + rep.dataSizeMb + " MB)",
                String.format("%.2f MB/s (%.0f ms)", rep.p2pThroughputMBps, rep.p2pTransferMs),
                "Streaming 32 KB/s (PCM 16kHz)",
                "TCP 0x02 hợp file lớn + SHA-256; UDP hợp thoại"
        });

        archModel.setRowCount(0);
        archModel.addRow(new Object[]{
                "Số chặng truyền dữ liệu",
                "1 hop (Peer A -> Peer B trực tiếp)",
                "2 hops (Peer A -> Server -> Peer B)",
                "Giảm 50% độ trễ đường truyền"
        });
        archModel.addRow(new Object[]{
                "Độ trễ tin nhắn (RTT)",
                String.format("%.2f ms (đo trực tiếp P2P)", rep.tcpStats.avgMs),
                String.format("%.2f ms (ước tính 2x RTT Server %.2f ms)", estimatedTwoHopRttMs, rep.serverRttAvgMs),
                "Phản hồi tức thời, không qua hàng đợi Server"
        });
        archModel.addRow(new Object[]{
                "Tốc độ truyền " + rep.dataSizeMb + " MB",
                String.format("%.2f MB/s (%.0f ms)", rep.p2pThroughputMBps, rep.p2pTransferMs),
                String.format("~%.2f MB/s (ước tính relay 2 chặng)", estimatedRelayMBps),
                "Tận dụng tối đa băng thông LAN giữa 2 máy"
        });
        archModel.addRow(new Object[]{
                "Băng thông Server tiêu thụ cho file/thoại",
                "0 MB (Server chỉ giữ JSON điều phối)",
                String.format("%d MB x 2 chiều = %d MB qua Server", rep.dataSizeMb, rep.dataSizeMb * 2),
                "Tiết kiệm ~100% băng thông tải dữ liệu của Server"
        });
        archModel.addRow(new Object[]{
                "Khả năng mở rộng nhóm & bảo mật",
                "Token xác thực qua Server 8888, dữ liệu đi thẳng",
                "Server dễ nghẽn cổ chai khi nhiều user gửi file",
                "Kết hợp quản lý tập trung + hiệu năng P2P"
        });
    }

    private String buildMarkdownReport() {
        StringBuilder sb = new StringBuilder();
        sb.append("### 1. So sánh TCP vs UDP\n");
        appendTableAsMarkdown(sb, tcpUdpModel);
        sb.append("\n### 2. So sánh P2P Lai vs Client-Server\n");
        appendTableAsMarkdown(sb, archModel);
        return sb.toString();
    }

    private void appendTableAsMarkdown(StringBuilder sb, DefaultTableModel model) {
        int cols = model.getColumnCount();
        sb.append("|");
        for (int c = 0; c < cols; c++) {
            sb.append(" ").append(model.getColumnName(c)).append(" |");
        }
        sb.append("\n|");
        for (int c = 0; c < cols; c++) {
            sb.append(" --- |");
        }
        sb.append("\n");
        for (int r = 0; r < model.getRowCount(); r++) {
            sb.append("|");
            for (int c = 0; c < cols; c++) {
                sb.append(" ").append(model.getValueAt(r, c)).append(" |");
            }
            sb.append("\n");
        }
    }

    private void copyMarkdown() {
        if (tcpUdpModel.getRowCount() == 0) {
            JOptionPane.showMessageDialog(this, "Vui lòng chạy Benchmark trước khi sao chép.");
            return;
        }
        String md = buildMarkdownReport();
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(md), null);
        JOptionPane.showMessageDialog(this, "Đã sao chép bảng số liệu Markdown vào Clipboard!");
    }

    private void exportReportFile(String ext) {
        if (tcpUdpModel.getRowCount() == 0) {
            JOptionPane.showMessageDialog(this, "Vui lòng chạy Benchmark trước khi xuất báo cáo.");
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File("benchmark-report." + ext));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File file = chooser.getSelectedFile();
        String content;
        if ("txt".equalsIgnoreCase(ext)) {
            content = buildMarkdownReport();
        } else {
            StringBuilder csv = new StringBuilder();
            csv.append("Bảng 1: So sánh TCP vs UDP\n");
            appendModelCsv(csv, tcpUdpModel);
            csv.append("\nBảng 2: So sánh P2P Lai vs Client-Server\n");
            appendModelCsv(csv, archModel);
            content = csv.toString();
        }

        exportTxtBtn.setEnabled(false);
        exportCsvBtn.setEnabled(false);
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                Files.writeString(file.toPath(), content, StandardCharsets.UTF_8);
                return null;
            }

            @Override
            protected void done() {
                exportTxtBtn.setEnabled(true);
                exportCsvBtn.setEnabled(true);
                try {
                    get();
                    JOptionPane.showMessageDialog(BenchmarkDialog.this,
                            "Đã xuất báo cáo ." + ext + " tại:\n" + file.getAbsolutePath());
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(BenchmarkDialog.this,
                            "Lỗi lưu file: " + ex.getMessage(), "Lỗi", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void appendModelCsv(StringBuilder csv, DefaultTableModel model) {
        int cols = model.getColumnCount();
        for (int c = 0; c < cols; c++) {
            csv.append('"').append(model.getColumnName(c)).append('"');
            if (c < cols - 1) csv.append(',');
        }
        csv.append('\n');
        for (int r = 0; r < model.getRowCount(); r++) {
            for (int c = 0; c < cols; c++) {
                csv.append('"').append(String.valueOf(model.getValueAt(r, c)).replace("\"", "\"\"")).append('"');
                if (c < cols - 1) csv.append(',');
            }
            csv.append('\n');
        }
    }

    private static class BenchmarkChartPanel extends JPanel {
        private double tcpLatencyMs;
        private double udpLatencyMs;
        private double relayLatencyMs;
        private double p2pThroughputMBps;
        private double relayThroughputMBps;
        private boolean hasData = false;

        BenchmarkChartPanel() {
            setLayout(new GridLayout(1, 2, 12, 0));
            setOpaque(false);
            add(new SingleBarChart("Độ trễ trung bình RTT (ms) — Thấp hơn tốt hơn", true));
            add(new SingleBarChart("Thông lượng truyền dữ liệu (MB/s) — Cao hơn tốt hơn", false));
        }

        void setData(double tcpMs, double udpMs, double relayMs, double p2pMBps, double relayMBps) {
            this.tcpLatencyMs = tcpMs;
            this.udpLatencyMs = udpMs;
            this.relayLatencyMs = relayMs;
            this.p2pThroughputMBps = p2pMBps;
            this.relayThroughputMBps = relayMBps;
            this.hasData = true;
            repaint();
        }

        private class SingleBarChart extends JPanel {
            private final String title;
            private final boolean latencyChart;

            SingleBarChart(String title, boolean latencyChart) {
                this.title = title;
                this.latencyChart = latencyChart;
                setOpaque(false);
            }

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

                g2.setFont(new Font("Segoe UI", Font.BOLD, 12));
                g2.setColor(UiTheme.textPrimary());
                g2.drawString(title, 14, 22);

                if (!hasData) {
                    g2.setFont(new Font("Segoe UI", Font.ITALIC, 12));
                    g2.setColor(UiTheme.textSecondary());
                    g2.drawString("Chưa có dữ liệu đo...", 14, h / 2);
                    g2.dispose();
                    return;
                }

                String[] labels;
                double[] values;
                Color[] colors;
                String unit;

                if (latencyChart) {
                    labels = new String[]{"TCP P2P", "UDP P2P", "Relay 2-Hop"};
                    values = new double[]{tcpLatencyMs, udpLatencyMs, relayLatencyMs};
                    colors = new Color[]{UiTheme.accent(), UiTheme.online(), UiTheme.warning()};
                    unit = "ms";
                } else {
                    labels = new String[]{"P2P Lai Direct", "Client-Server (est.)"};
                    values = new double[]{p2pThroughputMBps, relayThroughputMBps};
                    colors = new Color[]{UiTheme.accent(), new Color(0x8B5CF6)};
                    unit = "MB/s";
                }

                double maxVal = 0.001;
                for (double v : values) {
                    maxVal = Math.max(maxVal, v);
                }

                int plotTop = 44;
                int plotBottom = h - 32;
                int plotH = Math.max(40, plotBottom - plotTop);
                int count = values.length;
                int slotW = (w - 40) / count;
                int barW = Math.min(54, Math.max(28, slotW - 28));

                g2.setColor(UiTheme.borderHairline());
                g2.drawLine(20, plotBottom, w - 20, plotBottom);

                FontMetrics fm = g2.getFontMetrics();
                for (int i = 0; i < count; i++) {
                    int cx = 20 + i * slotW + slotW / 2;
                    int x = cx - barW / 2;
                    int barH = Math.max(6, (int) Math.round((values[i] / maxVal) * (plotH - 18)));
                    int y = plotBottom - barH;

                    g2.setColor(colors[i]);
                    g2.fillRoundRect(x, y, barW, barH, 8, 8);

                    String valStr = String.format("%.2f %s", values[i], unit);
                    g2.setFont(new Font("Segoe UI", Font.BOLD, 11));
                    g2.setColor(UiTheme.textPrimary());
                    int vw = g2.getFontMetrics().stringWidth(valStr);
                    g2.drawString(valStr, cx - vw / 2, y - 5);

                    g2.setFont(new Font("Segoe UI", Font.PLAIN, 11));
                    g2.setColor(UiTheme.textSecondary());
                    int lw = fm.stringWidth(labels[i]);
                    g2.drawString(labels[i], cx - lw / 2, plotBottom + 16);
                }

                g2.dispose();
            }
        }
    }

    private static class LatencyStats {
        double minMs;
        double avgMs;
        double maxMs;
        double jitterMs;
        double lossPercent;

        static LatencyStats from(List<Double> samples, int lost, int total) {
            LatencyStats s = new LatencyStats();
            s.lossPercent = total > 0 ? (lost * 100.0) / total : 0.0;
            if (samples.isEmpty()) {
                return s;
            }
            double min = Double.MAX_VALUE;
            double max = 0.0;
            double sum = 0.0;
            double jitterSum = 0.0;
            for (int i = 0; i < samples.size(); i++) {
                double v = samples.get(i);
                min = Math.min(min, v);
                max = Math.max(max, v);
                sum += v;
                if (i > 0) {
                    jitterSum += Math.abs(v - samples.get(i - 1));
                }
            }
            s.minMs = min;
            s.maxMs = max;
            s.avgMs = sum / samples.size();
            s.jitterMs = samples.size() > 1 ? jitterSum / (samples.size() - 1) : 0.0;
            return s;
        }
    }

    private static class BenchmarkReport {
        String peerName;
        int dataSizeMb;
        int pingCount;
        LatencyStats tcpStats;
        LatencyStats udpStats;
        double p2pThroughputMBps;
        double p2pTransferMs;
        double serverRttAvgMs;
    }
}
