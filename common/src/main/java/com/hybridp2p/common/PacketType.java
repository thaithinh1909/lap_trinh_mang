package com.hybridp2p.common;

/**
 * Logical command and push notification types carried inside TCP JSON frames.
 */
public final class PacketType {

    private PacketType() {
    }

    // Client <-> Server TCP Control Commands
    public static final String AUTH_REGISTER_ONLINE = "AUTH_REGISTER_ONLINE";
    public static final String GET_ONLINE_USERS = "GET_ONLINE_USERS";
    public static final String VERIFY_PEER_TOKEN = "VERIFY_PEER_TOKEN";
    public static final String CREATE_GROUP = "CREATE_GROUP";
    public static final String JOIN_GROUP = "JOIN_GROUP";
    public static final String LEAVE_GROUP = "LEAVE_GROUP";
    public static final String GET_GROUPS = "GET_GROUPS";
    public static final String GET_GROUP_MEMBERS = "GET_GROUP_MEMBERS";
    public static final String LOGOUT = "LOGOUT";
    public static final String RESPONSE = "RESPONSE";

    // Server -> Client Async Push Notifications
    public static final String ONLINE_LIST_UPDATE = "ONLINE_LIST_UPDATE";
    public static final String GROUP_LIST_UPDATE = "GROUP_LIST_UPDATE";
    public static final String FORCE_KICK = "FORCE_KICK";
    public static final String PEER_KICKED_NOTICE = "PEER_KICKED_NOTICE";

    // Peer <-> Peer Handshake & Chat
    public static final String PEER_HANDSHAKE = "PEER_HANDSHAKE";
    public static final String PEER_HANDSHAKE_ACK = "PEER_HANDSHAKE_ACK";
    public static final String CHAT_PRIVATE = "CHAT_PRIVATE";
    public static final String CHAT_GROUP = "CHAT_GROUP";
    public static final String CHAT_ACK = "CHAT_ACK";

    // Peer <-> Peer File Transfer Control
    public static final String FILE_OFFER = "FILE_OFFER";
    public static final String FILE_ACCEPT = "FILE_ACCEPT";
    public static final String FILE_REJECT = "FILE_REJECT";
    public static final String FILE_PAUSE = "FILE_PAUSE";
    public static final String FILE_RESUME = "FILE_RESUME";
    public static final String FILE_RESUME_REQUEST = "FILE_RESUME_REQUEST";
    public static final String FILE_RESUME_RESPONSE = "FILE_RESUME_RESPONSE";
    public static final String FILE_COMPLETE = "FILE_COMPLETE";
    public static final String FILE_VERIFY_RESULT = "FILE_VERIFY_RESULT";
    public static final String FILE_CANCEL = "FILE_CANCEL";

    // Peer <-> Peer Voice Call Signaling
    public static final String CALL_INVITE = "CALL_INVITE";
    public static final String CALL_ACCEPT = "CALL_ACCEPT";
    public static final String CALL_REJECT = "CALL_REJECT";
    public static final String CALL_END = "CALL_END";

    // Peer <-> Peer Benchmark
    public static final String BENCHMARK_PING = "BENCHMARK_PING";
    public static final String BENCHMARK_PONG = "BENCHMARK_PONG";
    public static final String BENCHMARK_THROUGHPUT_START = "BENCHMARK_THROUGHPUT_START";
    public static final String BENCHMARK_THROUGHPUT_END = "BENCHMARK_THROUGHPUT_END";
    public static final String BENCHMARK_THROUGHPUT_ACK = "BENCHMARK_THROUGHPUT_ACK";

    // Block / Unblock (Client <-> Server)
    public static final String BLOCK_USER = "BLOCK_USER";
    public static final String UNBLOCK_USER = "UNBLOCK_USER";
    public static final String GET_BLOCKED_LIST = "GET_BLOCKED_LIST";
    public static final String BLOCK_LIST_UPDATE = "BLOCK_LIST_UPDATE";

    // Public Channel Chat (Peer <-> Peer Fan-out)
    public static final String CHAT_PUBLIC = "CHAT_PUBLIC";

    // Direct Image Transfer (Peer <-> Peer Binary)
    public static final String IMAGE_OFFER = "IMAGE_OFFER";
    public static final String IMAGE_COMPLETE = "IMAGE_COMPLETE";
    public static final String IMAGE_VERIFY_RESULT = "IMAGE_VERIFY_RESULT";

    // Group Voice Call Signaling (Client <-> Server)
    public static final String GROUP_VOICE_JOIN = "GROUP_VOICE_JOIN";
    public static final String GROUP_VOICE_LEAVE = "GROUP_VOICE_LEAVE";
    public static final String GET_GROUP_VOICE_PARTICIPANTS = "GET_GROUP_VOICE_PARTICIPANTS";
    public static final String GROUP_VOICE_UPDATE = "GROUP_VOICE_UPDATE";

    // P2P Video Call Signaling (Peer <-> Peer TCP)
    public static final String VIDEO_CALL_INVITE = "VIDEO_CALL_INVITE";
    public static final String VIDEO_CALL_ACCEPT = "VIDEO_CALL_ACCEPT";
    public static final String VIDEO_CALL_REJECT = "VIDEO_CALL_REJECT";
    public static final String VIDEO_CALL_END = "VIDEO_CALL_END";

    // Admin System Announcement & 2-Way Admin <-> Client Support Chat
    public static final String ADMIN_ANNOUNCEMENT = "ADMIN_ANNOUNCEMENT";
    public static final String CLIENT_TO_ADMIN_MSG = "CLIENT_TO_ADMIN_MSG";
    public static final String ADMIN_DIRECT_MSG = "ADMIN_DIRECT_MSG";
}
