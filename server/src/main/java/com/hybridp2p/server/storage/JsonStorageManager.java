package com.hybridp2p.server.storage;

import com.google.gson.reflect.TypeToken;
import com.hybridp2p.common.model.AdminChatMessage;
import com.hybridp2p.common.model.GroupInfo;
import com.hybridp2p.common.model.UserAccount;
import com.hybridp2p.common.util.GsonUtil;
import com.hybridp2p.common.util.SecurityUtil;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Thread-safe persistent JSON storage backed by ReentrantReadWriteLock for users, admins, and groups.
 */
public class JsonStorageManager {

    private static final Type USER_LIST_TYPE = new TypeToken<List<UserAccount>>() {}.getType();
    private static final Type GROUP_LIST_TYPE = new TypeToken<List<GroupInfo>>() {}.getType();
    private static final Type BLOCK_MAP_TYPE = new TypeToken<Map<String, List<String>>>() {}.getType();
    private static final Type ADMIN_MSG_LIST_TYPE = new TypeToken<List<AdminChatMessage>>() {}.getType();

    private final Path dataDir;
    private final Path usersFile;
    private final Path adminFile;
    private final Path groupsFile;
    private final Path blocksFile;
    private final Path adminMessagesFile;

    private final ReentrantReadWriteLock usersLock = new ReentrantReadWriteLock();
    private final ReentrantReadWriteLock adminLock = new ReentrantReadWriteLock();
    private final ReentrantReadWriteLock groupsLock = new ReentrantReadWriteLock();
    private final ReentrantReadWriteLock blocksLock = new ReentrantReadWriteLock();
    private final ReentrantReadWriteLock adminMessagesLock = new ReentrantReadWriteLock();

    private final Map<String, UserAccount> users = new LinkedHashMap<>();
    private final Map<String, UserAccount> admins = new LinkedHashMap<>();
    private final Map<String, GroupInfo> groups = new LinkedHashMap<>();
    private final Map<String, java.util.LinkedHashSet<String>> blocks = new LinkedHashMap<>();
    private final List<AdminChatMessage> adminMessages = new ArrayList<>();

    public JsonStorageManager(Path dataDir) throws IOException {
        this.dataDir = dataDir;
        this.usersFile = dataDir.resolve("users.json");
        this.adminFile = dataDir.resolve("admin.json");
        this.groupsFile = dataDir.resolve("groups.json");
        this.blocksFile = dataDir.resolve("blocks.json");
        this.adminMessagesFile = dataDir.resolve("admin_messages.json");
        init();
    }

    private void init() throws IOException {
        Files.createDirectories(dataDir);
        loadUsers();
        loadOrInitAdmins();
        loadGroups();
        loadBlocks();
        loadAdminMessages();
    }

    private void loadUsers() throws IOException {
        usersLock.writeLock().lock();
        try {
            users.clear();
            if (Files.exists(usersFile)) {
                String json = Files.readString(usersFile, StandardCharsets.UTF_8);
                if (!json.isBlank()) {
                    List<UserAccount> list = GsonUtil.fromJson(json, USER_LIST_TYPE);
                    if (list != null) {
                        for (UserAccount acc : list) {
                            if (acc != null && acc.getUsername() != null) {
                                users.put(acc.getUsername().toLowerCase(), acc);
                            }
                        }
                    }
                }
            } else {
                writeJsonAtomic(usersFile, new ArrayList<UserAccount>());
            }
        } finally {
            usersLock.writeLock().unlock();
        }
    }

    private void loadOrInitAdmins() throws IOException {
        adminLock.writeLock().lock();
        try {
            admins.clear();
            if (Files.exists(adminFile)) {
                String json = Files.readString(adminFile, StandardCharsets.UTF_8);
                if (!json.isBlank()) {
                    List<UserAccount> list = GsonUtil.fromJson(json, USER_LIST_TYPE);
                    if (list != null) {
                        for (UserAccount acc : list) {
                            if (acc != null && acc.getUsername() != null) {
                                admins.put(acc.getUsername().toLowerCase(), acc);
                            }
                        }
                    }
                }
            }
            if (admins.isEmpty()) {
                String salt = SecurityUtil.generateSalt();
                String hash = SecurityUtil.hashPasswordPBKDF2("admin123", salt);
                UserAccount defaultAdmin = new UserAccount("admin", "Administrator", "#4F46E5", hash, salt);
                admins.put("admin", defaultAdmin);
                writeJsonAtomic(adminFile, new ArrayList<>(admins.values()));
            }
        } finally {
            adminLock.writeLock().unlock();
        }
    }

