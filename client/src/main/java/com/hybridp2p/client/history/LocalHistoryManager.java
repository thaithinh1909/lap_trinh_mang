package com.hybridp2p.client.history;

import com.google.gson.reflect.TypeToken;
import com.hybridp2p.common.model.ChatMessage;
import com.hybridp2p.common.util.GsonUtil;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Thread-safe persistent local P2P chat history store saved to client-data/history_<username>.json.
 * Disk writes run asynchronously on a dedicated background writer thread (off Swing EDT).
 */
public class LocalHistoryManager {

    public static final String PUBLIC_CHANNEL_KEY = "public:__ALL__";
    private static final int MAX_MESSAGES_PER_CONVERSATION = 500;
    private static final Type HISTORY_MAP_TYPE = new TypeToken<Map<String, List<ChatMessage>>>() {}.getType();

    private final Path historyFile;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final Map<String, List<ChatMessage>> conversations = new LinkedHashMap<>();
    private final ExecutorService writeExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "local-history-writer");
        t.setDaemon(true);
        return t;
    });
    private final java.util.concurrent.CompletableFuture<Void> loadedFuture = new java.util.concurrent.CompletableFuture<>();

    public LocalHistoryManager(Path baseDir, String username) throws IOException {
        String safeUser = (username == null || username.isBlank()) ? "default" : username.trim().replaceAll("[^a-zA-Z0-9._-]", "_");
        Files.createDirectories(baseDir);
        this.historyFile = baseDir.resolve("history_" + safeUser + ".json");
        writeExecutor.submit(() -> {
            try {
                loadFromDisk();
                loadedFuture.complete(null);
            } catch (Throwable t) {
                loadedFuture.completeExceptionally(t);
            }
        });
    }

    public void awaitLoaded() {
        try {
            loadedFuture.get(5, TimeUnit.SECONDS);
        } catch (Exception ignored) {
        }
    }

    private void loadFromDisk() throws IOException {
        lock.writeLock().lock();
        try {
            if (Files.exists(historyFile)) {
                String json = Files.readString(historyFile, StandardCharsets.UTF_8);
                if (!json.isBlank()) {
                    Map<String, List<ChatMessage>> loaded = GsonUtil.fromJson(json, HISTORY_MAP_TYPE);
                    if (loaded != null) {
                        for (Map.Entry<String, List<ChatMessage>> entry : loaded.entrySet()) {
                            if (entry.getKey() == null || entry.getValue() == null) {
                                continue;
                            }
                            List<ChatMessage> merged = new ArrayList<>(entry.getValue());
                            List<ChatMessage> existing = conversations.get(entry.getKey());
                            if (existing != null) {
                                for (ChatMessage liveMsg : existing) {
                                    boolean dup = false;
                                    if (liveMsg.getMessageId() != null) {
                                        for (ChatMessage diskMsg : merged) {
                                            if (liveMsg.getMessageId().equals(diskMsg.getMessageId())) {
                                                dup = true;
                                                break;
                                            }
                                        }
                                    }
                                    if (!dup) {
                                        merged.add(liveMsg);
                                    }
                                }
                            }
                            conversations.put(entry.getKey(), merged);
                        }
                    }
                }
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    public void appendMessage(String conversationKey, ChatMessage message) {
        if (conversationKey == null || conversationKey.isBlank() || message == null) {
            return;
        }
        lock.writeLock().lock();
        try {
            List<ChatMessage> list = conversations.computeIfAbsent(conversationKey, k -> new ArrayList<>());
            if (message.getMessageId() != null) {
                for (ChatMessage existing : list) {
                    if (message.getMessageId().equals(existing.getMessageId())) {
                        return;
                    }
                }
            }
            list.add(message);
            if (list.size() > MAX_MESSAGES_PER_CONVERSATION) {
                list.remove(0);
            }
        } finally {
            lock.writeLock().unlock();
        }
        scheduleSave();
    }

    public void recordSystemOrFileSummary(String conversationKey, String sender, String summaryText, long timestamp) {
        if (conversationKey == null || summaryText == null || summaryText.isBlank()) {
            return;
        }
        ChatMessage note = new ChatMessage();
        note.setMessageId("note-" + java.util.UUID.randomUUID());
        note.setSender(sender != null ? sender : "SYSTEM");
        note.setSenderDisplayName(sender != null ? sender : "Hệ thống");
        note.setContent(summaryText);
        note.setTimestamp(timestamp > 0 ? timestamp : System.currentTimeMillis());
        note.setOutgoing(false);
        appendMessage(conversationKey, note);
    }

    public List<ChatMessage> getConversationMessages(String conversationKey) {
        if (conversationKey == null) {
            return Collections.emptyList();
        }
        awaitLoaded();
        lock.readLock().lock();
        try {
            List<ChatMessage> list = conversations.get(conversationKey);
            return list == null ? Collections.emptyList() : new ArrayList<>(list);
        } finally {
            lock.readLock().unlock();
        }
    }

    public List<String> getConversationKeys() {
        lock.readLock().lock();
        try {
            return new ArrayList<>(conversations.keySet());
        } finally {
            lock.readLock().unlock();
        }
    }

    public List<HistorySearchHit> search(String conversationKeyOrNull, String keyword) {
        awaitLoaded();
        String q = keyword == null ? "" : keyword.trim().toLowerCase();
        List<HistorySearchHit> hits = new ArrayList<>();
        lock.readLock().lock();
        try {
            for (Map.Entry<String, List<ChatMessage>> entry : conversations.entrySet()) {
                String key = entry.getKey();
                if (conversationKeyOrNull != null && !conversationKeyOrNull.isBlank() && !conversationKeyOrNull.equals(key)) {
                    continue;
                }
                for (ChatMessage msg : entry.getValue()) {
                    if (q.isEmpty() || matchesKeyword(msg, q)) {
                        hits.add(new HistorySearchHit(key, msg));
                    }
                }
            }
        } finally {
            lock.readLock().unlock();
        }
        hits.sort((a, b) -> Long.compare(b.getMessage().getTimestamp(), a.getMessage().getTimestamp()));
        return hits;
    }

    private boolean matchesKeyword(ChatMessage msg, String q) {
        if (msg.getContent() != null && msg.getContent().toLowerCase().contains(q)) {
            return true;
        }
        if (msg.getSender() != null && msg.getSender().toLowerCase().contains(q)) {
            return true;
        }
        if (msg.getSenderDisplayName() != null && msg.getSenderDisplayName().toLowerCase().contains(q)) {
            return true;
        }
        if (msg.getImageName() != null && msg.getImageName().toLowerCase().contains(q)) {
            return true;
        }
        return msg.getReplyPreview() != null && msg.getReplyPreview().toLowerCase().contains(q);
    }

    public void clearConversation(String conversationKey) {
        if (conversationKey == null) {
            return;
        }
        lock.writeLock().lock();
        try {
            conversations.remove(conversationKey);
        } finally {
            lock.writeLock().unlock();
        }
        scheduleSave();
    }

    public void exportToTextFile(Path outputFile, String conversationKeyOrNull, String keyword) throws IOException {
        List<HistorySearchHit> hits = search(conversationKeyOrNull, keyword);
        Collections.reverse(hits); // chronological order in exported text
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        StringBuilder sb = new StringBuilder();
        sb.append("=== HYBRID P2P CHAT HISTORY EXPORT ===\n");
        sb.append("Generated: ").append(fmt.format(new Date())).append("\n\n");
        for (HistorySearchHit hit : hits) {
            ChatMessage m = hit.getMessage();
            String who = m.getSenderDisplayName() != null ? m.getSenderDisplayName() : m.getSender();
            sb.append("[").append(fmt.format(new Date(m.getTimestamp()))).append("] ");
            sb.append("[").append(hit.getConversationKey()).append("] ");
            sb.append(who).append(": ");
            if (m.getImageName() != null) {
                sb.append("[Image: ").append(m.getImageName()).append("] ");
            }
            if (m.getContent() != null && !m.getContent().isBlank()) {
                sb.append(m.getContent());
            }
            sb.append("\n");
        }
        if (outputFile.getParent() != null) {
            Files.createDirectories(outputFile.getParent());
        }
        Files.writeString(outputFile, sb.toString(), StandardCharsets.UTF_8);
    }

    private void scheduleSave() {
        writeExecutor.submit(this::flushToDiskNow);
    }

    public void flushToDiskNow() {
        Map<String, List<ChatMessage>> snapshot = new LinkedHashMap<>();
        lock.readLock().lock();
        try {
            for (Map.Entry<String, List<ChatMessage>> entry : conversations.entrySet()) {
                snapshot.put(entry.getKey(), new ArrayList<>(entry.getValue()));
            }
        } finally {
            lock.readLock().unlock();
        }
        try {
            if (historyFile.getParent() != null) {
                Files.createDirectories(historyFile.getParent());
            }
            Path tmp = historyFile.resolveSibling(historyFile.getFileName() + ".tmp");
            Files.writeString(tmp, GsonUtil.toJson(snapshot), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, historyFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, historyFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ignored) {
        }
    }

    public void shutdown() {
        flushToDiskNow();
        writeExecutor.shutdown();
        try {
            writeExecutor.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    public static class HistorySearchHit {
        private final String conversationKey;
        private final ChatMessage message;

        public HistorySearchHit(String conversationKey, ChatMessage message) {
            this.conversationKey = conversationKey;
            this.message = message;
        }

        public String getConversationKey() {
            return conversationKey;
        }

        public ChatMessage getMessage() {
            return message;
        }
    }
}
