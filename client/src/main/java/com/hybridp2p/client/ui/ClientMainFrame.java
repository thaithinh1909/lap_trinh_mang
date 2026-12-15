package com.hybridp2p.client.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.google.gson.reflect.TypeToken;
import com.hybridp2p.client.ClientSessionContext;
import com.hybridp2p.client.file.FileTransferManager;
import com.hybridp2p.client.file.FileTransferManager.TransferRecord;
import com.hybridp2p.client.history.LocalHistoryManager;
import com.hybridp2p.client.net.ClientUdpService;
import com.hybridp2p.client.net.HttpAuthClient;
import com.hybridp2p.client.net.PeerNetworkManager;
import com.hybridp2p.client.net.ServerControlClient;
import com.hybridp2p.client.video.VideoCallManager;
import com.hybridp2p.client.voice.GroupVoiceCallManager;
import com.hybridp2p.client.voice.VoiceCallManager;
import com.hybridp2p.common.model.AdminChatMessage;
import com.hybridp2p.common.model.ChatMessage;
import com.hybridp2p.common.model.GroupInfo;
import com.hybridp2p.common.model.HttpAuthModels.AuthResponse;
import com.hybridp2p.common.model.PeerInfo;
import com.hybridp2p.common.model.TcpPacket;
import com.hybridp2p.common.ui.UiTheme;
import com.hybridp2p.common.ui.VectorIcons;
import com.hybridp2p.common.util.ConfigUtil;
import com.hybridp2p.common.util.GsonUtil;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.imageio.ImageIO;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Modern Telegram/Discord/Zalo-inspired Client Workspace:
 * 1) Left Navigation Rail (64px): Self avatar, Chats, Groups, LAN Radar, Benchmark, Theme, Logout.
 * 2) Sidebar (295px): Pill search bar, Quick Create/Scan, rounded 64px cards with hover/unread badges.
 * 3) Main Chat Canvas + Floating Composer (Attachment, Emoji picker, Send) + Collapsible P2P Inspector (250px).
 */
public class ClientMainFrame extends JFrame {

    private static final java.lang.reflect.Type PEER_LIST_TYPE = new TypeToken<List<PeerInfo>>() {}.getType();
    private static final java.lang.reflect.Type GROUP_LIST_TYPE = new TypeToken<List<GroupInfo>>() {}.getType();

    private static final String[] QUICK_EMOJIS = {
            "\uD83D\uDE00", "\uD83D\uDE02", "\uD83E\uDD23", "\uD83D\uDE0A", "\uD83D\uDE0D", "\uD83D\uDE0E",
            "\uD83E\uDD14", "\uD83D\uDC4D", "\uD83D\uDC4F", "\uD83C\uDF89", "\uD83D\uDD25", "\u2764\uFE0F",
            "\uD83D\uDCAF", "\u2705", "\uD83D\uDE80", "\u26A1", "\uD83D\uDCC1", "\uD83D\uDCDE",
            "\uD83D\uDE4C", "\uD83D\uDE05", "\uD83D\uDE2D", "\uD83D\uDE4F", "\uD83D\uDC40", "\u2728"
    };

    private enum SidebarFilterMode {
        CHATS,
        GROUPS
    }

    private final ClientSessionContext context;
    private final HttpAuthClient httpClient;
    private final ServerControlClient serverClient;
    private final ClientUdpService udpService;
    private final PeerNetworkManager peerNetwork;
    private final FileTransferManager fileTransferManager;
    private final VoiceCallManager voiceCallManager;
    private final VoiceCallDialog voiceCallDialog;
    private final GroupVoiceCallManager groupVoiceCallManager;
    private final GroupVoiceCallDialog groupVoiceCallDialog;
    private final VideoCallManager videoCallManager;
    private final VideoCallDialog videoCallDialog;
    private final LocalHistoryManager historyManager;