    private void loadGroups() throws IOException {
        groupsLock.writeLock().lock();
        try {
            groups.clear();
            if (Files.exists(groupsFile)) {
                String json = Files.readString(groupsFile, StandardCharsets.UTF_8);
                if (!json.isBlank()) {
                    List<GroupInfo> list = GsonUtil.fromJson(json, GROUP_LIST_TYPE);
                    if (list != null) {
                        for (GroupInfo group : list) {
                            if (group != null && group.getGroupId() != null) {
                                groups.put(group.getGroupId(), group);
                            }
                        }
                    }
                }
            } else {
                writeJsonAtomic(groupsFile, new ArrayList<GroupInfo>());
            }
        } finally {
            groupsLock.writeLock().unlock();
        }
    }

    private void loadBlocks() throws IOException {
        blocksLock.writeLock().lock();
        try {
            blocks.clear();
            if (Files.exists(blocksFile)) {
                String json = Files.readString(blocksFile, StandardCharsets.UTF_8);
                if (!json.isBlank()) {
                    Map<String, List<String>> raw = GsonUtil.fromJson(json, BLOCK_MAP_TYPE);
                    if (raw != null) {
                        for (Map.Entry<String, List<String>> entry : raw.entrySet()) {
                            if (entry.getKey() == null || entry.getKey().isBlank() || entry.getValue() == null) {
                                continue;
                            }
                            java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
                            for (String target : entry.getValue()) {
                                if (target != null && !target.isBlank()) {
                                    set.add(target.trim().toLowerCase());
                                }
                            }
                            if (!set.isEmpty()) {
                                blocks.put(entry.getKey().trim().toLowerCase(), set);
                            }
                        }
                    }
                }
            } else {
                writeJsonAtomic(blocksFile, new LinkedHashMap<String, List<String>>());
            }
        } finally {
            blocksLock.writeLock().unlock();
        }
    }

    private void saveBlocksLocked() throws IOException {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (Map.Entry<String, java.util.LinkedHashSet<String>> entry : blocks.entrySet()) {
            if (!entry.getValue().isEmpty()) {
                out.put(entry.getKey(), new ArrayList<>(entry.getValue()));
            }
        }
        writeJsonAtomic(blocksFile, out);
    }

    public boolean blockUser(String blocker, String target) throws IOException {
        if (blocker == null || blocker.isBlank() || target == null || target.isBlank()) {
            return false;
        }
        String blockerKey = blocker.trim().toLowerCase();
        String targetKey = target.trim().toLowerCase();
        if (blockerKey.equals(targetKey)) {
            return false;
        }
        blocksLock.writeLock().lock();
        try {
            java.util.LinkedHashSet<String> set = blocks.computeIfAbsent(blockerKey, k -> new java.util.LinkedHashSet<>());
            boolean added = set.add(targetKey);
            if (added) {
                saveBlocksLocked();
            }
            return true;
        } finally {
            blocksLock.writeLock().unlock();
        }
    }

    public boolean unblockUser(String blocker, String target) throws IOException {
        if (blocker == null || blocker.isBlank() || target == null || target.isBlank()) {
            return false;
        }
        String blockerKey = blocker.trim().toLowerCase();
        String targetKey = target.trim().toLowerCase();
        blocksLock.writeLock().lock();
        try {
            java.util.LinkedHashSet<String> set = blocks.get(blockerKey);
            if (set == null || !set.remove(targetKey)) {
                return false;
            }
            if (set.isEmpty()) {
                blocks.remove(blockerKey);
            }
            saveBlocksLocked();
            return true;
        } finally {
            blocksLock.writeLock().unlock();
        }
    }

    public List<String> getBlockedUsers(String blocker) {
        if (blocker == null || blocker.isBlank()) {
            return Collections.emptyList();
        }
        String blockerKey = blocker.trim().toLowerCase();
        blocksLock.readLock().lock();
        try {
            java.util.LinkedHashSet<String> set = blocks.get(blockerKey);
            return set == null ? Collections.emptyList() : new ArrayList<>(set);
        } finally {
            blocksLock.readLock().unlock();
        }
    }

    public boolean isBlocked(String blocker, String target) {
        if (blocker == null || target == null) {
            return false;
        }
        String blockerKey = blocker.trim().toLowerCase();
        String targetKey = target.trim().toLowerCase();
        blocksLock.readLock().lock();
        try {
            java.util.LinkedHashSet<String> set = blocks.get(blockerKey);
            return set != null && set.contains(targetKey);
        } finally {
            blocksLock.readLock().unlock();
        }
    }

    public boolean isBlockedEitherWay(String userA, String userB) {
        return isBlocked(userA, userB) || isBlocked(userB, userA);
    }