    private final ExecutorService backgroundExecutor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "client-ui-worker");
        t.setDaemon(true);
        return t;
    });

    private final Map<String, PeerInfo> serverPeers = new ConcurrentHashMap<>();
    private final Map<String, PeerInfo> lanDiscoveredPeers = new ConcurrentHashMap<>();
    private final Map<String, Long> peerLastSeenMs = new ConcurrentHashMap<>();
    private final Map<String, GroupInfo> groupsById = new LinkedHashMap<>();
    private final Map<String, Integer> unreadCounts = new ConcurrentHashMap<>();
    private final Map<String, List<JComponent>> conversationItems = new LinkedHashMap<>();
    private final Map<String, FileCardPanel> fileCardsById = new ConcurrentHashMap<>();
    private final Map<String, List<TransferRecord>> sessionFilesByConv = new ConcurrentHashMap<>();
    private final Set<String> hydratedConversations = ConcurrentHashMap.newKeySet();
    private final Set<String> renderedMessageIds = ConcurrentHashMap.newKeySet();
    private final Set<String> recordedCompletedFileIds = ConcurrentHashMap.newKeySet();

    public static final String ADMIN_SUPPORT_KEY = "admin:__SUPPORT__";

    private String activeConversationKey;
    private PeerInfo activePeer;
    private GroupInfo activeGroup;
    private boolean publicChannelActive = false;
    private boolean adminSupportActive = false;
    private ChatMessage activeReplyMessage = null;
    private String activeTypingText = null;
    private boolean isUpdatingSelection = false;
    private SidebarFilterMode sidebarMode = SidebarFilterMode.CHATS;
    private boolean inspectorVisible = true;
    private int hoveredFriendIndex = -1;
    private int hoveredGroupIndex = -1;
    private boolean hoveredPublicCard = false;
    private boolean hoveredAdminSupportCard = false;
    private Timer lanDiscoveryTimer;

    // Navigation Rail widgets
    private JPanel navRailPanel;
    private final AvatarPanel selfAvatar = new AvatarPanel(40);
    private JButton railChatsBtn;
    private JButton railGroupsBtn;
    private JButton railRadarBtn;
    private JButton railBenchBtn;
    private JButton railThemeBtn;
    private JButton railLogoutBtn;

    // Sidebar widgets
    private JPanel sidebarPanel;
    private JPanel friendsSectionPanel;
    private JPanel groupsSectionPanel;
    private JSplitPane sidebarListsSplit;
    private JButton quickJoinGroupBtn;
    private JPanel publicChannelCard;
    private AvatarPanel publicChannelAvatar;
    private JLabel publicChannelTitleLabel;
    private JLabel publicChannelSubLabel;
    private JPanel publicUnreadHolder;
    private JPanel adminSupportCard;
    private AvatarPanel adminSupportAvatar;
    private JLabel adminSupportTitleLabel;
    private JLabel adminSupportSubLabel;
    private JPanel adminSupportUnreadHolder;
    private final JLabel sidebarTitleLabel = new JLabel("Tin nhắn P2P");
    private final JTextField searchField = new JTextField();
    private final DefaultListModel<PeerInfo> friendsListModel = new DefaultListModel<>();
    private final JList<PeerInfo> friendsList = new JList<>(friendsListModel);
    private final DefaultListModel<GroupInfo> groupsListModel = new DefaultListModel<>();
    private final JList<GroupInfo> groupsList = new JList<>(groupsListModel);

    // Chat Workspace widgets
    private JPanel chatWorkspacePanel;
    private JPanel chatHeaderPanel;
    private JPanel floatingComposerPanel;
    private JPanel announcementBanner;
    private JLabel announcementLabel;
    private JButton replyAdminBannerBtn;
    private JPanel replyPreviewPanel;
    private JLabel replyPreviewLabel;
    private final AvatarPanel chatAvatar = new AvatarPanel(40);
    private final JLabel chatTitleLabel = new JLabel("Chọn bạn bè hoặc nhóm để trò chuyện");
    private final JLabel chatSubtitleLabel = new JLabel(" ");
    private JButton sendImageHeaderBtn;
    private JButton sendFileHeaderBtn;
    private JButton callHeaderBtn;
    private JButton videoCallHeaderBtn;
    private JButton historyHeaderBtn;
    private JButton blockToggleBtn;
    private JButton groupVoiceHeaderBtn;
    private JButton inspectorToggleBtn;
    private final JButton groupMembershipBtn = new JButton("Tham gia");

    private final JPanel chatStreamPanel = new JPanel();
    private final JScrollPane chatScrollPane = new JScrollPane(chatStreamPanel);
    private JButton attachImageComposerBtn;
    private JButton attachComposerBtn;
    private JButton emojiComposerBtn;
    private final JTextField messageInput = new JTextField();
    private JButton sendMsgBtn;

    // Right Inspector Panel widgets
    private JPanel inspectorPanel;
    private final AvatarPanel inspAvatar = new AvatarPanel(64);
    private final JLabel inspNameLabel = new JLabel("-");
    private final JLabel inspSubLabel = new JLabel("-");
    private final JLabel inspStatusPill = new JLabel("Chưa chọn");
    private final JLabel inspIpValue = new JLabel("-");
    private final JLabel inspTcpValue = new JLabel("-");
    private final JLabel inspUdpValue = new JLabel("-");
    private final JLabel inspHandshakeValue = new JLabel("-");
    private final JPanel inspFilesListPanel = new JPanel();

    private final Timer typingClearTimer;
    private final Timer typingPulseTimer;
    private int typingPulseStep = 0;
    private long lastTypingSentMs = 0L;
    private volatile boolean closing = false;
    private final UiTheme.ThemeListener themeListener = dark -> applyDesignSystemColors();

    public ClientMainFrame(ClientSessionContext context,
                           HttpAuthClient httpClient,
                           ServerControlClient serverClient,
                           ClientUdpService udpService,
                           PeerNetworkManager peerNetwork,
                           TcpPacket registerResponse) {
        this.context = context;
        this.httpClient = httpClient;
        this.serverClient = serverClient;
        this.udpService = udpService;
        this.peerNetwork = peerNetwork;
        this.fileTransferManager = new FileTransferManager(context, peerNetwork);
        this.voiceCallManager = new VoiceCallManager(peerNetwork, udpService);
        this.voiceCallDialog = new VoiceCallDialog(this, voiceCallManager);
        this.groupVoiceCallManager = new GroupVoiceCallManager(context, serverClient, udpService);
        this.groupVoiceCallDialog = new GroupVoiceCallDialog(this, groupVoiceCallManager);
        this.videoCallManager = new VideoCallManager(context, peerNetwork, udpService);
        this.videoCallDialog = new VideoCallDialog(this, videoCallManager);
        LocalHistoryManager createdHistory;
        try {
            createdHistory = new LocalHistoryManager(context.getHistoryDir(), context.getUsername());
        } catch (Exception ex) {
            try {
                createdHistory = new LocalHistoryManager(
                        Path.of(System.getProperty("java.io.tmpdir"), "hybridp2p-history"),
                        context.getUsername());
            } catch (Exception fatal) {
                throw new IllegalStateException("Cannot initialize local history", fatal);
            }
        }
        this.historyManager = createdHistory;

        this.typingClearTimer = new Timer(2600, e -> clearActiveTyping());
        this.typingClearTimer.setRepeats(false);
        this.typingPulseTimer = new Timer(420, e -> animateTypingSubtitle());

        setTitle("Hybrid P2P Messenger - " + context.getDisplayName() + " (@" + context.getUsername() + ")");
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setSize(1280, 780);
        setMinimumSize(new Dimension(1020, 640));
        setLocationRelativeTo(null);

        UiTheme.addThemeListener(themeListener);
        wireCallbacks();
        buildUi();
        applyDesignSystemColors();
        seedInitialData(registerResponse);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                performLogout(true);
            }
        });
    }

    private void wireCallbacks() {
        serverClient.setOnOnlineListUpdate(users -> SwingUtilities.invokeLater(() -> updateServerPeers(users)));

        serverClient.setOnGroupListUpdate(groups -> SwingUtilities.invokeLater(() -> updateGroupsList(groups)));

        serverClient.setOnForceKick(reason -> SwingUtilities.invokeLater(() -> {
            if (closing) {
                return;
            }
            closing = true;
            backgroundExecutor.submit(this::shutdownServicesOnly);
            JOptionPane.showMessageDialog(this,
                    "Phiên đăng nhập đã bị Admin ngắt kết nối:\n" + reason,
                    "Bị ngắt kết nối", JOptionPane.WARNING_MESSAGE);
            returnToLogin();
        }));

        serverClient.setOnPeerKicked((kickedUser, reason) -> SwingUtilities.invokeLater(() -> {
            backgroundExecutor.submit(() -> peerNetwork.closePeerConnections(kickedUser));
            fileTransferManager.handlePeerDisconnectedOrKicked(kickedUser);
            voiceCallManager.handlePeerDisconnected(kickedUser);
            videoCallManager.handlePeerDisconnected(kickedUser);
            appendSystemNotice("peer:" + kickedUser,
                    "Người dùng @" + kickedUser + " đã bị Admin ngắt kết nối khỏi hệ thống.");
        }));

        serverClient.setOnConnectionLost(reason -> SwingUtilities.invokeLater(() -> {
            if (closing) {
                return;
            }
            long now = System.currentTimeMillis();
            for (Map.Entry<String, PeerInfo> entry : serverPeers.entrySet()) {
                PeerInfo peer = entry.getValue();
                peer.setLanDiscovered(true);
                lanDiscoveredPeers.put(entry.getKey(), peer);
                peerLastSeenMs.put(entry.getKey(), now);
            }
            serverPeers.clear();
            refreshSidebarLists();
            updateActiveHeaderSubtitle();
            refreshInspector();
            String conversationKey = activeConversationKey != null
                    ? activeConversationKey
                    : LocalHistoryManager.PUBLIC_CHANNEL_KEY;
            appendSystemNotice(conversationKey,
                    reason + " Tiếp tục hoạt động P2P trong mạng LAN.");

            if (lanDiscoveryTimer == null) {
                lanDiscoveryTimer = new Timer(3000, e -> {
                    udpService.sendLanDiscoveryBroadcast();
                    long currentTime = System.currentTimeMillis();
                    boolean removedAny = lanDiscoveredPeers.entrySet().removeIf(entry -> {
                        Long lastSeen = peerLastSeenMs.get(entry.getKey());
                        if (lastSeen == null || currentTime - lastSeen > 10_000) {
                            peerLastSeenMs.remove(entry.getKey());
                            PeerInfo peer = peerNetwork.getKnownPeer(entry.getValue().getUsername());
                            if (peer != null) {
                                peer.setOnline(false);
                            }
                            return true;
                        }
                        return false;
                    });
                    if (removedAny) {
                        refreshSidebarLists();
                    }
                });
                lanDiscoveryTimer.setInitialDelay(0);
            }
            if (!lanDiscoveryTimer.isRunning()) {
                lanDiscoveryTimer.start();
            }
        }));

        serverClient.setOnBlockListUpdate((byUser, blocked) -> SwingUtilities.invokeLater(() -> {
            if (blocked) {
                backgroundExecutor.submit(() -> peerNetwork.closePeerConnections(byUser));
            }
            if (activePeer != null && activePeer.getUsername().equalsIgnoreCase(byUser)) {
                updateBlockedControlsState();
                updateActiveHeaderSubtitle();
            }
            appendSystemNotice("peer:" + byUser,
                    blocked
                            ? "@" + byUser + " đã chặn kết nối P2P với bạn."
                            : "@" + byUser + " đã bỏ chặn bạn.");
        }));

        serverClient.setOnAdminAnnouncement((message, timestamp) -> SwingUtilities.invokeLater(() -> showAdminAnnouncement(message)));

        serverClient.setOnAdminDirectMessage(admMsg -> SwingUtilities.invokeLater(() -> {
            if (admMsg == null || admMsg.getContent() == null) {
                return;
            }
            if (admMsg.getId() != null && !renderedMessageIds.add(admMsg.getId())) {
                return;
            }
            ChatMessage chatMsg = new ChatMessage();
            chatMsg.setMessageId(admMsg.getId() != null ? admMsg.getId() : UUID.randomUUID().toString());
            chatMsg.setSender("admin");
            chatMsg.setSenderDisplayName("Administrator");
            chatMsg.setSenderAvatarColor("#4F46E5");
            chatMsg.setTarget(context.getUsername());
            chatMsg.setContent(admMsg.getContent());
            chatMsg.setTimestamp(admMsg.getTimestamp() > 0 ? admMsg.getTimestamp() : System.currentTimeMillis());
            chatMsg.setOutgoing(false);

            historyManager.appendMessage(ADMIN_SUPPORT_KEY, chatMsg);
            ensureHistoryHydratedAsync(ADMIN_SUPPORT_KEY, false);
            int vw = chatScrollPane.getViewport().getWidth();
            appendConversationComponent(ADMIN_SUPPORT_KEY, new ChatBubblePanel(chatMsg, false, vw, this::startReplyToMessage));
            if (!ADMIN_SUPPORT_KEY.equalsIgnoreCase(activeConversationKey)) {
                unreadCounts.merge(ADMIN_SUPPORT_KEY.toLowerCase(), 1, Integer::sum);
                refreshPinnedCardsBadges();
            }
        }));

        serverClient.setOnGroupVoiceUpdate((groupId, participants) ->
                SwingUtilities.invokeLater(() -> groupVoiceCallManager.handleGroupVoiceParticipantsPush(groupId, participants)));

        udpService.setOnLanPeerDiscovered(peer -> SwingUtilities.invokeLater(() -> {
            String usernameKey = peer.getUsername().toLowerCase();
            lanDiscoveredPeers.put(usernameKey, peer);
            peerLastSeenMs.put(usernameKey, System.currentTimeMillis());
            peerNetwork.updateKnownPeer(peer);
            refreshSidebarLists();
        }));

        udpService.setOnLanPeerOffline(username -> SwingUtilities.invokeLater(() -> {
            String usernameKey = username.toLowerCase();
            lanDiscoveredPeers.remove(usernameKey);
            serverPeers.remove(usernameKey);
            peerLastSeenMs.remove(usernameKey);
            PeerInfo peer = peerNetwork.getKnownPeer(username);
            if (peer != null) {
                peer.setOnline(false);
            }
            peerNetwork.closePeerConnections(username);
            refreshSidebarLists();
        }));

        udpService.setOnTypingReceived((senderUsername, groupId, typing) -> SwingUtilities.invokeLater(() -> {
            String targetKey = (groupId != null && !groupId.isBlank())
                    ? "group:" + groupId
                    : "peer:" + senderUsername;
            if (targetKey.equalsIgnoreCase(activeConversationKey)) {
                if (typing) {
                    PeerInfo p = peerNetwork.getKnownPeer(senderUsername);
                    String name = p != null ? p.getEffectiveDisplayName() : senderUsername;
                    activeTypingText = name + " đang gõ";
                    typingPulseStep = 0;
                    if (!typingPulseTimer.isRunning()) {
                        typingPulseTimer.start();
                    }
                    animateTypingSubtitle();
                    typingClearTimer.restart();
                } else {
                    clearActiveTyping();
                }
            }
        }));

        udpService.setOnVoicePacketReceived((seq, ts, pcm, addr, port) -> {
            if (videoCallManager.isInCall()) {
                videoCallManager.handleIncomingVoicePacket(seq, ts, pcm, addr, port);
            } else {
                voiceCallManager.handleIncomingVoicePacket(seq, ts, pcm, addr, port);
            }
        });
        udpService.setOnGroupVoicePacketReceived(groupVoiceCallManager::handleIncomingGroupVoicePacket);
        udpService.setOnVideoFragmentReceived(videoCallManager::handleIncomingVideoFragment);

        peerNetwork.setOnChatReceived(msg -> SwingUtilities.invokeLater(() -> {
            if (context.isBlockedEitherWayLocal(msg.getSender())) {
                return;
            }
            String key;
            if (msg.isPublicChannel()) {
                key = LocalHistoryManager.PUBLIC_CHANNEL_KEY;
            } else if (msg.getGroupId() != null && !msg.getGroupId().isBlank()) {
                key = "group:" + msg.getGroupId();
            } else {
                key = "peer:" + msg.getSender();
            }
            if (msg.getMessageId() != null && !renderedMessageIds.add(msg.getMessageId())) {
                return;
            }
            historyManager.appendMessage(key, msg);
            boolean isGroupOrPublic = msg.isPublicChannel() || (msg.getGroupId() != null && !msg.getGroupId().isBlank());
            int viewportWidth = chatScrollPane.getViewport().getWidth();
            ensureHistoryHydratedAsync(key, isGroupOrPublic);
            appendConversationComponent(key, new ChatBubblePanel(msg, isGroupOrPublic, viewportWidth, this::startReplyToMessage));
            if (!key.equalsIgnoreCase(activeConversationKey)) {
                unreadCounts.merge(key.toLowerCase(), 1, Integer::sum);
                friendsList.repaint();
                groupsList.repaint();
                refreshPinnedCardsBadges();
            } else {
                clearActiveTyping();
            }
        }));

        peerNetwork.setOnFileControl(fileTransferManager::handleControlPacket);
        peerNetwork.setFileDataStreamHandler(fileTransferManager::handleIncomingFileStream);
        peerNetwork.setOnCallSignal(voiceCallManager::handleCallSignal);
        peerNetwork.setOnVideoCallSignal(videoCallManager::handleCallSignal);

        fileTransferManager.setOnTransferCreated(record -> SwingUtilities.invokeLater(() -> {
            FileCardPanel card = new FileCardPanel(record, fileTransferManager);
            fileCardsById.put(record.getFileId(), card);
            String key = record.getConversationKey();
            sessionFilesByConv.computeIfAbsent(key.toLowerCase(), k -> new ArrayList<>()).add(record);
            ensureHistoryHydratedAsync(key, key.toLowerCase().startsWith("group:"));
            appendConversationComponent(key, card);
            historyManager.recordSystemOrFileSummary(
                    key,
                    record.isOutgoing() ? context.getUsername() : record.getPeerUsername(),
                    (record.isOutgoing() ? "[Gửi File] " : "[Nhận File] ")
                            + record.getFileName() + " (" + FileTransferManager.formatSize(record.getFileSize()) + ")",
                    System.currentTimeMillis()
            );
            if (!key.equalsIgnoreCase(activeConversationKey)) {
                unreadCounts.merge(key.toLowerCase(), 1, Integer::sum);
                friendsList.repaint();
                groupsList.repaint();
            } else {
                refreshInspectorFiles();
            }
        }));

        fileTransferManager.setOnTransferUpdated(record -> SwingUtilities.invokeLater(() -> {
            FileCardPanel card = fileCardsById.get(record.getFileId());
            if (card != null) {
                card.refresh();
            }
            if (record.getStatus() == FileTransferManager.Status.COMPLETED_VERIFIED
                    && recordedCompletedFileIds.add(record.getFileId())) {
                historyManager.recordSystemOrFileSummary(
                        record.getConversationKey(),
                        record.isOutgoing() ? context.getUsername() : record.getPeerUsername(),
                        "[File hoàn tất SHA-256 Verified] " + record.getFileName(),
                        System.currentTimeMillis()
                );
            }
            if (record.getConversationKey().equalsIgnoreCase(activeConversationKey)) {
                refreshInspectorFiles();
            }
        }));

        voiceCallManager.setUiCallback(new VoiceCallManager.CallUiCallback() {
            @Override
            public void onOutgoingCallStarted(PeerInfo peer, String callId) {
                SwingUtilities.invokeLater(() -> voiceCallDialog.showOutgoingRinging(peer));
            }

            @Override
            public void onIncomingCall(PeerInfo caller, String callId) {
                SwingUtilities.invokeLater(() -> voiceCallDialog.showIncomingRinging(caller));
            }

            @Override
            public void onCallConnected(PeerInfo peer, String callId) {
                SwingUtilities.invokeLater(() -> voiceCallDialog.showConnected(peer));
            }

            @Override
            public void onCallEnded(PeerInfo peer, String callId, String reason, long durationSeconds) {
                SwingUtilities.invokeLater(() -> {
                    voiceCallDialog.closeDialog();
                    String summary = durationSeconds > 0
                            ? String.format("Cuộc gọi thoại kết thúc (%02d:%02d) • %s", durationSeconds / 60, durationSeconds % 60, reason)
                            : "Cuộc gọi thoại • " + reason;
                    appendSystemNotice("peer:" + peer.getUsername(), summary);
                });
            }

            @Override
            public void onAudioWarning(String warning) {
                SwingUtilities.invokeLater(() -> voiceCallDialog.showAudioWarning(warning));
            }
        });

        groupVoiceCallManager.setUiCallback(new GroupVoiceCallManager.GroupVoiceUiCallback() {
            @Override
            public void onGroupCallStarted(GroupInfo group, List<PeerInfo> participants) {
                SwingUtilities.invokeLater(() -> groupVoiceCallDialog.showGroupCall(group, participants));
            }

            @Override
            public void onParticipantsUpdated(String groupId, List<PeerInfo> participants) {
                SwingUtilities.invokeLater(() -> groupVoiceCallDialog.updateParticipantsList(participants));
            }

            @Override
            public void onGroupCallEnded(String groupId, String reason) {
                SwingUtilities.invokeLater(() -> {
                    groupVoiceCallDialog.closeDialog();
                    String convKey = "group:" + groupId;
                    appendSystemNotice(convKey, "Gọi thoại nhóm • " + reason);
                    historyManager.recordSystemOrFileSummary(convKey, context.getUsername(),
                            "[Gọi nhóm] " + reason, System.currentTimeMillis());
                });
            }

            @Override
            public void onAudioWarning(String warning) {
                SwingUtilities.invokeLater(() -> groupVoiceCallDialog.showAudioWarning(warning));
            }
        });

        videoCallManager.setUiCallback(new VideoCallManager.VideoCallUiCallback() {
            @Override
            public void onOutgoingVideoCallStarted(PeerInfo peer, String callId) {
                SwingUtilities.invokeLater(() -> videoCallDialog.showOutgoingRinging(peer));
            }

            @Override
            public void onIncomingVideoCall(PeerInfo caller, String callId) {
                SwingUtilities.invokeLater(() -> videoCallDialog.showIncomingRinging(caller));
            }

            @Override
            public void onVideoCallConnected(PeerInfo peer, String callId, VideoCallManager.VideoSourceMode activeSource) {
                SwingUtilities.invokeLater(() -> videoCallDialog.showConnected(peer, activeSource));
            }

            @Override
            public void onLocalFrameCaptured(BufferedImage localFrame, VideoCallManager.VideoSourceMode sourceMode, boolean cameraEnabled) {
                SwingUtilities.invokeLater(() -> videoCallDialog.updateLocalFrame(localFrame));
            }

            @Override
            public void onRemoteFrameReceived(BufferedImage remoteFrame, int fps, long latencyMs) {
                SwingUtilities.invokeLater(() -> videoCallDialog.updateRemoteFrame(remoteFrame, fps, latencyMs));
            }

            @Override
            public void onSourceModeChanged(VideoCallManager.VideoSourceMode sourceMode, String note) {
                SwingUtilities.invokeLater(() -> videoCallDialog.updateSourceText(sourceMode, note));
            }

            @Override
            public void onVideoCallEnded(PeerInfo peer, String callId, String reason, long durationSeconds) {
                SwingUtilities.invokeLater(() -> {
                    videoCallDialog.closeDialog();
                    if (peer != null) {
                        String summary = durationSeconds > 0
                                ? String.format("Cuộc gọi Video kết thúc (%02d:%02d) • %s", durationSeconds / 60, durationSeconds % 60, reason)
                                : "Cuộc gọi Video • " + reason;
                        String convKey = "peer:" + peer.getUsername();
                        appendSystemNotice(convKey, summary);
                        historyManager.recordSystemOrFileSummary(convKey, context.getUsername(),
                                "[Video Call] " + summary, System.currentTimeMillis());
                    }
                });
            }

            @Override
            public void onCallWarning(String warning) {
                SwingUtilities.invokeLater(() -> videoCallDialog.showWarning(warning));
            }

            @Override
            public void onLatencyUpdated(int fps, long latencyMs) {
                SwingUtilities.invokeLater(() -> videoCallDialog.updateLatencyHud(fps, latencyMs));
            }
        });
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout());

        // 1. Left Navigation Rail (64px)
        navRailPanel = buildNavigationRail();
        root.add(navRailPanel, BorderLayout.WEST);

        // 2. Center 3-column workspace: Sidebar | Chat Canvas | Collapsible Inspector
        sidebarPanel = buildSidebarPanel();
        chatWorkspacePanel = buildChatWorkspacePanel();
        inspectorPanel = buildInspectorPanel();

        JPanel rightArea = new JPanel(new BorderLayout());
        rightArea.add(chatWorkspacePanel, BorderLayout.CENTER);
        rightArea.add(inspectorPanel, BorderLayout.EAST);

        JSplitPane mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sidebarPanel, rightArea);
        mainSplit.setDividerLocation(300);
        mainSplit.setBorder(BorderFactory.createEmptyBorder());
        root.add(mainSplit, BorderLayout.CENTER);

        setContentPane(root);
    }

    private JPanel buildNavigationRail() {
        JPanel rail = new JPanel();
        rail.setPreferredSize(new Dimension(64, 0));
        rail.setLayout(new BoxLayout(rail, BoxLayout.Y_AXIS));
        rail.setBorder(BorderFactory.createEmptyBorder(14, 10, 14, 10));

        selfAvatar.configure(context.getDisplayName(), context.getAvatarColor(), true, true);
        selfAvatar.setRingColor(UiTheme.railBg());
        selfAvatar.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        selfAvatar.setToolTipText(context.getDisplayName() + " (@" + context.getUsername() + ") — Bấm để sửa hồ sơ");
        selfAvatar.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                openEditProfileDialog();
            }
        });
        JPanel avatarWrap = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        avatarWrap.setOpaque(false);
        avatarWrap.setMaximumSize(new Dimension(64, 46));
        avatarWrap.add(selfAvatar);

        railChatsBtn = createRailButton(VectorIcons.Type.CHAT, "Tin nhắn (1-1 & Tất cả)");
        railGroupsBtn = createRailButton(VectorIcons.Type.GROUP, "Nhóm Chat");
        railRadarBtn = createRailButton(VectorIcons.Type.RADAR, "Quét LAN (UDP 9998)");
        railBenchBtn = createRailButton(VectorIcons.Type.BENCHMARK, "Benchmark TCP / UDP");

        railThemeBtn = createRailButton(VectorIcons.Type.MOON, "Chuyển Light / Dark Mode");
        railLogoutBtn = createRailButton(VectorIcons.Type.LOGOUT, "Đăng xuất");

        railChatsBtn.addActionListener(e -> switchSidebarMode(SidebarFilterMode.CHATS));
        railGroupsBtn.addActionListener(e -> switchSidebarMode(SidebarFilterMode.GROUPS));
        railRadarBtn.addActionListener(e -> triggerLanScan());
        railBenchBtn.addActionListener(e -> openBenchmarkDialog());
        railThemeBtn.addActionListener(e -> toggleTheme());
        railLogoutBtn.addActionListener(e -> performLogout(false));

        rail.add(avatarWrap);
        rail.add(Box.createVerticalStrut(18));
        rail.add(wrapCenter(railChatsBtn));
        rail.add(Box.createVerticalStrut(10));
        rail.add(wrapCenter(railGroupsBtn));
        rail.add(Box.createVerticalStrut(10));
        rail.add(wrapCenter(railRadarBtn));
        rail.add(Box.createVerticalStrut(10));
        rail.add(wrapCenter(railBenchBtn));
        rail.add(Box.createVerticalGlue());
        rail.add(wrapCenter(railThemeBtn));
        rail.add(Box.createVerticalStrut(10));
        rail.add(wrapCenter(railLogoutBtn));

        return rail;
    }

    private JButton createRailButton(VectorIcons.Type iconType, String tooltip) {
        JButton btn = new JButton() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                boolean active = Boolean.TRUE.equals(getClientProperty("rail.active"));
                boolean hover = Boolean.TRUE.equals(getClientProperty("rail.hover"));
                if (active) {
                    g2.setColor(UiTheme.railActiveBg());
                    g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                } else if (hover) {
                    g2.setColor(UiTheme.railHoverBg());
                    g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                }
                g2.dispose();
                super.paintComponent(g);
            }
        };
        btn.setPreferredSize(new Dimension(44, 44));
        btn.setMinimumSize(new Dimension(44, 44));
        btn.setMaximumSize(new Dimension(44, 44));
        btn.setOpaque(false);
        btn.setContentAreaFilled(false);
        btn.setBorderPainted(false);
        btn.setFocusPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setToolTipText(tooltip);
        btn.putClientProperty("rail.iconType", iconType);
        btn.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                btn.putClientProperty("rail.hover", Boolean.TRUE);
                btn.repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                btn.putClientProperty("rail.hover", Boolean.FALSE);
                btn.repaint();
            }
        });
        return btn;
    }

    private JPanel wrapCenter(JComponent comp) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        p.setOpaque(false);
        p.setMaximumSize(new Dimension(64, 46));
        p.add(comp);
        return p;
    }

    private JPanel buildSidebarPanel() {
        JPanel sidebar = new JPanel(new BorderLayout(0, 10));
        sidebar.setPreferredSize(new Dimension(295, 0));
        sidebar.setMinimumSize(new Dimension(270, 0));
        sidebar.setBorder(BorderFactory.createEmptyBorder(14, 12, 12, 12));

        // Top section: Title + Create/Scan icon buttons + Pill Search bar
        JPanel top = new JPanel(new BorderLayout(0, 10));
        top.setOpaque(false);

        JPanel titleRow = new JPanel(new BorderLayout(8, 0));
        titleRow.setOpaque(false);
        sidebarTitleLabel.setFont(new Font("Segoe UI", Font.BOLD, 17));
        titleRow.add(sidebarTitleLabel, BorderLayout.WEST);

        JPanel actionPills = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        actionPills.setOpaque(false);

        JButton quickScanBtn = createHeaderCircleButton(VectorIcons.Type.RADAR, "Quét LAN (UDP 9998)", 32);
        quickScanBtn.addActionListener(e -> triggerLanScan());

        quickJoinGroupBtn = createHeaderCircleButton(VectorIcons.Type.DOOR_IN, "Vào phòng / Danh sách phòng", 32);
        quickJoinGroupBtn.addActionListener(e -> openRoomBrowserDialog());

        JButton quickCreateGroupBtn = createHeaderCircleButton(VectorIcons.Type.PLUS, "Tạo phòng / nhóm mới", 32);
        quickCreateGroupBtn.addActionListener(e -> openCreateGroupDialog());

        actionPills.add(quickScanBtn);
        actionPills.add(quickJoinGroupBtn);
        actionPills.add(quickCreateGroupBtn);
        titleRow.add(actionPills, BorderLayout.EAST);
        top.add(titleRow, BorderLayout.NORTH);

        // Pill search box with magnifying glass icon
        JPanel searchWrap = new JPanel(new BorderLayout(8, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(UiTheme.inputBg());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 999, 999);
                g2.setColor(UiTheme.borderHairline());
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 999, 999);
                g2.dispose();
            }
        };
        searchWrap.setOpaque(false);
        searchWrap.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
        searchWrap.setPreferredSize(new Dimension(0, 38));

        JLabel searchIcon = new JLabel(VectorIcons.getThemed(VectorIcons.Type.SEARCH, 15, UiTheme::textSecondary));
        searchField.setOpaque(false);
        searchField.setBorder(BorderFactory.createEmptyBorder());
        searchField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Tìm bạn bè, nhóm...");
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                refreshSidebarLists();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                refreshSidebarLists();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                refreshSidebarLists();
            }
        });
        searchWrap.add(searchIcon, BorderLayout.WEST);
        searchWrap.add(searchField, BorderLayout.CENTER);
        top.add(searchWrap, BorderLayout.SOUTH);

        sidebar.add(top, BorderLayout.NORTH);

        // Friends list with hover tracking & guarded selection
        friendsList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        friendsList.setFixedCellHeight(68);
        friendsList.setOpaque(false);
        friendsList.setCellRenderer(new FriendCellRenderer());
        friendsList.addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int idx = friendsList.locationToIndex(e.getPoint());
                if (idx >= 0 && !friendsList.getCellBounds(idx, idx).contains(e.getPoint())) {
                    idx = -1;
                }
                if (hoveredFriendIndex != idx) {
                    hoveredFriendIndex = idx;
                    friendsList.repaint();
                }
            }
        });
        friendsList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseExited(MouseEvent e) {
                if (hoveredFriendIndex != -1) {
                    hoveredFriendIndex = -1;
                    friendsList.repaint();
                }
            }
        });
        friendsList.addListSelectionListener(e -> {
            if (isUpdatingSelection || e.getValueIsAdjusting()) {
                return;
            }
            PeerInfo selected = friendsList.getSelectedValue();
            if (selected == null) {
                return;
            }
            isUpdatingSelection = true;
            try {
                groupsList.clearSelection();
            } finally {
                isUpdatingSelection = false;
            }
            selectPeerConversation(selected);
        });

        // Groups list with hover tracking & guarded selection
        groupsList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        groupsList.setFixedCellHeight(68);
        groupsList.setOpaque(false);
        groupsList.setCellRenderer(new GroupCellRenderer());
        groupsList.addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int idx = groupsList.locationToIndex(e.getPoint());
                if (idx >= 0 && !groupsList.getCellBounds(idx, idx).contains(e.getPoint())) {
                    idx = -1;
                }
                if (hoveredGroupIndex != idx) {
                    hoveredGroupIndex = idx;
                    groupsList.repaint();
                }
            }
        });
        groupsList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseExited(MouseEvent e) {
                if (hoveredGroupIndex != -1) {
                    hoveredGroupIndex = -1;
                    groupsList.repaint();
                }
            }
        });
        groupsList.addListSelectionListener(e -> {
            if (isUpdatingSelection || e.getValueIsAdjusting()) {
                return;
            }
            GroupInfo selected = groupsList.getSelectedValue();
            if (selected == null) {
                return;
            }
            isUpdatingSelection = true;
            try {
                friendsList.clearSelection();
            } finally {
                isUpdatingSelection = false;
            }
            selectGroupConversation(selected);
        });

        friendsSectionPanel = new JPanel(new BorderLayout(0, 6));
        friendsSectionPanel.setOpaque(false);
        JLabel fTitle = new JLabel("BẠN BÈ ONLINE");
        fTitle.setFont(new Font("Segoe UI", Font.BOLD, 11));
        fTitle.setForeground(UiTheme.textSecondary());
        friendsSectionPanel.add(fTitle, BorderLayout.NORTH);
        JScrollPane fScroll = new JScrollPane(friendsList);
        fScroll.setOpaque(false);
        fScroll.getViewport().setOpaque(false);
        friendsSectionPanel.add(fScroll, BorderLayout.CENTER);

        groupsSectionPanel = new JPanel(new BorderLayout(0, 6));
        groupsSectionPanel.setOpaque(false);
        JLabel gTitle = new JLabel("NHÓM CHAT");
        gTitle.setFont(new Font("Segoe UI", Font.BOLD, 11));
        gTitle.setForeground(UiTheme.textSecondary());
        groupsSectionPanel.add(gTitle, BorderLayout.NORTH);
        JScrollPane gScroll = new JScrollPane(groupsList);
        gScroll.setOpaque(false);
        gScroll.getViewport().setOpaque(false);
        groupsSectionPanel.add(gScroll, BorderLayout.CENTER);

        sidebarListsSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, friendsSectionPanel, groupsSectionPanel);
        sidebarListsSplit.setResizeWeight(0.58);
        sidebarListsSplit.setOpaque(false);
        sidebarListsSplit.setBorder(BorderFactory.createEmptyBorder());

        publicChannelCard = buildPinnedPublicChannelCard();
        adminSupportCard = buildPinnedAdminSupportCard();
        JPanel pinnedCards = new JPanel();
        pinnedCards.setOpaque(false);
        pinnedCards.setLayout(new BoxLayout(pinnedCards, BoxLayout.Y_AXIS));
        pinnedCards.add(publicChannelCard);
        pinnedCards.add(Box.createVerticalStrut(6));
        pinnedCards.add(adminSupportCard);

        JPanel sidebarCenter = new JPanel(new BorderLayout(0, 6));
        sidebarCenter.setOpaque(false);
        sidebarCenter.add(pinnedCards, BorderLayout.NORTH);
        sidebarCenter.add(sidebarListsSplit, BorderLayout.CENTER);
        sidebar.add(sidebarCenter, BorderLayout.CENTER);

        return sidebar;
    }

    private JPanel buildPinnedAdminSupportCard() {
        JPanel card = new JPanel(new BorderLayout(10, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                if (adminSupportActive || hoveredAdminSupportCard) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(adminSupportActive ? UiTheme.selectedRowBg() : UiTheme.hoverRowBg());
                    g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                    g2.dispose();
                } else {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(UiTheme.cardBg());
                    g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                    g2.setColor(UiTheme.borderHairline());
                    g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                    g2.dispose();
                }
            }
        };
        card.setOpaque(false);
        card.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        card.setPreferredSize(new Dimension(0, 62));
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 62));
        card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        adminSupportAvatar = new AvatarPanel(40);
        adminSupportAvatar.configure("AD", "#4F46E5");
        card.add(adminSupportAvatar, BorderLayout.WEST);

        JPanel info = new JPanel();
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
        info.setOpaque(false);

        adminSupportTitleLabel = new JLabel("Hỗ trợ Admin");
        adminSupportTitleLabel.setIcon(VectorIcons.getThemed(VectorIcons.Type.SHIELD_CHECK, 14, UiTheme::accent));
        adminSupportTitleLabel.setFont(new Font("Segoe UI", Font.BOLD, 13));

        adminSupportSubLabel = new JLabel("Nhắn tin trực tiếp với Admin");
        adminSupportSubLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));

        info.add(adminSupportTitleLabel);
        info.add(Box.createVerticalStrut(2));
        info.add(adminSupportSubLabel);
        card.add(info, BorderLayout.CENTER);

        adminSupportUnreadHolder = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 10));
        adminSupportUnreadHolder.setOpaque(false);
        card.add(adminSupportUnreadHolder, BorderLayout.EAST);

        card.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                hoveredAdminSupportCard = true;
                card.repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hoveredAdminSupportCard = false;
                card.repaint();
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                openAdminSupportConversation();
            }
        });
        return card;
    }

    private JPanel buildPinnedPublicChannelCard() {
        JPanel card = new JPanel(new BorderLayout(10, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                if (publicChannelActive || hoveredPublicCard) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(publicChannelActive ? UiTheme.selectedRowBg() : UiTheme.hoverRowBg());
                    g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                    g2.dispose();
                } else {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(UiTheme.cardBg());
                    g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                    g2.setColor(UiTheme.borderHairline());
                    g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                    g2.dispose();
                }
            }
        };
        card.setOpaque(false);
        card.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        card.setPreferredSize(new Dimension(0, 62));
        card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        publicChannelAvatar = new AvatarPanel(40);
        publicChannelAvatar.configure("ALL", "#0EA5E9");
        card.add(publicChannelAvatar, BorderLayout.WEST);

        JPanel info = new JPanel();
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
        info.setOpaque(false);

        publicChannelTitleLabel = new JLabel("Kênh Chat Chung (Tất cả)");
        publicChannelTitleLabel.setIcon(VectorIcons.getThemed(VectorIcons.Type.GLOBE, 14, UiTheme::accent));
        publicChannelTitleLabel.setFont(new Font("Segoe UI", Font.BOLD, 13));

        publicChannelSubLabel = new JLabel("P2P Fan-out tới các peer online");
        publicChannelSubLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));

        info.add(publicChannelTitleLabel);
        info.add(Box.createVerticalStrut(2));
        info.add(publicChannelSubLabel);
        card.add(info, BorderLayout.CENTER);

        publicUnreadHolder = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 10));
        publicUnreadHolder.setOpaque(false);
        card.add(publicUnreadHolder, BorderLayout.EAST);

        card.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                hoveredPublicCard = true;
                card.repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hoveredPublicCard = false;
                card.repaint();
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                isUpdatingSelection = true;
                try {
                    friendsList.clearSelection();
                    groupsList.clearSelection();
                } finally {
                    isUpdatingSelection = false;
                }
                selectPublicConversation();
            }
        });
        return card;
    }

    private JPanel buildChatWorkspacePanel() {
        JPanel chatPanel = new JPanel(new BorderLayout());

        // Chat Header (64px)
        chatHeaderPanel = new JPanel(new BorderLayout(12, 0));
        chatHeaderPanel.setPreferredSize(new Dimension(0, 64));
        chatHeaderPanel.setBorder(BorderFactory.createEmptyBorder(10, 18, 10, 16));

        JPanel chatTargetInfo = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 2));
        chatTargetInfo.setOpaque(false);
        chatAvatar.configure("?", "#64748B");
        JPanel chatTitles = new JPanel();
        chatTitles.setOpaque(false);
        chatTitles.setLayout(new BoxLayout(chatTitles, BoxLayout.Y_AXIS));
        chatTitleLabel.setFont(new Font("Segoe UI", Font.BOLD, 15));
        chatSubtitleLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        chatTitles.add(chatTitleLabel);
        chatTitles.add(chatSubtitleLabel);
        chatTargetInfo.add(chatAvatar);
        chatTargetInfo.add(chatTitles);

        JPanel chatActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        chatActions.setOpaque(false);

        groupMembershipBtn.setVisible(false);
        groupMembershipBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        groupMembershipBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 999; margin: 5,12,5,12; font: bold 12 \"Segoe UI\"");
        groupMembershipBtn.addActionListener(e -> toggleGroupMembership());

        groupVoiceHeaderBtn = new JButton("Gọi nhóm");
        groupVoiceHeaderBtn.setIcon(VectorIcons.get(VectorIcons.Type.PHONE, 14, Color.WHITE));
        groupVoiceHeaderBtn.setBackground(UiTheme.online());
        groupVoiceHeaderBtn.setForeground(Color.WHITE);
        groupVoiceHeaderBtn.setVisible(false);
        groupVoiceHeaderBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        groupVoiceHeaderBtn.setToolTipText("Gọi thoại nhóm P2P Mesh");
        groupVoiceHeaderBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 999; margin: 5,12,5,12; font: bold 12 \"Segoe UI\"");
        groupVoiceHeaderBtn.addActionListener(e -> handleGroupVoiceCallAction());

        blockToggleBtn = new JButton("Chặn");
        blockToggleBtn.setVisible(false);
        blockToggleBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        blockToggleBtn.setToolTipText("Chặn hoặc bỏ chặn người dùng này");
        blockToggleBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 999; margin: 5,12,5,12; font: bold 12 \"Segoe UI\"");
        blockToggleBtn.addActionListener(e -> toggleBlockActivePeer());

        sendImageHeaderBtn = createHeaderCircleButton(VectorIcons.Type.IMAGE, "Gửi ảnh trực tiếp (tối đa 15MB)", 36);
        sendFileHeaderBtn = createHeaderCircleButton(VectorIcons.Type.FILE, "Gửi file P2P (64KB + SHA-256)", 36);
        callHeaderBtn = createHeaderCircleButton(VectorIcons.Type.PHONE, "Gọi thoại UDP (PCM 16kHz)", 36);
        videoCallHeaderBtn = createHeaderCircleButton(VectorIcons.Type.VIDEO, "Gọi Video P2P (UDP + PCM Audio)", 36);
        historyHeaderBtn = createHeaderCircleButton(VectorIcons.Type.HISTORY, "Tra cứu & Xuất lịch sử chat", 36);
        inspectorToggleBtn = createHeaderCircleButton(VectorIcons.Type.INFO, "Chi tiết kết nối P2P", 36);

        sendImageHeaderBtn.addActionListener(e -> handleSendImageAction());
        sendFileHeaderBtn.addActionListener(e -> handleSendFileAction());
        callHeaderBtn.addActionListener(e -> handleVoiceCallAction());
        videoCallHeaderBtn.addActionListener(e -> handleVideoCallAction());
        historyHeaderBtn.addActionListener(e -> openHistoryDialog());
        inspectorToggleBtn.addActionListener(e -> toggleInspectorPanel());

        sendImageHeaderBtn.setEnabled(false);
        sendFileHeaderBtn.setEnabled(false);
        callHeaderBtn.setEnabled(false);
        videoCallHeaderBtn.setEnabled(false);

        chatActions.add(groupVoiceHeaderBtn);
        chatActions.add(groupMembershipBtn);
        chatActions.add(blockToggleBtn);
        chatActions.add(sendImageHeaderBtn);
        chatActions.add(sendFileHeaderBtn);
        chatActions.add(callHeaderBtn);
        chatActions.add(videoCallHeaderBtn);
        chatActions.add(historyHeaderBtn);
        chatActions.add(inspectorToggleBtn);

        chatHeaderPanel.add(chatTargetInfo, BorderLayout.WEST);
        chatHeaderPanel.add(chatActions, BorderLayout.EAST);
        chatPanel.add(chatHeaderPanel, BorderLayout.NORTH);

        // Chat Stream
        chatStreamPanel.setLayout(new BoxLayout(chatStreamPanel, BoxLayout.Y_AXIS));
        chatStreamPanel.setOpaque(false);
        chatScrollPane.setOpaque(false);
        chatScrollPane.getViewport().setOpaque(false);
        chatScrollPane.getVerticalScrollBar().setUnitIncrement(16);
        chatScrollPane.setBorder(BorderFactory.createEmptyBorder(8, 0, 8, 0));
        chatScrollPane.getViewport().addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                relayoutVisibleBubbles();
            }
        });

        announcementBanner = new JPanel(new BorderLayout(10, 0));
        announcementBanner.setVisible(false);
        announcementBanner.setBorder(BorderFactory.createEmptyBorder(8, 16, 8, 16));
        announcementLabel = new JLabel(" ");
        announcementLabel.setIcon(VectorIcons.get(VectorIcons.Type.MEGAPHONE, 16, UiTheme.warningText()));
        announcementLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));

        JPanel bannerActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        bannerActions.setOpaque(false);
        replyAdminBannerBtn = new JButton("Phản hồi Admin");
        replyAdminBannerBtn.setIcon(VectorIcons.get(VectorIcons.Type.REPLY, 13, Color.WHITE));
        replyAdminBannerBtn.setBackground(UiTheme.accent());
        replyAdminBannerBtn.setForeground(Color.WHITE);
        replyAdminBannerBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        replyAdminBannerBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 8; margin: 3,10,3,10; font: bold 11 \"Segoe UI\"");
        replyAdminBannerBtn.addActionListener(e -> openAdminSupportConversation());

        JButton closeAnnouncementBtn = new JButton("Đóng");
        closeAnnouncementBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        closeAnnouncementBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 8; margin: 3,8,3,8; font: bold 11 \"Segoe UI\"");
        closeAnnouncementBtn.addActionListener(e -> announcementBanner.setVisible(false));
        bannerActions.add(replyAdminBannerBtn);
        bannerActions.add(closeAnnouncementBtn);

        announcementBanner.add(announcementLabel, BorderLayout.CENTER);
        announcementBanner.add(bannerActions, BorderLayout.EAST);

        JPanel streamContainer = new JPanel(new BorderLayout());
        streamContainer.setOpaque(false);
        streamContainer.add(announcementBanner, BorderLayout.NORTH);
        streamContainer.add(chatScrollPane, BorderLayout.CENTER);
        chatPanel.add(streamContainer, BorderLayout.CENTER);

        // Floating Composer + Reply Quote Preview
        JPanel composerOuter = new JPanel(new BorderLayout(0, 6));
        composerOuter.setOpaque(false);
        composerOuter.setBorder(BorderFactory.createEmptyBorder(6, 16, 14, 16));

        replyPreviewPanel = new JPanel(new BorderLayout(8, 0));
        replyPreviewPanel.setVisible(false);
        replyPreviewPanel.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 10));
        replyPreviewLabel = new JLabel(" ");
        replyPreviewLabel.setIcon(VectorIcons.getThemed(VectorIcons.Type.REPLY, 14, UiTheme::accent));
        replyPreviewLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        JButton cancelReplyBtn = new JButton("Hủy");
        cancelReplyBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 8; margin: 2,8,2,8; font: bold 11 \"Segoe UI\"");
        cancelReplyBtn.addActionListener(e -> clearReplyPreview());
        replyPreviewPanel.add(replyPreviewLabel, BorderLayout.CENTER);
        replyPreviewPanel.add(cancelReplyBtn, BorderLayout.EAST);
        composerOuter.add(replyPreviewPanel, BorderLayout.NORTH);

        floatingComposerPanel = new JPanel(new BorderLayout(8, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(UiTheme.cardBg());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 22, 22);
                g2.setColor(UiTheme.borderHairline());
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 22, 22);
                g2.dispose();
            }
        };
        floatingComposerPanel.setOpaque(false);
        floatingComposerPanel.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 8));

        JPanel leftComposerIcons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        leftComposerIcons.setOpaque(false);
        attachImageComposerBtn = createHeaderCircleButton(VectorIcons.Type.IMAGE, "Gửi ảnh (.png, .jpg, .gif) hoặc dán Ctrl+V", 34);
        attachComposerBtn = createHeaderCircleButton(VectorIcons.Type.FILE, "Đính kèm file", 34);
        emojiComposerBtn = createHeaderCircleButton(VectorIcons.Type.EMOJI, "Chèn emoji nhanh", 34);
        attachImageComposerBtn.setEnabled(false);
        attachComposerBtn.setEnabled(false);
        emojiComposerBtn.setEnabled(false);
        attachImageComposerBtn.addActionListener(e -> handleSendImageAction());
        attachComposerBtn.addActionListener(e -> handleSendFileAction());
        emojiComposerBtn.addActionListener(e -> showEmojiPopup());
        leftComposerIcons.add(attachImageComposerBtn);
        leftComposerIcons.add(attachComposerBtn);
        leftComposerIcons.add(emojiComposerBtn);

        messageInput.setOpaque(false);
        messageInput.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        messageInput.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        messageInput.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Nhập tin nhắn P2P... (Enter gửi, Ctrl+V dán ảnh)");
        installClipboardImagePasteShortcut();
        messageInput.setEnabled(false);
        messageInput.addActionListener(e -> sendMessage());
        messageInput.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                notifyTypingIfNeeded();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                notifyTypingIfNeeded();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });

        sendMsgBtn = new JButton() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(isEnabled() ? UiTheme.accent() : UiTheme.elevatedBg());
                g2.fillOval(0, 0, getWidth(), getHeight());
                g2.dispose();
                super.paintComponent(g);
            }
        };
        sendMsgBtn.setPreferredSize(new Dimension(36, 36));
        sendMsgBtn.setOpaque(false);
        sendMsgBtn.setContentAreaFilled(false);
        sendMsgBtn.setBorderPainted(false);
        sendMsgBtn.setFocusPainted(false);
        sendMsgBtn.setEnabled(false);
        sendMsgBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        sendMsgBtn.setToolTipText("Gửi tin nhắn");
        sendMsgBtn.setIcon(VectorIcons.get(VectorIcons.Type.SEND, 17, Color.WHITE));
        sendMsgBtn.addActionListener(e -> sendMessage());

        floatingComposerPanel.add(leftComposerIcons, BorderLayout.WEST);
        floatingComposerPanel.add(messageInput, BorderLayout.CENTER);
        floatingComposerPanel.add(sendMsgBtn, BorderLayout.EAST);

        composerOuter.add(floatingComposerPanel, BorderLayout.CENTER);
        chatPanel.add(composerOuter, BorderLayout.SOUTH);

        return chatPanel;
    }

    private JPanel buildInspectorPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 14));
        panel.setPreferredSize(new Dimension(255, 0));
        panel.setBorder(BorderFactory.createEmptyBorder(18, 14, 14, 14));

        // Top profile summary
        JPanel topSummary = new JPanel();
        topSummary.setOpaque(false);
        topSummary.setLayout(new BoxLayout(topSummary, BoxLayout.Y_AXIS));

        JPanel avRow = new JPanel(new FlowLayout(FlowLayout.CENTER));
        avRow.setOpaque(false);
        inspAvatar.configure("?", "#64748B");
        avRow.add(inspAvatar);
        topSummary.add(avRow);
        topSummary.add(Box.createVerticalStrut(8));

        inspNameLabel.setFont(new Font("Segoe UI", Font.BOLD, 15));
        inspNameLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        inspSubLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        inspSubLabel.setAlignmentX(Component.CENTER_ALIGNMENT);

        inspStatusPill.setFont(new Font("Segoe UI", Font.BOLD, 11));
        inspStatusPill.setBorder(BorderFactory.createEmptyBorder(3, 10, 3, 10));
        JPanel pillRow = new JPanel(new FlowLayout(FlowLayout.CENTER));
        pillRow.setOpaque(false);
        JPanel pillWrap = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(inspStatusPill.getBackground());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 999, 999);
                g2.dispose();
            }
        };
        pillWrap.setOpaque(false);
        pillWrap.add(inspStatusPill);
        pillRow.add(pillWrap);

        topSummary.add(inspNameLabel);
        topSummary.add(Box.createVerticalStrut(2));
        topSummary.add(inspSubLabel);
        topSummary.add(Box.createVerticalStrut(8));
        topSummary.add(pillRow);

        panel.add(topSummary, BorderLayout.NORTH);

        // Center: P2P Connection Details card + Session Files list
        JPanel centerBody = new JPanel(new BorderLayout(0, 14));
        centerBody.setOpaque(false);

        JPanel netCard = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(UiTheme.cardBg());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                g2.setColor(UiTheme.borderHairline());
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                g2.dispose();
            }
        };
        netCard.setOpaque(false);
        netCard.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        netCard.setLayout(new BoxLayout(netCard, BoxLayout.Y_AXIS));

        JLabel netTitle = new JLabel("THÔNG SỐ KẾT NỐI P2P");
        netTitle.setFont(new Font("Segoe UI", Font.BOLD, 11));
        netTitle.setForeground(UiTheme.textSecondary());
        netTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        netCard.add(netTitle);
        netCard.add(Box.createVerticalStrut(8));
        netCard.add(createInspectorRow("IP / Host:", inspIpValue));
        netCard.add(Box.createVerticalStrut(5));
        netCard.add(createInspectorRow("TCP Peer:", inspTcpValue));
        netCard.add(Box.createVerticalStrut(5));
        netCard.add(createInspectorRow("UDP Port:", inspUdpValue));
        netCard.add(Box.createVerticalStrut(5));
        netCard.add(createInspectorRow("Xác thực:", inspHandshakeValue));

        centerBody.add(netCard, BorderLayout.NORTH);

        JPanel filesSection = new JPanel(new BorderLayout(0, 6));
        filesSection.setOpaque(false);
        JLabel filesTitle = new JLabel("FILE ĐÃ TRUYỀN TRONG PHIÊN");
        filesTitle.setFont(new Font("Segoe UI", Font.BOLD, 11));
        filesTitle.setForeground(UiTheme.textSecondary());
        filesSection.add(filesTitle, BorderLayout.NORTH);

        inspFilesListPanel.setLayout(new BoxLayout(inspFilesListPanel, BoxLayout.Y_AXIS));
        inspFilesListPanel.setOpaque(false);
        JScrollPane filesScroll = new JScrollPane(inspFilesListPanel);
        filesScroll.setOpaque(false);
        filesScroll.getViewport().setOpaque(false);
        filesSection.add(filesScroll, BorderLayout.CENTER);

        centerBody.add(filesSection, BorderLayout.CENTER);
        panel.add(centerBody, BorderLayout.CENTER);

        return panel;
    }

    private JPanel createInspectorRow(String label, JLabel valueLabel) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setOpaque(false);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 22));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel k = new JLabel(label);
        k.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        k.setForeground(UiTheme.textSecondary());
        valueLabel.setFont(new Font("Segoe UI", Font.BOLD, 11));
        valueLabel.setHorizontalAlignment(SwingConstants.RIGHT);
        row.add(k, BorderLayout.WEST);
        row.add(valueLabel, BorderLayout.CENTER);
        return row;
    }

    private JButton createHeaderCircleButton(VectorIcons.Type iconType, String tooltip, int size) {
        JButton btn = new JButton() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                boolean active = Boolean.TRUE.equals(getClientProperty("btn.active"));
                boolean hover = Boolean.TRUE.equals(getClientProperty("btn.hover"));
                if (active) {
                    g2.setColor(UiTheme.accentSoft());
                } else if (hover) {
                    g2.setColor(UiTheme.hoverRowBg());
                } else {
                    g2.setColor(UiTheme.elevatedBg());
                }
                g2.fillOval(0, 0, getWidth(), getHeight());
                g2.dispose();
                super.paintComponent(g);
            }
        };
        btn.setPreferredSize(new Dimension(size, size));
        btn.setMinimumSize(new Dimension(size, size));
        btn.setMaximumSize(new Dimension(size, size));
        btn.setOpaque(false);
        btn.setContentAreaFilled(false);
        btn.setBorderPainted(false);
        btn.setFocusPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setToolTipText(tooltip);
        btn.putClientProperty("btn.iconType", iconType);
        btn.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                btn.putClientProperty("btn.hover", Boolean.TRUE);
                btn.repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                btn.putClientProperty("btn.hover", Boolean.FALSE);
                btn.repaint();
            }
        });
        return btn;
    }

    private void switchSidebarMode(SidebarFilterMode mode) {
        this.sidebarMode = mode;
        if (mode == SidebarFilterMode.CHATS) {
            sidebarTitleLabel.setText("Tin nhắn P2P");
            friendsSectionPanel.setVisible(true);
            groupsSectionPanel.setVisible(true);
            sidebarListsSplit.setDividerLocation(0.58);
        } else {
            sidebarTitleLabel.setText("Nhóm Chat");
            friendsSectionPanel.setVisible(false);
            groupsSectionPanel.setVisible(true);
            sidebarListsSplit.setDividerLocation(0.0);
        }
        updateRailButtonStates();
        sidebarPanel.revalidate();
        sidebarPanel.repaint();
    }

    private void updateRailButtonStates() {
        railChatsBtn.putClientProperty("rail.active", sidebarMode == SidebarFilterMode.CHATS);
        railGroupsBtn.putClientProperty("rail.active", sidebarMode == SidebarFilterMode.GROUPS);
        railChatsBtn.repaint();
        railGroupsBtn.repaint();
    }

    private void toggleInspectorPanel() {
        inspectorVisible = !inspectorVisible;
        inspectorPanel.setVisible(inspectorVisible);
        inspectorToggleBtn.putClientProperty("btn.active", inspectorVisible);
        inspectorToggleBtn.setIcon(VectorIcons.get(VectorIcons.Type.INFO, 17,
                inspectorVisible ? UiTheme.accent() : UiTheme.textPrimary()));
        inspectorToggleBtn.repaint();
        revalidate();
        repaint();
    }

    private void showEmojiPopup() {
        if (!messageInput.isEnabled()) {
            return;
        }
        JPopupMenu popup = new JPopupMenu();
        popup.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(UiTheme.borderHairline(), 1, true),
                BorderFactory.createEmptyBorder(6, 6, 6, 6)
        ));
        popup.setBackground(UiTheme.cardBg());

        JPanel grid = new JPanel(new GridLayout(4, 6, 4, 4));
        grid.setOpaque(false);
        for (String emoji : QUICK_EMOJIS) {
            JButton b = new JButton(emoji);
            b.setFont(new Font("Segoe UI Emoji", Font.PLAIN, 16));
            b.setPreferredSize(new Dimension(36, 34));
            b.setFocusPainted(false);
            b.setBorderPainted(false);
            b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            b.addActionListener(ev -> {
                int pos = messageInput.getCaretPosition();
                String current = messageInput.getText();
                String updated = current.substring(0, pos) + emoji + current.substring(pos);
                messageInput.setText(updated);
                messageInput.setCaretPosition(pos + emoji.length());
                messageInput.requestFocusInWindow();
                popup.setVisible(false);
            });
            grid.add(b);
        }
        popup.add(grid);
        popup.show(emojiComposerBtn, 0, -175);
    }

    private void applyDesignSystemColors() {
        boolean dark = UiTheme.isDarkMode();

        navRailPanel.setBackground(UiTheme.railBg());
        selfAvatar.setRingColor(UiTheme.railBg());
        updateRailButtonIcon(railChatsBtn, new Color(0xE2E8F0));
        updateRailButtonIcon(railGroupsBtn, new Color(0xE2E8F0));
        updateRailButtonIcon(railRadarBtn, new Color(0xE2E8F0));
        updateRailButtonIcon(railBenchBtn, new Color(0xE2E8F0));
        railThemeBtn.setIcon(VectorIcons.get(
                dark ? VectorIcons.Type.SUN : VectorIcons.Type.MOON, 20, new Color(0xFBBF24)));
        railLogoutBtn.setIcon(VectorIcons.get(VectorIcons.Type.LOGOUT, 20, new Color(0xFCA5A5)));
        updateRailButtonStates();

        sidebarPanel.setBackground(UiTheme.sidebarBg());
        sidebarPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 0, 1, UiTheme.borderHairline()),
                BorderFactory.createEmptyBorder(14, 12, 12, 12)
        ));
        sidebarTitleLabel.setForeground(UiTheme.textPrimary());
        searchField.setForeground(UiTheme.textPrimary());
        searchField.setCaretColor(UiTheme.textPrimary());

        chatWorkspacePanel.setBackground(UiTheme.chatBg());
        chatHeaderPanel.setBackground(UiTheme.cardBg());
        chatHeaderPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UiTheme.borderHairline()),
                BorderFactory.createEmptyBorder(10, 18, 10, 16)
        ));
        chatTitleLabel.setForeground(UiTheme.textPrimary());
        if (activeTypingText == null) {
            chatSubtitleLabel.setForeground(UiTheme.textSecondary());
        } else {
            chatSubtitleLabel.setForeground(UiTheme.accent());
        }

        sendImageHeaderBtn.setIcon(VectorIcons.get(VectorIcons.Type.IMAGE, 17, UiTheme.textPrimary()));
        sendFileHeaderBtn.setIcon(VectorIcons.get(VectorIcons.Type.FILE, 17, UiTheme.textPrimary()));
        callHeaderBtn.setIcon(VectorIcons.get(VectorIcons.Type.PHONE, 17, UiTheme.textPrimary()));
        videoCallHeaderBtn.setIcon(VectorIcons.get(VectorIcons.Type.VIDEO, 17, UiTheme.textPrimary()));
        historyHeaderBtn.setIcon(VectorIcons.get(VectorIcons.Type.HISTORY, 17, UiTheme.textPrimary()));
        inspectorToggleBtn.putClientProperty("btn.active", inspectorVisible);
        inspectorToggleBtn.setIcon(VectorIcons.get(VectorIcons.Type.INFO, 17,
                inspectorVisible ? UiTheme.accent() : UiTheme.textPrimary()));

        attachImageComposerBtn.setIcon(VectorIcons.get(VectorIcons.Type.IMAGE, 16, UiTheme.textSecondary()));
        attachComposerBtn.setIcon(VectorIcons.get(VectorIcons.Type.FILE, 16, UiTheme.textSecondary()));
        emojiComposerBtn.setIcon(VectorIcons.get(VectorIcons.Type.EMOJI, 16, UiTheme.textSecondary()));
        if (quickJoinGroupBtn != null) {
            quickJoinGroupBtn.setIcon(VectorIcons.get(VectorIcons.Type.DOOR_IN, 16, UiTheme.textPrimary()));
        }
        if (publicChannelTitleLabel != null) {
            publicChannelTitleLabel.setForeground(publicChannelActive ? UiTheme.accent() : UiTheme.textPrimary());
            publicChannelSubLabel.setForeground(UiTheme.textSecondary());
            publicChannelCard.repaint();
        }
        if (adminSupportTitleLabel != null) {
            adminSupportTitleLabel.setForeground(adminSupportActive ? UiTheme.accent() : UiTheme.textPrimary());
            adminSupportSubLabel.setForeground(UiTheme.textSecondary());
            adminSupportCard.repaint();
        }
        if (announcementBanner != null) {
            announcementBanner.setBackground(UiTheme.warningSoft());
            announcementBanner.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, UiTheme.borderHairline()),
                    BorderFactory.createEmptyBorder(8, 16, 8, 16)
            ));
            announcementLabel.setForeground(UiTheme.warningText());
            announcementLabel.setIcon(VectorIcons.get(VectorIcons.Type.MEGAPHONE, 16, UiTheme.warningText()));
        }
        if (replyPreviewPanel != null) {
            replyPreviewPanel.setBackground(UiTheme.cardBg());
            replyPreviewPanel.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(UiTheme.borderHairline(), 1, true),
                    BorderFactory.createEmptyBorder(6, 12, 6, 10)
            ));
            replyPreviewLabel.setForeground(UiTheme.textPrimary());
        }
        updateBlockedControlsState();
        messageInput.setForeground(UiTheme.textPrimary());
        messageInput.setCaretColor(UiTheme.textPrimary());

        inspectorPanel.setBackground(UiTheme.sidebarBg());
        inspectorPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 1, 0, 0, UiTheme.borderHairline()),
                BorderFactory.createEmptyBorder(18, 14, 14, 14)
        ));
        inspNameLabel.setForeground(UiTheme.textPrimary());
        inspSubLabel.setForeground(UiTheme.textSecondary());
        inspIpValue.setForeground(UiTheme.textPrimary());
        inspTcpValue.setForeground(UiTheme.textPrimary());
        inspUdpValue.setForeground(UiTheme.textPrimary());
        inspHandshakeValue.setForeground(UiTheme.online());

        for (Component comp : chatStreamPanel.getComponents()) {
            if (comp instanceof ChatBubblePanel bubble) {
                bubble.applyThemeColors();
            } else if (comp instanceof FileCardPanel card) {
                card.refresh();
            }
        }
        friendsList.repaint();
        groupsList.repaint();
        refreshInspector();
        repaint();
    }

    private void updateRailButtonIcon(JButton btn, Color color) {
        Object typeObj = btn.getClientProperty("rail.iconType");
        if (typeObj instanceof VectorIcons.Type type) {
            btn.setIcon(VectorIcons.get(type, 20, color));
        }
    }

    private void seedInitialData(TcpPacket registerResp) {
        if (registerResp != null && registerResp.getData() != null) {
            if (registerResp.getData().has("users")) {
                List<PeerInfo> users = GsonUtil.fromJson(registerResp.getData().get("users"), PEER_LIST_TYPE);
                updateServerPeers(users);
            }
            if (registerResp.getData().has("groups")) {
                List<GroupInfo> groups = GsonUtil.fromJson(registerResp.getData().get("groups"), GROUP_LIST_TYPE);
                updateGroupsList(groups);
            }
        }
    }

    private void updateServerPeers(List<PeerInfo> users) {
        serverPeers.clear();
        if (users != null) {
            peerNetwork.updateKnownPeers(users);
            for (PeerInfo p : users) {
                if (p.getUsername() != null && !p.getUsername().equalsIgnoreCase(context.getUsername())) {
                    PeerInfo lanExisting = lanDiscoveredPeers.get(p.getUsername().toLowerCase());
                    if (lanExisting != null) {
                        p.setLanDiscovered(true);
                    }
                    serverPeers.put(p.getUsername().toLowerCase(), p);
                    fileTransferManager.handlePeerBecameOnline(p);
                }
            }
        }
        refreshSidebarLists();
        if (publicChannelActive) {
            updateActiveHeaderSubtitle();
            refreshInspector();
        }
        if (activePeer != null) {
            PeerInfo latest = serverPeers.get(activePeer.getUsername().toLowerCase());
            if (latest != null) {
                activePeer = latest;
            }
            updateActiveHeaderSubtitle();
            refreshInspector();
        }
    }

    private void updateGroupsList(List<GroupInfo> groups) {
        groupsById.clear();
        if (groups != null) {
            for (GroupInfo g : groups) {
                groupsById.put(g.getGroupId(), g);
                if (activeGroup != null && activeGroup.getGroupId().equals(g.getGroupId())) {
                    activeGroup = g;
                    updateGroupHeaderControls(g);
                    refreshInspector();
                }
            }
        }
        refreshSidebarLists();
    }

    private List<PeerInfo> getGroupPeers(GroupInfo group) throws IOException {
        if (serverClient.isConnected()) {
            return serverClient.getGroupMembers(group.getGroupId());
        }

        List<PeerInfo> members = new ArrayList<>();
        for (String username : group.getMembers()) {
            PeerInfo peer = peerNetwork.getKnownPeer(username);
            if (peer != null && peer.isOnline()) {
                members.add(peer);
            }
        }
        return members;
    }

    private void refreshSidebarLists() {
        String filter = searchField.getText().trim().toLowerCase();
        String selectedPeerUsername = activePeer != null ? activePeer.getUsername() : null;
        String selectedGroupId = activeGroup != null ? activeGroup.getGroupId() : null;

        Map<String, PeerInfo> mergedPeers = new LinkedHashMap<>(serverPeers);
        for (Map.Entry<String, PeerInfo> e : lanDiscoveredPeers.entrySet()) {
            mergedPeers.putIfAbsent(e.getKey(), e.getValue());
        }

        List<PeerInfo> desiredFriends = new ArrayList<>();
        for (PeerInfo p : mergedPeers.values()) {
            if (p.getUsername().equalsIgnoreCase(context.getUsername())) {
                continue;
            }
            if (filter.isEmpty()
                    || p.getUsername().toLowerCase().contains(filter)
                    || p.getEffectiveDisplayName().toLowerCase().contains(filter)) {
                desiredFriends.add(p);
            }
        }

        List<GroupInfo> desiredGroups = new ArrayList<>();
        for (GroupInfo g : groupsById.values()) {
            if (filter.isEmpty() || g.getGroupName().toLowerCase().contains(filter)) {
                desiredGroups.add(g);
            }
        }

        isUpdatingSelection = true;
        try {
            if (peersDiffer(friendsListModel, desiredFriends)) {
                friendsListModel.clear();
                for (PeerInfo p : desiredFriends) {
                    friendsListModel.addElement(p);
                }
            } else {
                for (int i = 0; i < desiredFriends.size(); i++) {
                    friendsListModel.set(i, desiredFriends.get(i));
                }
            }

            if (groupsDiffer(groupsListModel, desiredGroups)) {
                groupsListModel.clear();
                for (GroupInfo g : desiredGroups) {
                    groupsListModel.addElement(g);
                }
            } else {
                for (int i = 0; i < desiredGroups.size(); i++) {
                    groupsListModel.set(i, desiredGroups.get(i));
                }
            }

            if (selectedPeerUsername != null && activeGroup == null) {
                groupsList.clearSelection();
                int idx = findPeerIndex(friendsListModel, selectedPeerUsername);
                if (idx >= 0) {
                    friendsList.setSelectedIndex(idx);
                } else {
                    friendsList.clearSelection();
                }
            } else if (selectedGroupId != null && activePeer == null) {
                friendsList.clearSelection();
                int idx = findGroupIndex(groupsListModel, selectedGroupId);
                if (idx >= 0) {
                    groupsList.setSelectedIndex(idx);
                } else {
                    groupsList.clearSelection();
                }
            }
        } finally {
            isUpdatingSelection = false;
        }
        friendsList.repaint();
        groupsList.repaint();
    }

    private boolean peersDiffer(DefaultListModel<PeerInfo> model, List<PeerInfo> desired) {
        if (model.size() != desired.size()) {
            return true;
        }
        for (int i = 0; i < desired.size(); i++) {
            if (!Objects.equals(model.get(i).getUsername(), desired.get(i).getUsername())) {
                return true;
            }
        }
        return false;
    }

    private boolean groupsDiffer(DefaultListModel<GroupInfo> model, List<GroupInfo> desired) {
        if (model.size() != desired.size()) {
            return true;
        }
        for (int i = 0; i < desired.size(); i++) {
            if (!Objects.equals(model.get(i).getGroupId(), desired.get(i).getGroupId())) {
                return true;
            }
        }
        return false;
    }

    private int findPeerIndex(DefaultListModel<PeerInfo> model, String username) {
        for (int i = 0; i < model.size(); i++) {
            if (model.get(i).getUsername().equalsIgnoreCase(username)) {
                return i;
            }
        }
        return -1;
    }

    private int findGroupIndex(DefaultListModel<GroupInfo> model, String groupId) {
        for (int i = 0; i < model.size(); i++) {
            if (model.get(i).getGroupId().equals(groupId)) {
                return i;
            }
        }
        return -1;
    }

    private void openAdminSupportConversation() {
        isUpdatingSelection = true;
        try {
            friendsList.clearSelection();
            groupsList.clearSelection();
        } finally {
            isUpdatingSelection = false;
        }
        selectAdminSupportConversation();
        messageInput.requestFocusInWindow();
    }

    private void selectAdminSupportConversation() {
        String targetKey = ADMIN_SUPPORT_KEY;
        boolean sameConversation = targetKey.equalsIgnoreCase(activeConversationKey);

        this.activePeer = null;
        this.activeGroup = null;
        this.publicChannelActive = false;
        this.adminSupportActive = true;
        this.activeConversationKey = targetKey;
        unreadCounts.remove(targetKey.toLowerCase());
        refreshPinnedCardsBadges();

        chatAvatar.configure("AD", "#4F46E5");
        chatTitleLabel.setText("Hỗ trợ Admin");
        updateActiveHeaderSubtitle();

        groupMembershipBtn.setVisible(false);
        groupVoiceHeaderBtn.setVisible(false);
        blockToggleBtn.setVisible(false);

        sendImageHeaderBtn.setEnabled(false);
        sendFileHeaderBtn.setEnabled(false);
        callHeaderBtn.setEnabled(false);
        videoCallHeaderBtn.setEnabled(false);
        attachImageComposerBtn.setEnabled(false);
        attachComposerBtn.setEnabled(false);
        emojiComposerBtn.setEnabled(true);
        messageInput.setEnabled(true);
        sendMsgBtn.setEnabled(true);
        messageInput.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Nhập tin nhắn gửi trực tiếp tới Quản trị viên...");

        if (!sameConversation) {
            clearActiveTyping();
            if (!conversationItems.containsKey(targetKey.toLowerCase())) {
                appendSystemNotice(targetKey, "Kênh hỗ trợ trực tiếp với Quản trị viên (Client <-> Server 8888 <-> RMI <-> Admin)");
            }
            ensureHistoryHydratedAsync(targetKey, false);
            renderActiveConversation();
        }
        refreshInspector();
        friendsList.repaint();
        groupsList.repaint();
    }

    private void selectPublicConversation() {
        String targetKey = LocalHistoryManager.PUBLIC_CHANNEL_KEY;
        boolean sameConversation = targetKey.equalsIgnoreCase(activeConversationKey);

        this.activePeer = null;
        this.activeGroup = null;
        this.publicChannelActive = true;
        this.adminSupportActive = false;
        this.activeConversationKey = targetKey;
        unreadCounts.remove(targetKey.toLowerCase());
        refreshPinnedCardsBadges();

        chatAvatar.configure("ALL", "#0EA5E9");
        chatTitleLabel.setText("Kênh Chat Chung (Tất cả)");
        updateActiveHeaderSubtitle();

        groupMembershipBtn.setVisible(false);
        groupVoiceHeaderBtn.setVisible(false);
        blockToggleBtn.setVisible(false);

        sendImageHeaderBtn.setEnabled(true);
        sendFileHeaderBtn.setEnabled(false);
        callHeaderBtn.setEnabled(false);
        videoCallHeaderBtn.setEnabled(false);
        attachImageComposerBtn.setEnabled(true);
        attachComposerBtn.setEnabled(false);
        emojiComposerBtn.setEnabled(true);
        messageInput.setEnabled(true);
        sendMsgBtn.setEnabled(true);
        messageInput.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Nhắn tới Kênh Chat Chung (P2P Fan-out)...");

        if (!sameConversation) {
            clearActiveTyping();
            if (!conversationItems.containsKey(targetKey.toLowerCase())) {
                appendSystemNotice(targetKey, "Kênh Chat Chung • Tin nhắn truyền P2P trực tiếp tới các peer không bị chặn");
            }
            ensureHistoryHydratedAsync(targetKey, true);
            renderActiveConversation();
        }
        refreshInspector();
        friendsList.repaint();
        groupsList.repaint();
    }

    private void selectPeerConversation(PeerInfo peer) {
        String targetKey = "peer:" + peer.getUsername();
        boolean sameConversation = targetKey.equalsIgnoreCase(activeConversationKey);

        this.activePeer = peer;
        this.activeGroup = null;
        this.publicChannelActive = false;
        this.adminSupportActive = false;
        this.activeConversationKey = targetKey;
        unreadCounts.remove(targetKey.toLowerCase());
        refreshPinnedCardsBadges();

        chatAvatar.configure(peer.getEffectiveDisplayName(), peer.getAvatarColor(), true, peer.isOnline());
        chatTitleLabel.setText(peer.getEffectiveDisplayName());
        updateActiveHeaderSubtitle();

        groupMembershipBtn.setVisible(false);
        groupVoiceHeaderBtn.setVisible(false);
        blockToggleBtn.setVisible(true);
        updateBlockedControlsState();

        if (!sameConversation) {
            clearActiveTyping();
            if (!conversationItems.containsKey(targetKey.toLowerCase())) {
                appendSystemNotice(targetKey, "Kết nối P2P trực tiếp đã xác thực Handshake");
            }
            ensureHistoryHydratedAsync(targetKey, false);
            renderActiveConversation();
        }
        refreshInspector();
        friendsList.repaint();
        groupsList.repaint();
    }

    private void selectGroupConversation(GroupInfo group) {
        String targetKey = "group:" + group.getGroupId();
        boolean sameConversation = targetKey.equalsIgnoreCase(activeConversationKey);

        this.activeGroup = group;
        this.activePeer = null;
        this.publicChannelActive = false;
        this.adminSupportActive = false;
        this.activeConversationKey = targetKey;
        unreadCounts.remove(targetKey.toLowerCase());
        refreshPinnedCardsBadges();

        updateGroupHeaderControls(group);

        if (!sameConversation) {
            clearActiveTyping();
            if (!conversationItems.containsKey(targetKey.toLowerCase())) {
                appendSystemNotice(targetKey, "Nhóm P2P • Tin nhắn truyền trực tiếp giữa các thành viên online");
            }
            ensureHistoryHydratedAsync(targetKey, true);
            renderActiveConversation();
        }
        refreshInspector();
        friendsList.repaint();
        groupsList.repaint();
    }

    private void updateGroupHeaderControls(GroupInfo group) {
        boolean isMember = group.getMembers().stream().anyMatch(m -> m.equalsIgnoreCase(context.getUsername()));
        chatAvatar.configure(group.getGroupName(), "#7C3AED");
        chatTitleLabel.setText("Phòng: " + group.getGroupName());
        updateActiveHeaderSubtitle();

        groupMembershipBtn.setVisible(true);
        groupMembershipBtn.setText(isMember ? "Rời phòng" : "Vào phòng");
        groupVoiceHeaderBtn.setVisible(isMember);
        groupVoiceHeaderBtn.setEnabled(isMember);
        blockToggleBtn.setVisible(false);

        sendImageHeaderBtn.setEnabled(isMember);
        sendFileHeaderBtn.setEnabled(isMember);
        callHeaderBtn.setEnabled(false);
        videoCallHeaderBtn.setEnabled(false);
        attachImageComposerBtn.setEnabled(isMember);
        attachComposerBtn.setEnabled(isMember);
        emojiComposerBtn.setEnabled(isMember);
        messageInput.setEnabled(isMember);
        sendMsgBtn.setEnabled(isMember);
        messageInput.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT,
                isMember ? "Nhập tin nhắn phòng... (Enter gửi, Ctrl+V dán ảnh)" : "Bấm Vào phòng để tham gia trò chuyện");
    }

    private void updateActiveHeaderSubtitle() {
        if (activeTypingText != null) {
            return;
        }
        chatSubtitleLabel.setIcon(null);
        if (adminSupportActive) {
            chatSubtitleLabel.setForeground(UiTheme.accent());
            chatSubtitleLabel.setText("Hỗ trợ 2 chiều • Kết nối trực tiếp TCP Server <-> Admin RMI");
        } else if (publicChannelActive) {
            int onlineCount = 0;
            for (PeerInfo p : serverPeers.values()) {
                if (p.isOnline() && !context.isBlockedEitherWayLocal(p.getUsername())) {
                    onlineCount++;
                }
            }
            chatSubtitleLabel.setForeground(UiTheme.textSecondary());
            chatSubtitleLabel.setText("P2P Fan-out • " + onlineCount + " peer có thể nhận tin");
        } else if (activePeer != null) {
            boolean online = activePeer.isOnline();
            if (context.isBlocked(activePeer.getUsername())) {
                chatSubtitleLabel.setForeground(UiTheme.danger());
                chatSubtitleLabel.setText("Bạn đã chặn người dùng này • Bấm Bỏ chặn để tương tác lại");
            } else if (context.isBlockedEitherWayLocal(activePeer.getUsername())) {
                chatSubtitleLabel.setForeground(UiTheme.danger());
                chatSubtitleLabel.setText("Bạn đã bị người này chặn hoặc đang chặn người này");
            } else {
                chatSubtitleLabel.setForeground(online ? UiTheme.online() : UiTheme.textSecondary());
                chatSubtitleLabel.setText(String.format("%s • %s:%d (UDP %d)",
                        online ? "Đang hoạt động" : "Ngoại tuyến",
                        activePeer.getIp(), activePeer.getTcpPort(), activePeer.getUdpPort()));
            }
        } else if (activeGroup != null) {
            chatSubtitleLabel.setForeground(UiTheme.textSecondary());
            chatSubtitleLabel.setText("ID: " + activeGroup.getGroupId() + " • "
                    + activeGroup.getMembers().size() + " thành viên ("
                    + String.join(", ", activeGroup.getMembers()) + ")");
        } else {
            chatSubtitleLabel.setForeground(UiTheme.textSecondary());
            chatSubtitleLabel.setText("Sẵn sàng kết nối P2P");
        }
    }

    private void animateTypingSubtitle() {
        if (activeTypingText == null) {
            typingPulseTimer.stop();
            return;
        }
        typingPulseStep = (typingPulseStep + 1) % 3;
        String dots = ".".repeat(typingPulseStep + 1);
        chatSubtitleLabel.setForeground(UiTheme.accent());
        chatSubtitleLabel.setIcon(VectorIcons.get(VectorIcons.Type.DOT_ONLINE, 10, UiTheme.accent()));
        chatSubtitleLabel.setText(activeTypingText + dots);
    }

    private void clearActiveTyping() {
        activeTypingText = null;
        typingPulseTimer.stop();
        typingClearTimer.stop();
        updateActiveHeaderSubtitle();
    }

    private void refreshInspector() {
        if (adminSupportActive) {
            inspAvatar.configure("AD", "#4F46E5");
            inspNameLabel.setText("Hỗ trợ Admin");
            inspSubLabel.setText("Server Control + RMI");
            inspStatusPill.setText("Sẵn sàng hỗ trợ");
            inspStatusPill.setBackground(UiTheme.accentSoft());
            inspStatusPill.setForeground(UiTheme.accent());

            inspIpValue.setText(context.getServerIp());
            inspTcpValue.setText("Control 8888");
            inspUdpValue.setText("RMI 1099/1100");
            inspHandshakeValue.setIcon(VectorIcons.get(VectorIcons.Type.SHIELD_CHECK, 13, UiTheme.online()));
            inspHandshakeValue.setText("Authenticated");
        } else if (publicChannelActive) {
            inspAvatar.configure("ALL", "#0EA5E9");
            inspNameLabel.setText("Kênh Chat Chung");
            inspSubLabel.setText("P2P Fan-out Public");
            inspStatusPill.setText(serverPeers.size() + " peer trên mạng");
            inspStatusPill.setBackground(UiTheme.accentSoft());
            inspStatusPill.setForeground(UiTheme.accent());

            inspIpValue.setText("Broadcast Fan-out");
            inspTcpValue.setText("TCP Peer 9000+");
            inspUdpValue.setText("Local " + context.getPeerUdpPort());
            inspHandshakeValue.setIcon(VectorIcons.get(VectorIcons.Type.SHIELD_CHECK, 13, UiTheme.online()));
            inspHandshakeValue.setText("Verified");
        } else if (activePeer != null) {
            inspAvatar.configure(activePeer.getEffectiveDisplayName(), activePeer.getAvatarColor(), true, activePeer.isOnline());
            inspNameLabel.setText(activePeer.getEffectiveDisplayName());
            inspSubLabel.setText("@" + activePeer.getUsername());
            boolean online = activePeer.isOnline();
            inspStatusPill.setText(online ? "Online • P2P Ready" : "Offline");
            inspStatusPill.setBackground(online ? UiTheme.onlineSoft() : UiTheme.elevatedBg());
            inspStatusPill.setForeground(online ? UiTheme.onlineText() : UiTheme.textSecondary());

            inspIpValue.setText(activePeer.getIp() != null ? activePeer.getIp() : "-");
            inspTcpValue.setText(activePeer.getTcpPort() > 0 ? String.valueOf(activePeer.getTcpPort()) : "-");
            inspUdpValue.setText(activePeer.getUdpPort() > 0 ? String.valueOf(activePeer.getUdpPort()) : "-");
            inspHandshakeValue.setIcon(VectorIcons.get(VectorIcons.Type.SHIELD_CHECK, 13, UiTheme.online()));
            inspHandshakeValue.setText("Verified");
        } else if (activeGroup != null) {
            inspAvatar.configure(activeGroup.getGroupName(), "#7C3AED");
            inspNameLabel.setText(activeGroup.getGroupName());
            inspSubLabel.setText(activeGroup.getGroupId());
            inspStatusPill.setText(activeGroup.getMembers().size() + " thành viên");
            inspStatusPill.setBackground(UiTheme.accentSoft());
            inspStatusPill.setForeground(UiTheme.accent());

            inspIpValue.setText("Multi-Peer P2P");
            inspTcpValue.setText("Đa luồng 9000+");
            inspUdpValue.setText("Quản trị: " + activeGroup.getOwner());
            inspHandshakeValue.setIcon(VectorIcons.get(VectorIcons.Type.SHIELD_CHECK, 13, UiTheme.online()));
            inspHandshakeValue.setText("Token Server");
        } else {
            inspAvatar.configure(context.getDisplayName(), context.getAvatarColor(), true, true);
            inspNameLabel.setText(context.getDisplayName());
            inspSubLabel.setText("@" + context.getUsername());
            inspStatusPill.setText("Máy trạm cục bộ");
            inspStatusPill.setBackground(UiTheme.onlineSoft());
            inspStatusPill.setForeground(UiTheme.onlineText());

            inspIpValue.setText(context.getLanIp());
            inspTcpValue.setText(String.valueOf(context.getPeerTcpPort()));
            inspUdpValue.setText(String.valueOf(context.getPeerUdpPort()));
            inspHandshakeValue.setIcon(null);
            inspHandshakeValue.setText("Server " + context.getServerIp());
        }
        refreshInspectorFiles();
        inspectorPanel.repaint();
    }

    private void refreshInspectorFiles() {
        inspFilesListPanel.removeAll();
        if (activeGroup != null && !activeGroup.getMembers().isEmpty()) {
            JLabel memHeader = new JLabel("THÀNH VIÊN PHÒNG (" + activeGroup.getMembers().size() + ")");
            memHeader.setFont(new Font("Segoe UI", Font.BOLD, 11));
            memHeader.setForeground(UiTheme.textSecondary());
            memHeader.setAlignmentX(Component.LEFT_ALIGNMENT);
            inspFilesListPanel.add(memHeader);
            inspFilesListPanel.add(Box.createVerticalStrut(4));
            for (String mem : activeGroup.getMembers()) {
                boolean isOnline = mem.equalsIgnoreCase(context.getUsername())
                        || (serverPeers.containsKey(mem.toLowerCase()) && serverPeers.get(mem.toLowerCase()).isOnline());
                JLabel row = new JLabel("@" + mem + (mem.equalsIgnoreCase(activeGroup.getOwner()) ? " (Chủ)" : ""));
                row.setIcon(VectorIcons.get(isOnline ? VectorIcons.Type.DOT_ONLINE : VectorIcons.Type.DOT_OFFLINE,
                        10, isOnline ? UiTheme.online() : UiTheme.textSecondary()));
                row.setFont(new Font("Segoe UI", Font.PLAIN, 12));
                row.setForeground(UiTheme.textPrimary());
                row.setAlignmentX(Component.LEFT_ALIGNMENT);
                inspFilesListPanel.add(row);
                inspFilesListPanel.add(Box.createVerticalStrut(3));
            }
            inspFilesListPanel.add(Box.createVerticalStrut(10));
        }

        List<TransferRecord> records = activeConversationKey != null
                ? sessionFilesByConv.get(activeConversationKey.toLowerCase())
                : null;
        if (records == null || records.isEmpty()) {
            JLabel empty = new JLabel("Chưa có file nào trong cuộc hội thoại này.");
            empty.setFont(new Font("Segoe UI", Font.ITALIC, 11));
            empty.setForeground(UiTheme.textSecondary());
            empty.setAlignmentX(Component.LEFT_ALIGNMENT);
            inspFilesListPanel.add(empty);
        } else {
            for (TransferRecord rec : records) {
                JButton item = new JButton(rec.getFileName() + " (" + rec.getProgressPercent() + "%)");
                item.setHorizontalAlignment(SwingConstants.LEFT);
                item.setFont(new Font("Segoe UI", Font.PLAIN, 11));
                item.setIcon(VectorIcons.getThemed(VectorIcons.Type.FOLDER, 13, UiTheme::accent));
                item.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
                item.setAlignmentX(Component.LEFT_ALIGNMENT);
                item.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                item.putClientProperty(FlatClientProperties.STYLE, "arc: 10; margin: 4,8,4,8");
                item.addActionListener(e -> openLocalFileFolder(rec.getLocalFile()));
                inspFilesListPanel.add(item);
                inspFilesListPanel.add(Box.createVerticalStrut(4));
            }
        }
        inspFilesListPanel.revalidate();
        inspFilesListPanel.repaint();
    }

    private void openLocalFileFolder(File file) {
        if (file == null) {
            return;
        }
        backgroundExecutor.submit(() -> {
            try {
                File target = file.getParentFile() != null && file.getParentFile().exists() ? file.getParentFile() : file;
                if (Desktop.isDesktopSupported()) {
                    Desktop.getDesktop().open(target);
                }
            } catch (Exception ignored) {
            }
        });
    }

    private void renderActiveConversation() {
        chatStreamPanel.removeAll();
        int viewportWidth = chatScrollPane.getViewport().getWidth();
        if (activeConversationKey != null) {
            List<JComponent> items = conversationItems.get(activeConversationKey.toLowerCase());
            if (items != null) {
                for (JComponent comp : items) {
                    if (comp instanceof ChatBubblePanel bubble) {
                        bubble.applyThemeColors();
                        bubble.updateLayoutForViewportWidth(viewportWidth);
                    } else if (comp instanceof FileCardPanel card) {
                        card.refresh();
                    }
                    chatStreamPanel.add(comp);
                }
            }
        }
        chatStreamPanel.add(Box.createVerticalGlue());
        chatStreamPanel.revalidate();
        chatStreamPanel.repaint();
        scrollToBottom();
    }

    private void relayoutVisibleBubbles() {
        int viewportWidth = chatScrollPane.getViewport().getWidth();
        if (viewportWidth <= 0) {
            return;
        }
        boolean changed = false;
        for (Component comp : chatStreamPanel.getComponents()) {
            if (comp instanceof ChatBubblePanel bubble) {
                bubble.updateLayoutForViewportWidth(viewportWidth);
                changed = true;
            }
        }
        if (changed) {
            chatStreamPanel.revalidate();
            chatStreamPanel.repaint();
        }
    }

    private void appendConversationComponent(String conversationKey, JComponent component) {
        String normKey = conversationKey.toLowerCase();
        conversationItems.computeIfAbsent(normKey, k -> new ArrayList<>()).add(component);
        if (normKey.equalsIgnoreCase(activeConversationKey)) {
            int count = chatStreamPanel.getComponentCount();
            if (count > 0 && chatStreamPanel.getComponent(count - 1) instanceof Box.Filler) {
                chatStreamPanel.remove(count - 1);
            }
            if (component instanceof ChatBubblePanel bubble) {
                bubble.updateLayoutForViewportWidth(chatScrollPane.getViewport().getWidth());
            }
            chatStreamPanel.add(component);
            chatStreamPanel.add(Box.createVerticalGlue());
            chatStreamPanel.revalidate();
            chatStreamPanel.repaint();
            scrollToBottom();
        }
    }

    private void appendSystemNotice(String conversationKey, String text) {
        JPanel noticeRow = new JPanel(new FlowLayout(FlowLayout.CENTER));
        noticeRow.setOpaque(false);
        noticeRow.setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));

        JLabel pill = new JLabel(text) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(UiTheme.pillNoticeBg());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 999, 999);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        pill.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        pill.setForeground(UiTheme.textSecondary());
        pill.setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12));
        noticeRow.add(pill);
        noticeRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        appendConversationComponent(conversationKey, noticeRow);
    }

    private void scrollToBottom() {
        SwingUtilities.invokeLater(() -> {
            JScrollBar bar = chatScrollPane.getVerticalScrollBar();
            bar.setValue(bar.getMaximum());
        });
    }

    private void sendMessage() {
        String text = messageInput.getText().trim();
        if (text.isEmpty() || activeConversationKey == null) {
            return;
        }
        if (activePeer != null && context.isBlockedEitherWayLocal(activePeer.getUsername())) {
            appendSystemNotice(activeConversationKey, "Bạn đã bị người này chặn hoặc đang chặn người này");
            return;
        }
        messageInput.setText("");

        ChatMessage msg = new ChatMessage();
        msg.setMessageId(UUID.randomUUID().toString());
        msg.setSender(context.getUsername());
        msg.setSenderDisplayName(context.getDisplayName());
        msg.setSenderAvatarColor(context.getAvatarColor());
        msg.setContent(text);
        msg.setTimestamp(System.currentTimeMillis());
        msg.setOutgoing(true);
        applyReplyMetadataAndClear(msg);

        renderedMessageIds.add(msg.getMessageId());
        int viewportWidth = chatScrollPane.getViewport().getWidth();

        if (adminSupportActive) {
            msg.setTarget("admin");
            historyManager.appendMessage(ADMIN_SUPPORT_KEY, msg);
            appendConversationComponent(ADMIN_SUPPORT_KEY, new ChatBubblePanel(msg, false, viewportWidth, this::startReplyToMessage));

            backgroundExecutor.submit(() -> {
                try {
                    serverClient.sendMessageToAdmin(text);
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> appendSystemNotice(
                            ADMIN_SUPPORT_KEY,
                            "Không thể gửi tin nhắn tới Admin: " + ex.getMessage()));
                }
            });
        } else if (publicChannelActive) {
            msg.setPublicChannel(true);
            msg.setTarget("ALL");
            historyManager.appendMessage(LocalHistoryManager.PUBLIC_CHANNEL_KEY, msg);
            appendConversationComponent(activeConversationKey, new ChatBubblePanel(msg, true, viewportWidth, this::startReplyToMessage));

            List<PeerInfo> peersSnapshot = new ArrayList<>(serverPeers.values());
            backgroundExecutor.submit(() -> {
                try {
                    peerNetwork.sendPublicChat(peersSnapshot, msg);
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> appendSystemNotice(
                            LocalHistoryManager.PUBLIC_CHANNEL_KEY,
                            "Lỗi gửi tin kênh chung: " + ex.getMessage()));
                }
            });
        } else if (activePeer != null) {
            PeerInfo target = activePeer;
            msg.setTarget(target.getUsername());
            historyManager.appendMessage(activeConversationKey, msg);
            appendConversationComponent(activeConversationKey, new ChatBubblePanel(msg, false, viewportWidth, this::startReplyToMessage));

            backgroundExecutor.submit(() -> {
                udpService.sendTypingSignal(target, null, false);
                try {
                    peerNetwork.sendPrivateChat(target, msg);
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> appendSystemNotice(
                            "peer:" + target.getUsername(),
                            "Không thể gửi trực tiếp P2P tới @" + target.getUsername() + ": " + ex.getMessage()));
                }
            });
        } else if (activeGroup != null) {
            GroupInfo group = activeGroup;
            msg.setGroupId(group.getGroupId());
            msg.setGroupName(group.getGroupName());
            historyManager.appendMessage(activeConversationKey, msg);
            appendConversationComponent(activeConversationKey, new ChatBubblePanel(msg, true, viewportWidth, this::startReplyToMessage));

            backgroundExecutor.submit(() -> {
                try {
                    List<PeerInfo> members = getGroupPeers(group);
                    peerNetwork.sendGroupChat(group.getGroupId(), group.getGroupName(), members, msg);
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> appendSystemNotice(
                            "group:" + group.getGroupId(),
                            "Lỗi gửi tin nhóm: " + ex.getMessage()));
                }
            });
        }
    }

    private void applyReplyMetadataAndClear(ChatMessage msg) {
        if (activeReplyMessage == null) {
            return;
        }
        msg.setReplyToId(activeReplyMessage.getMessageId());
        String rSender = activeReplyMessage.getSenderDisplayName() != null
                ? activeReplyMessage.getSenderDisplayName()
                : activeReplyMessage.getSender();
        msg.setReplySender(rSender);
        String preview = activeReplyMessage.getContent();
        if (preview == null || preview.isBlank()) {
            preview = activeReplyMessage.getImageName() != null ? "[Ảnh] " + activeReplyMessage.getImageName() : "Tin nhắn";
        }
        msg.setReplyPreview(preview);
        clearReplyPreview();
    }

    private void startReplyToMessage(ChatMessage msg) {
        if (msg == null || !messageInput.isEnabled()) {
            return;
        }
        this.activeReplyMessage = msg;
        String sender = msg.getSenderDisplayName() != null ? msg.getSenderDisplayName() : msg.getSender();
        String snippet = msg.getContent();
        if (snippet == null || snippet.isBlank()) {
            snippet = msg.getImageName() != null ? "[Ảnh] " + msg.getImageName() : "";
        }
        if (snippet.length() > 65) {
            snippet = snippet.substring(0, 62) + "...";
        }
        replyPreviewLabel.setText("Đang trả lời " + sender + ": " + snippet);
        replyPreviewPanel.setVisible(true);
        replyPreviewPanel.revalidate();
        messageInput.requestFocusInWindow();
    }

    private void clearReplyPreview() {
        this.activeReplyMessage = null;
        if (replyPreviewPanel != null) {
            replyPreviewPanel.setVisible(false);
        }
    }

    private void installClipboardImagePasteShortcut() {
        KeyStroke ctrlV = KeyStroke.getKeyStroke(KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK);
        Object existingKey = messageInput.getInputMap(JComponent.WHEN_FOCUSED).get(ctrlV);
        javax.swing.Action fallbackPaste = existingKey != null ? messageInput.getActionMap().get(existingKey) : null;
        messageInput.getInputMap(JComponent.WHEN_FOCUSED).put(ctrlV, "hybridp2p-smart-paste");
        messageInput.getActionMap().put("hybridp2p-smart-paste", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                try {
                    Transferable tr = Toolkit.getDefaultToolkit().getSystemClipboard().getContents(null);
                    if (tr != null && tr.isDataFlavorSupported(DataFlavor.imageFlavor)) {
                        Image img = (Image) tr.getTransferData(DataFlavor.imageFlavor);
                        if (img != null) {
                            sendPastedClipboardImage(img);
                            return;
                        }
                    }
                    if (tr != null && tr.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                        @SuppressWarnings("unchecked")
                        List<File> files = (List<File>) tr.getTransferData(DataFlavor.javaFileListFlavor);
                        if (files != null && !files.isEmpty()) {
                            File first = files.get(0);
                            if (PeerNetworkManager.isAllowedImageFilename(first.getName())) {
                                sendImageFileAsync(first);
                                return;
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
                if (fallbackPaste != null) {
                    fallbackPaste.actionPerformed(e);
                } else {
                    messageInput.paste();
                }
            }
        });
    }

    private void sendPastedClipboardImage(Image img) {
        if (activeConversationKey == null) {
            return;
        }
        backgroundExecutor.submit(() -> {
            try {
                BufferedImage bi = new BufferedImage(img.getWidth(null), img.getHeight(null), BufferedImage.TYPE_INT_ARGB);
                Graphics2D g2 = bi.createGraphics();
                g2.drawImage(img, 0, 0, null);
                g2.dispose();
                Path imagesDir = context.getImagesDir();
                Files.createDirectories(imagesDir);
                Path tmpPng = imagesDir.resolve("clip_" + System.currentTimeMillis() + ".png");
                ImageIO.write(bi, "png", tmpPng.toFile());
                sendImageFileAsync(tmpPng.toFile());
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(ClientMainFrame.this,
                        "Không thể gửi ảnh từ Clipboard: " + ex.getMessage(), "Lỗi", JOptionPane.ERROR_MESSAGE));
            }
        });
    }

    private void handleSendImageAction() {
        if (activeConversationKey == null) {
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter("Hình ảnh (.png, .jpg, .jpeg, .gif)", "png", "jpg", "jpeg", "gif"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File file = chooser.getSelectedFile();
        if (file == null || !file.isFile()) {
            return;
        }
        sendImageFileAsync(file);
    }

    private void sendImageFileAsync(File file) {
        if (activeConversationKey == null) {
            return;
        }
        if (activePeer != null && context.isBlockedEitherWayLocal(activePeer.getUsername())) {
            JOptionPane.showMessageDialog(this, "Bạn đã bị người này chặn hoặc đang chặn người này", "Bị chặn", JOptionPane.WARNING_MESSAGE);
            return;
        }
        final String convKeySnapshot = activeConversationKey;
        final boolean isPublicSnap = publicChannelActive;
        final PeerInfo peerSnap = activePeer;
        final GroupInfo groupSnap = activeGroup;
        final String caption = messageInput.getText().trim();
        if (!caption.isEmpty()) {
            messageInput.setText("");
        }

        ChatMessage replyTemplate = new ChatMessage();
        applyReplyMetadataAndClear(replyTemplate);

        backgroundExecutor.submit(() -> {
            try {
                PeerNetworkManager.validateImageFile(file);
                byte[] bytes = Files.readAllBytes(file.toPath());
                String sha256 = PeerNetworkManager.computeSha256Hex(bytes);

                ChatMessage localMsg = new ChatMessage();
                localMsg.setMessageId(UUID.randomUUID().toString());
                localMsg.setSender(context.getUsername());
                localMsg.setSenderDisplayName(context.getDisplayName());
                localMsg.setSenderAvatarColor(context.getAvatarColor());
                localMsg.setContent(caption);
                localMsg.setTimestamp(System.currentTimeMillis());
                localMsg.setOutgoing(true);
                localMsg.setReplyToId(replyTemplate.getReplyToId());
                localMsg.setReplySender(replyTemplate.getReplySender());
                localMsg.setReplyPreview(replyTemplate.getReplyPreview());
                localMsg.setImageId(UUID.randomUUID().toString());
                localMsg.setImageName(file.getName());
                localMsg.setImageSize(bytes.length);
                localMsg.setImageSha256(sha256);
                localMsg.setImageLocalPath(file.getAbsolutePath());

                boolean isGroupOrPublic = isPublicSnap || groupSnap != null;
                if (isPublicSnap) {
                    localMsg.setPublicChannel(true);
                    localMsg.setTarget("ALL");
                } else if (groupSnap != null) {
                    localMsg.setGroupId(groupSnap.getGroupId());
                    localMsg.setGroupName(groupSnap.getGroupName());
                } else if (peerSnap != null) {
                    localMsg.setTarget(peerSnap.getUsername());
                }

                SwingUtilities.invokeLater(() -> {
                    renderedMessageIds.add(localMsg.getMessageId());
                    historyManager.appendMessage(convKeySnapshot, localMsg);
                    int vw = chatScrollPane.getViewport().getWidth();
                    appendConversationComponent(convKeySnapshot, new ChatBubblePanel(localMsg, isGroupOrPublic, vw, this::startReplyToMessage));
                });

                if (isPublicSnap) {
                    peerNetwork.sendImageToPeers(new ArrayList<>(serverPeers.values()), file, localMsg);
                } else if (groupSnap != null) {
                    List<PeerInfo> members = getGroupPeers(groupSnap);
                    peerNetwork.sendImageToPeers(members, file, localMsg);
                } else if (peerSnap != null) {
                    peerNetwork.sendImageToPeer(peerSnap, file, localMsg);
                }
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> appendSystemNotice(convKeySnapshot,
                        "Không thể gửi ảnh " + file.getName() + ": " + ex.getMessage()));
            }
        });
    }

    private void ensureHistoryHydratedAsync(String convKey, boolean isGroupOrPublic) {
        if (convKey == null || !hydratedConversations.add(convKey.toLowerCase())) {
            return;
        }
        backgroundExecutor.submit(() -> {
            List<ChatMessage> stored = historyManager.getConversationMessages(convKey);
            if (stored.isEmpty()) {
                return;
            }
            SwingUtilities.invokeLater(() -> {
                String normKey = convKey.toLowerCase();
                List<JComponent> items = conversationItems.computeIfAbsent(normKey, k -> new ArrayList<>());
                int insertAt = (!items.isEmpty() && !(items.get(0) instanceof ChatBubblePanel) && !(items.get(0) instanceof FileCardPanel)) ? 1 : 0;
                int vw = chatScrollPane.getViewport().getWidth();
                int added = 0;
                for (ChatMessage m : stored) {
                    if (m.getMessageId() != null && !renderedMessageIds.add(m.getMessageId())) {
                        continue;
                    }
                    ChatBubblePanel bubble = new ChatBubblePanel(m, isGroupOrPublic, vw, this::startReplyToMessage);
                    items.add(insertAt + added, bubble);
                    added++;
                }
                if (added > 0 && normKey.equalsIgnoreCase(activeConversationKey)) {
                    renderActiveConversation();
                }
            });
        });
    }

    private void refreshPinnedCardsBadges() {
        refreshPublicCardBadge();
        if (adminSupportUnreadHolder == null) {
            return;
        }
        adminSupportUnreadHolder.removeAll();
        int unread = unreadCounts.getOrDefault(ADMIN_SUPPORT_KEY.toLowerCase(), 0);
        if (unread > 0) {
            adminSupportUnreadHolder.add(createUnreadBadge(unread));
        }
        adminSupportUnreadHolder.revalidate();
        adminSupportUnreadHolder.repaint();
        if (adminSupportTitleLabel != null) {
            adminSupportTitleLabel.setForeground(adminSupportActive ? UiTheme.accent() : UiTheme.textPrimary());
        }
        if (adminSupportCard != null) {
            adminSupportCard.repaint();
        }
    }

    private void refreshPublicCardBadge() {
        if (publicUnreadHolder == null) {
            return;
        }
        publicUnreadHolder.removeAll();
        int unread = unreadCounts.getOrDefault(LocalHistoryManager.PUBLIC_CHANNEL_KEY.toLowerCase(), 0);
        if (unread > 0) {
            publicUnreadHolder.add(createUnreadBadge(unread));
        }
        publicUnreadHolder.revalidate();
        publicUnreadHolder.repaint();
        if (publicChannelTitleLabel != null) {
            publicChannelTitleLabel.setForeground(publicChannelActive ? UiTheme.accent() : UiTheme.textPrimary());
        }
        if (publicChannelCard != null) {
            publicChannelCard.repaint();
        }
    }

    private void updateBlockedControlsState() {
        if (activePeer == null) {
            return;
        }
        boolean blockedByMe = context.isBlocked(activePeer.getUsername());
        boolean blockedEither = context.isBlockedEitherWayLocal(activePeer.getUsername());

        blockToggleBtn.setText(blockedByMe ? "Bỏ chặn" : "Chặn");
        blockToggleBtn.setIcon(VectorIcons.get(blockedByMe ? VectorIcons.Type.UNBLOCK : VectorIcons.Type.BLOCK, 14, Color.WHITE));
        blockToggleBtn.setBackground(blockedByMe ? UiTheme.online() : UiTheme.danger());
        blockToggleBtn.setForeground(Color.WHITE);

        boolean allowInteract = !blockedEither;
        sendImageHeaderBtn.setEnabled(allowInteract);
        sendFileHeaderBtn.setEnabled(allowInteract);
        callHeaderBtn.setEnabled(allowInteract);
        videoCallHeaderBtn.setEnabled(allowInteract);
        attachImageComposerBtn.setEnabled(allowInteract);
        attachComposerBtn.setEnabled(allowInteract);
        emojiComposerBtn.setEnabled(allowInteract);
        messageInput.setEnabled(allowInteract);
        sendMsgBtn.setEnabled(allowInteract);
        messageInput.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT,
                allowInteract
                        ? "Nhập tin nhắn P2P... (Enter gửi, Ctrl+V dán ảnh)"
                        : "Không thể tương tác khi đang có trạng thái chặn");
    }

    private void toggleBlockActivePeer() {
        if (activePeer == null) {
            return;
        }
        String target = activePeer.getUsername();
        boolean currentlyBlocked = context.isBlocked(target);
        if (!currentlyBlocked) {
            int ok = JOptionPane.showConfirmDialog(this,
                    "Bạn có chắc muốn chặn @" + target + "?\nHai bên sẽ không thể chat, truyền file hoặc gọi thoại cho nhau.",
                    "Xác nhận chặn", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (ok != JOptionPane.YES_OPTION) {
                return;
            }
        }
        blockToggleBtn.setEnabled(false);
        new SwingWorker<List<String>, Void>() {
            @Override
            protected List<String> doInBackground() throws Exception {
                if (currentlyBlocked) {
                    return serverClient.unblockUser(target);
                } else {
                    List<String> res = serverClient.blockUser(target);
                    peerNetwork.closePeerConnections(target);
                    return res;
                }
            }

            @Override
            protected void done() {
                blockToggleBtn.setEnabled(true);
                try {
                    get();
                    updateBlockedControlsState();
                    updateActiveHeaderSubtitle();
                    appendSystemNotice("peer:" + target,
                            currentlyBlocked
                                    ? "Đã bỏ chặn @" + target + "."
                                    : "Bạn đã chặn @" + target + ". Kết nối P2P đã được ngắt.");
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(ClientMainFrame.this,
                            "Không thể cập nhật trạng thái chặn: " + ex.getMessage(),
                            "Lỗi", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void openHistoryDialog() {
        HistorySearchDialog dlg = new HistorySearchDialog(
                this,
                historyManager,
                activeConversationKey,
                groupsById,
                clearedKey -> {
                    if (clearedKey != null) {
                        conversationItems.remove(clearedKey.toLowerCase());
                        if (clearedKey.equalsIgnoreCase(activeConversationKey)) {
                            renderActiveConversation();
                            appendSystemNotice(clearedKey, "Đã xóa lịch sử cục bộ của cuộc hội thoại này.");
                        }
                    }
                });
        dlg.setVisible(true);
    }

    private void openRoomBrowserDialog() {
        RoomBrowserDialog dlg = new RoomBrowserDialog(this, serverClient, context.getUsername(), joinedGroup -> {
            groupsById.put(joinedGroup.getGroupId(), joinedGroup);
            refreshSidebarLists();
            isUpdatingSelection = true;
            try {
                friendsList.clearSelection();
                publicChannelActive = false;
                int idx = findGroupIndex(groupsListModel, joinedGroup.getGroupId());
                if (idx >= 0) {
                    groupsList.setSelectedIndex(idx);
                }
            } finally {
                isUpdatingSelection = false;
            }
            selectGroupConversation(joinedGroup);
        });
        dlg.setVisible(true);
    }

    private void showAdminAnnouncement(String message) {
        if (announcementBanner != null && announcementLabel != null) {
            announcementLabel.setText("THÔNG BÁO HỆ THỐNG TỪ ADMIN: " + message);
            announcementBanner.setVisible(true);
            announcementBanner.revalidate();
            announcementBanner.repaint();
        }
        String targetKey = activeConversationKey != null ? activeConversationKey : LocalHistoryManager.PUBLIC_CHANNEL_KEY;
        appendSystemNotice(targetKey, "[ADMIN] " + message);
    }

    private void notifyTypingIfNeeded() {
        if (activePeer == null || messageInput.getText().isBlank()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastTypingSentMs < 1000) {
            return;
        }
        lastTypingSentMs = now;
        PeerInfo target = activePeer;
        backgroundExecutor.submit(() -> udpService.sendTypingSignal(target, null, true));
    }

    private void handleSendFileAction() {
        if (activePeer == null && activeGroup == null) {
            return;
        }
        JFileChooser chooser = new JFileChooser();
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File file = chooser.getSelectedFile();
        if (file == null || !file.isFile()) {
            return;
        }

        if (activePeer != null) {
            fileTransferManager.initiateFileSend(activePeer, file, null);
        } else if (activeGroup != null) {
            GroupInfo group = activeGroup;
            new SwingWorker<List<PeerInfo>, Void>() {
                @Override
                protected List<PeerInfo> doInBackground() throws Exception {
                    return getGroupPeers(group);
                }

                @Override
                protected void done() {
                    try {
                        int count = 0;
                        for (PeerInfo m : get()) {
                            if (m.isOnline() && !m.getUsername().equalsIgnoreCase(context.getUsername())) {
                                fileTransferManager.initiateFileSend(m, file, group.getGroupId());
                                count++;
                            }
                        }
                        if (count == 0) {
                            JOptionPane.showMessageDialog(ClientMainFrame.this,
                                    "Không có thành viên nào khác trong nhóm đang online để nhận file.");
                        }
                    } catch (Exception ex) {
                        JOptionPane.showMessageDialog(ClientMainFrame.this,
                                "Lỗi lấy danh sách thành viên nhóm: " + ex.getMessage());
                    }
                }
            }.execute();
        }
    }

    private void handleVoiceCallAction() {
        if (activePeer == null) {
            return;
        }
        PeerInfo target = serverPeers.getOrDefault(activePeer.getUsername().toLowerCase(), activePeer);
        if (!target.isOnline()) {
            JOptionPane.showMessageDialog(this, "Người dùng hiện đang offline.");
            return;
        }
        if (voiceCallManager.isInCall() || videoCallManager.isInCall() || groupVoiceCallManager.isInCall()) {
            JOptionPane.showMessageDialog(this, "Bạn đang trong một cuộc gọi khác.");
            return;
        }
        if (!voiceCallManager.startOutgoingCall(target)) {
            JOptionPane.showMessageDialog(this, "Bạn đang trong một cuộc gọi khác.");
        }
    }

    private void handleGroupVoiceCallAction() {
        if (activeGroup == null) {
            return;
        }
        boolean isMember = activeGroup.getMembers().stream().anyMatch(m -> m.equalsIgnoreCase(context.getUsername()));
        if (!isMember) {
            JOptionPane.showMessageDialog(this, "Vui lòng tham gia phòng trước khi gọi nhóm.");
            return;
        }
        if (voiceCallManager.isInCall() || videoCallManager.isInCall() || groupVoiceCallManager.isInCall()) {
            JOptionPane.showMessageDialog(this, "Bạn đang trong một cuộc gọi khác.");
            return;
        }
        groupVoiceCallManager.startGroupVoiceCall(activeGroup);
    }

    private void handleVideoCallAction() {
        if (activePeer == null) {
            return;
        }
        PeerInfo target = serverPeers.getOrDefault(activePeer.getUsername().toLowerCase(), activePeer);
        if (!target.isOnline()) {
            JOptionPane.showMessageDialog(this, "Người dùng hiện đang offline.");
            return;
        }
        if (context.isBlockedEitherWayLocal(target.getUsername())) {
            JOptionPane.showMessageDialog(this, "Bạn đã bị người này chặn hoặc đang chặn người này");
            return;
        }
        if (voiceCallManager.isInCall() || videoCallManager.isInCall() || groupVoiceCallManager.isInCall()) {
            JOptionPane.showMessageDialog(this, "Bạn đang trong một cuộc gọi khác.");
            return;
        }
        if (!videoCallManager.startOutgoingVideoCall(target)) {
            JOptionPane.showMessageDialog(this, "Không thể bắt đầu cuộc gọi Video.");
        }
    }

    private void openBenchmarkDialog() {
        List<PeerInfo> peers = new ArrayList<>(serverPeers.values());
        for (PeerInfo lan : lanDiscoveredPeers.values()) {
            if (!serverPeers.containsKey(lan.getUsername().toLowerCase())) {
                peers.add(lan);
            }
        }
        BenchmarkDialog dialog = new BenchmarkDialog(this, peerNetwork, udpService, serverClient, peers, activePeer);
        dialog.setVisible(true);
    }

    private void triggerLanScan() {
        backgroundExecutor.submit(() -> {
            udpService.sendLanDiscoveryBroadcast();
            SwingUtilities.invokeLater(() -> {
                if (activeConversationKey != null) {
                    appendSystemNotice(activeConversationKey, "Đã gửi gói UDP Broadcast quét LAN trên cổng 9998.");
                }
            });
        });
    }

    private void openCreateGroupDialog() {
        String name = JOptionPane.showInputDialog(this, "Nhập tên nhóm chat mới:", "Tạo nhóm", JOptionPane.PLAIN_MESSAGE);
        if (name == null || name.isBlank()) {
            return;
        }
        new SwingWorker<GroupInfo, Void>() {
            @Override
            protected GroupInfo doInBackground() throws Exception {
                return serverClient.createGroup(name.trim());
            }

            @Override
            protected void done() {
                try {
                    GroupInfo created = get();
                    groupsById.put(created.getGroupId(), created);
                    refreshSidebarLists();
                    isUpdatingSelection = true;
                    try {
                        friendsList.clearSelection();
                        int idx = findGroupIndex(groupsListModel, created.getGroupId());
                        if (idx >= 0) {
                            groupsList.setSelectedIndex(idx);
                        }
                    } finally {
                        isUpdatingSelection = false;
                    }
                    selectGroupConversation(created);
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(ClientMainFrame.this,
                            "Không thể tạo nhóm: " + ex.getMessage(), "Lỗi", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void toggleGroupMembership() {
        if (activeGroup == null) {
            return;
        }
        GroupInfo group = activeGroup;
        boolean isMember = group.getMembers().stream().anyMatch(m -> m.equalsIgnoreCase(context.getUsername()));
        groupMembershipBtn.setEnabled(false);
        new SwingWorker<GroupInfo, Void>() {
            @Override
            protected GroupInfo doInBackground() throws Exception {
                return isMember ? serverClient.leaveGroup(group.getGroupId()) : serverClient.joinGroup(group.getGroupId());
            }

            @Override
            protected void done() {
                groupMembershipBtn.setEnabled(true);
                try {
                    GroupInfo updated = get();
                    groupsById.put(updated.getGroupId(), updated);
                    activeGroup = updated;
                    updateGroupHeaderControls(updated);
                    refreshSidebarLists();
                    refreshInspector();
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(ClientMainFrame.this,
                            "Thao tác nhóm thất bại: " + ex.getMessage(), "Lỗi", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void openEditProfileDialog() {
        String newDisplay = JOptionPane.showInputDialog(this, "Nhập tên hiển thị mới:", context.getDisplayName());
        if (newDisplay == null || newDisplay.isBlank()) {
            return;
        }
        new SwingWorker<AuthResponse, Void>() {
            @Override
            protected AuthResponse doInBackground() throws Exception {
                return httpClient.updateProfile(context.getServerIp(), context.getSessionToken(), newDisplay.trim(), null);
            }

            @Override
            protected void done() {
                try {
                    AuthResponse res = get();
                    if (res.isSuccess()) {
                        context.setDisplayName(res.getDisplayName());
                        context.setAvatarColor(res.getAvatarColor());
                        selfAvatar.configure(context.getDisplayName(), context.getAvatarColor(), true, true);
                        selfAvatar.setToolTipText(context.getDisplayName() + " (@" + context.getUsername() + ") — Bấm để sửa hồ sơ");
                        setTitle("Hybrid P2P Messenger - " + context.getDisplayName() + " (@" + context.getUsername() + ")");
                        refreshInspector();
                    } else {
                        JOptionPane.showMessageDialog(ClientMainFrame.this, res.getMessage());
                    }
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(ClientMainFrame.this, "Lỗi cập nhật hồ sơ: " + ex.getMessage());
                }
            }
        }.execute();
    }

    private void toggleTheme() {
        boolean nextDark = !ClientThemeManager.isDarkMode();
        ClientThemeManager.applyTheme(nextDark);
        context.getConfig().setProperty("theme", nextDark ? "dark" : "light");
        backgroundExecutor.submit(() ->
                ConfigUtil.save(ClientSessionContext.CONFIG_FILE, context.getConfig(), "Hybrid P2P Client Configuration"));
    }

    private void performLogout(boolean exitApp) {
        if (closing) {
            return;
        }
        closing = true;
        UiTheme.removeThemeListener(themeListener);
        typingClearTimer.stop();
        typingPulseTimer.stop();
        voiceCallDialog.closeDialog();
        groupVoiceCallDialog.closeDialog();
        videoCallDialog.closeDialog();
        dispose();

        Thread logoutThread = new Thread(() -> {
            serverClient.logout();
            shutdownServicesOnly();
            if (exitApp) {
                System.exit(0);
            }
        }, "client-logout");
        logoutThread.start();

        if (!exitApp) {
            new ClientLoginFrame().setVisible(true);
        }
    }

    private void shutdownServicesOnly() {
        closing = true;
        SwingUtilities.invokeLater(() -> {
            typingClearTimer.stop();
            typingPulseTimer.stop();
            if (lanDiscoveryTimer != null) {
                lanDiscoveryTimer.stop();
            }
            voiceCallDialog.closeDialog();
            groupVoiceCallDialog.closeDialog();
            videoCallDialog.closeDialog();
        });
        voiceCallManager.stop();
        groupVoiceCallManager.stop();
        videoCallManager.stop();
        fileTransferManager.stop();
        udpService.stop();
        peerNetwork.stop();
        serverClient.close();
        historyManager.shutdown();
        backgroundExecutor.shutdown();
    }

    private void returnToLogin() {
        UiTheme.removeThemeListener(themeListener);
        dispose();
        new ClientLoginFrame().setVisible(true);
    }

    private class FriendCellRenderer implements ListCellRenderer<PeerInfo> {
        @Override
        public Component getListCellRendererComponent(JList<? extends PeerInfo> list, PeerInfo peer, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            boolean hovered = !isSelected && index == hoveredFriendIndex;
            JPanel outer = new JPanel(new BorderLayout());
            outer.setOpaque(false);
            outer.setBorder(BorderFactory.createEmptyBorder(3, 2, 3, 2));

            JPanel card = new JPanel(new BorderLayout(10, 0)) {
                @Override
                protected void paintComponent(Graphics g) {
                    if (isSelected || hovered) {
                        Graphics2D g2 = (Graphics2D) g.create();
                        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        g2.setColor(isSelected ? UiTheme.selectedRowBg() : UiTheme.hoverRowBg());
                        g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                        g2.dispose();
                    }
                }
            };
            card.setOpaque(false);
            card.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

            AvatarPanel avatar = new AvatarPanel(40);
            avatar.setRingColor(isSelected ? UiTheme.selectedRowBg() : (hovered ? UiTheme.hoverRowBg() : UiTheme.sidebarBg()));
            avatar.configure(peer.getEffectiveDisplayName(), peer.getAvatarColor(), true, peer.isOnline());
            card.add(avatar, BorderLayout.WEST);

            JPanel info = new JPanel();
            info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
            info.setOpaque(false);

            String title = peer.getEffectiveDisplayName() + (peer.isLanDiscovered() ? " [LAN]" : "");
            JLabel nameLbl = new JLabel(title);
            nameLbl.setFont(new Font("Segoe UI", Font.BOLD, 13));
            nameLbl.setForeground(isSelected ? UiTheme.accent() : UiTheme.textPrimary());

            JLabel subLbl = new JLabel("@" + peer.getUsername() + " • " + peer.getIp() + ":" + peer.getTcpPort());
            subLbl.setFont(new Font("Segoe UI", Font.PLAIN, 11));
            subLbl.setForeground(UiTheme.textSecondary());

            info.add(nameLbl);
            info.add(Box.createVerticalStrut(2));
            info.add(subLbl);
            card.add(info, BorderLayout.CENTER);

            int unread = unreadCounts.getOrDefault(("peer:" + peer.getUsername()).toLowerCase(), 0);
            if (unread > 0) {
                card.add(createUnreadBadge(unread), BorderLayout.EAST);
            }
            outer.add(card, BorderLayout.CENTER);
            return outer;
        }
    }

    private class GroupCellRenderer implements ListCellRenderer<GroupInfo> {
        @Override
        public Component getListCellRendererComponent(JList<? extends GroupInfo> list, GroupInfo group, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            boolean hovered = !isSelected && index == hoveredGroupIndex;
            JPanel outer = new JPanel(new BorderLayout());
            outer.setOpaque(false);
            outer.setBorder(BorderFactory.createEmptyBorder(3, 2, 3, 2));

            JPanel card = new JPanel(new BorderLayout(10, 0)) {
                @Override
                protected void paintComponent(Graphics g) {
                    if (isSelected || hovered) {
                        Graphics2D g2 = (Graphics2D) g.create();
                        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        g2.setColor(isSelected ? UiTheme.selectedRowBg() : UiTheme.hoverRowBg());
                        g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                        g2.dispose();
                    }
                }
            };
            card.setOpaque(false);
            card.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

            AvatarPanel avatar = new AvatarPanel(40);
            avatar.configure(group.getGroupName(), "#7C3AED");
            card.add(avatar, BorderLayout.WEST);

            boolean isMember = group.getMembers().stream().anyMatch(m -> m.equalsIgnoreCase(context.getUsername()));
            JPanel info = new JPanel();
            info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
            info.setOpaque(false);

            JLabel nameLbl = new JLabel(group.getGroupName());
            nameLbl.setFont(new Font("Segoe UI", Font.BOLD, 13));
            nameLbl.setForeground(isSelected ? UiTheme.accent() : UiTheme.textPrimary());

            JLabel subLbl = new JLabel(group.getMembers().size() + " thành viên • " + (isMember ? "Đã tham gia" : "Chưa tham gia"));
            subLbl.setFont(new Font("Segoe UI", Font.PLAIN, 11));
            subLbl.setForeground(UiTheme.textSecondary());

            info.add(nameLbl);
            info.add(Box.createVerticalStrut(2));
            info.add(subLbl);
            card.add(info, BorderLayout.CENTER);

            int unread = unreadCounts.getOrDefault(("group:" + group.getGroupId()).toLowerCase(), 0);
            if (unread > 0) {
                card.add(createUnreadBadge(unread), BorderLayout.EAST);
            }
            outer.add(card, BorderLayout.CENTER);
            return outer;
        }
    }

    private JPanel createUnreadBadge(int unread) {
        JPanel holder = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 10));
        holder.setOpaque(false);
        JLabel badge = new JLabel(unread > 99 ? "99+" : String.valueOf(unread), SwingConstants.CENTER) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(UiTheme.danger());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 999, 999);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        badge.setForeground(Color.WHITE);
        badge.setFont(new Font("Segoe UI", Font.BOLD, 11));
        badge.setBorder(BorderFactory.createEmptyBorder(2, 7, 2, 7));
        holder.add(badge);
        return holder;
    }
}