    public int getTotalBlockCount() {
        blocksLock.readLock().lock();
        try {
            int count = 0;
            for (java.util.LinkedHashSet<String> set : blocks.values()) {
                count += set.size();
            }
            return count;
        } finally {
            blocksLock.readLock().unlock();
        }
    }

    private void loadAdminMessages() throws IOException {
        adminMessagesLock.writeLock().lock();
        try {
            adminMessages.clear();
            if (Files.exists(adminMessagesFile)) {
                String json = Files.readString(adminMessagesFile, StandardCharsets.UTF_8);
                if (!json.isBlank()) {
                    List<AdminChatMessage> loaded = GsonUtil.fromJson(json, ADMIN_MSG_LIST_TYPE);
                    if (loaded != null) {
                        for (AdminChatMessage msg : loaded) {
                            if (msg != null && msg.getContent() != null) {
                                adminMessages.add(msg);
                            }
                        }
                    }
                }
            } else {
                writeJsonAtomic(adminMessagesFile, new ArrayList<AdminChatMessage>());
            }
        } finally {
            adminMessagesLock.writeLock().unlock();
        }
    }

    public AdminChatMessage saveAdminMessage(String sender, String receiver, String content, boolean fromAdmin) throws IOException {
        if (sender == null || sender.isBlank() || receiver == null || receiver.isBlank() || content == null || content.isBlank()) {
            throw new IllegalArgumentException("Sender, receiver, and content must not be empty");
        }
        AdminChatMessage msg = new AdminChatMessage(
                UUID.randomUUID().toString(),
                sender.trim(),
                receiver.trim(),
                content.trim(),
                System.currentTimeMillis(),
                fromAdmin
        );
        adminMessagesLock.writeLock().lock();
        try {
            adminMessages.add(msg);
            while (adminMessages.size() > 2000) {
                adminMessages.remove(0);
            }
            writeJsonAtomic(adminMessagesFile, adminMessages);
            return msg;
        } finally {
            adminMessagesLock.writeLock().unlock();
        }
    }

    public List<AdminChatMessage> getAllAdminMessages() {
        adminMessagesLock.readLock().lock();
        try {
            return new ArrayList<>(adminMessages);
        } finally {
            adminMessagesLock.readLock().unlock();
        }
    }

    public UserAccount registerUser(String username, String displayName, String password) throws IOException {
        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            throw new IllegalArgumentException("Username and password must not be empty");
        }
        String normalized = username.trim();
        if (!normalized.matches("^[a-zA-Z0-9._-]{3,32}$")) {
            throw new IllegalArgumentException("Username must be 3-32 characters (letters, digits, ., _, -)");
        }
        String key = normalized.toLowerCase();

        usersLock.writeLock().lock();
        try {
            if (users.containsKey(key)) {
                return null; // Already exists
            }
            String effectiveDisplay = (displayName != null && !displayName.isBlank()) ? displayName.trim() : normalized;
            String salt = SecurityUtil.generateSalt();
            String hash = SecurityUtil.hashPasswordPBKDF2(password, salt);
            String avatarColor = SecurityUtil.generateAvatarColor(normalized);
            UserAccount account = new UserAccount(normalized, effectiveDisplay, avatarColor, hash, salt);
            users.put(key, account);
            writeJsonAtomic(usersFile, new ArrayList<>(users.values()));
            return copyAccount(account);
        } finally {
            usersLock.writeLock().unlock();
        }
    }

    public UserAccount authenticateUser(String username, String password) {
        if (username == null || password == null) {
            return null;
        }
        usersLock.readLock().lock();
        try {
            UserAccount account = users.get(username.trim().toLowerCase());
            if (account == null) {
                return null;
            }
            if (SecurityUtil.verifyPassword(password, account.getSalt(), account.getPasswordHash())) {
                return copyAccount(account);
            }
            return null;
        } finally {
            usersLock.readLock().unlock();
        }
    }

    public UserAccount updateUserProfile(String username, String newDisplayName, String newAvatarColor) throws IOException {
        if (username == null) {
            return null;
        }
        usersLock.writeLock().lock();
        try {
            UserAccount account = users.get(username.trim().toLowerCase());
            if (account == null) {
                return null;
            }
            if (newDisplayName != null && !newDisplayName.isBlank()) {
                account.setDisplayName(newDisplayName.trim());
            }
            if (newAvatarColor != null && !newAvatarColor.isBlank()) {
                account.setAvatarColor(newAvatarColor.trim());
            }
            writeJsonAtomic(usersFile, new ArrayList<>(users.values()));
            return copyAccount(account);
        } finally {
            usersLock.writeLock().unlock();
        }
    }

    public UserAccount getUser(String username) {
        if (username == null) {
            return null;
        }
        usersLock.readLock().lock();
        try {
            UserAccount acc = users.get(username.trim().toLowerCase());
            return acc != null ? copyAccount(acc) : null;
        } finally {
            usersLock.readLock().unlock();
        }
    }

    public int getTotalUserCount() {
        usersLock.readLock().lock();
        try {
            return users.size();
        } finally {
            usersLock.readLock().unlock();
        }
    }

    public List<String> getAllRegisteredUsernames() {
        usersLock.readLock().lock();
        try {
            List<String> list = new ArrayList<>();
            for (UserAccount acc : users.values()) {
                list.add(acc.getUsername());
            }
            return list;
        } finally {
            usersLock.readLock().unlock();
        }
    }

    public boolean authenticateAdmin(String username, String password) {
        if (username == null || password == null) {
            return false;
        }
        adminLock.readLock().lock();
        try {
            UserAccount admin = admins.get(username.trim().toLowerCase());
            if (admin == null) {
                return false;
            }
            return SecurityUtil.verifyPassword(password, admin.getSalt(), admin.getPasswordHash());
        } finally {
            adminLock.readLock().unlock();
        }
    }

    public GroupInfo createGroup(String groupName, String ownerUsername) throws IOException {
        if (groupName == null || groupName.isBlank()) {
            throw new IllegalArgumentException("Group name must not be empty");
        }
        groupsLock.writeLock().lock();
        try {
            String groupId = "grp-" + UUID.randomUUID().toString().substring(0, 8);
            List<String> members = new ArrayList<>();
            members.add(ownerUsername);
            GroupInfo group = new GroupInfo(groupId, groupName.trim(), ownerUsername, members, System.currentTimeMillis());
            groups.put(groupId, group);
            writeJsonAtomic(groupsFile, new ArrayList<>(groups.values()));
            return copyGroup(group);
        } finally {
            groupsLock.writeLock().unlock();
        }
    }

    public GroupInfo joinGroup(String groupId, String username) throws IOException {
        groupsLock.writeLock().lock();
        try {
            GroupInfo group = groups.get(groupId);
            if (group == null) {
                return null;
            }
            boolean exists = group.getMembers().stream().anyMatch(m -> m.equalsIgnoreCase(username));
            if (!exists) {
                group.getMembers().add(username);
                writeJsonAtomic(groupsFile, new ArrayList<>(groups.values()));
            }
            return copyGroup(group);
        } finally {
            groupsLock.writeLock().unlock();
        }
    }

    public GroupInfo leaveGroup(String groupId, String username) throws IOException {
        groupsLock.writeLock().lock();
        try {
            GroupInfo group = groups.get(groupId);
            if (group == null) {
                return null;
            }
            group.getMembers().removeIf(m -> m.equalsIgnoreCase(username));
            writeJsonAtomic(groupsFile, new ArrayList<>(groups.values()));
            return copyGroup(group);
        } finally {
            groupsLock.writeLock().unlock();
        }
    }

    public GroupInfo getGroup(String groupId) {
        groupsLock.readLock().lock();
        try {
            GroupInfo g = groups.get(groupId);
            return g != null ? copyGroup(g) : null;
        } finally {
            groupsLock.readLock().unlock();
        }
    }

    public List<GroupInfo> getAllGroups() {
        groupsLock.readLock().lock();
        try {
            List<GroupInfo> result = new ArrayList<>();
            for (GroupInfo g : groups.values()) {
                result.add(copyGroup(g));
            }
            return result;
        } finally {
            groupsLock.readLock().unlock();
        }
    }

    public int getTotalGroupCount() {
        groupsLock.readLock().lock();
        try {
            return groups.size();
        } finally {
            groupsLock.readLock().unlock();
        }
    }

    private UserAccount copyAccount(UserAccount src) {
        return new UserAccount(src.getUsername(), src.getDisplayName(), src.getAvatarColor(), src.getPasswordHash(), src.getSalt());
    }

    private GroupInfo copyGroup(GroupInfo src) {
        return new GroupInfo(src.getGroupId(), src.getGroupName(), src.getOwner(),
                Collections.unmodifiableList(new ArrayList<>(src.getMembers())), src.getCreatedAt());
    }

    private void writeJsonAtomic(Path target, Object data) throws IOException {
        String json = GsonUtil.toPrettyJson(data);
        Path tmp = target.resolveSibling(target.getFileName().toString() + ".tmp");
        Files.writeString(tmp, json, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
