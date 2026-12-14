package com.hybridp2p.common;

/**
 * Shared protocol, port, framing, audio, and file transfer constants across all modules.
 */
public final class ProtocolConstants {

    private ProtocolConstants() {
    }

    // Network Ports
    public static final int HTTP_PORT = 8080;
    public static final int TCP_SERVER_PORT = 8888;
    public static final int UDP_HEARTBEAT_PORT = 9999;
    public static final int UDP_DISCOVERY_PORT = 9998;
    public static final int PEER_TCP_BASE_PORT = 9000;
    public static final int PEER_TCP_MAX_PORT = 9950;
    public static final int RMI_REGISTRY_PORT = 1099;
    public static final int RMI_EXPORT_PORT = 1100;
    public static final String RMI_SERVICE_NAME = "HybridP2PAdminService";

    // TCP Framing Constants (4-byte big-endian total length + 1-byte type + payload)
    public static final byte FRAME_JSON = 0x01;
    public static final byte FRAME_BINARY_CHUNK = 0x02;
    public static final int MAX_FRAME_SIZE = 16 * 1024 * 1024; // 16 MB upper bound

    // File Transfer & Connection Timeout Constants
    public static final int FILE_CHUNK_SIZE = 65536; // 64 KB
    public static final long REQUEST_TIMEOUT_MS = 10_000L;
    public static final int PEER_CONNECT_TIMEOUT_MS = 2_500;
    public static final long HANDSHAKE_TIMEOUT_MS = 3_000L;

    // UDP Heartbeat & Timing Constants
    public static final long HEARTBEAT_INTERVAL_MS = 3_000L;
    public static final long HEARTBEAT_TIMEOUT_MS = 10_000L;
    public static final long HEARTBEAT_CHECK_INTERVAL_MS = 2_000L;

    // Voice Audio Constants (PCM 16kHz, 16-bit, Mono, 20ms frame)
    public static final float VOICE_SAMPLE_RATE = 16000.0f;
    public static final int VOICE_SAMPLE_BITS = 16;
    public static final int VOICE_CHANNELS = 1;
    public static final int VOICE_FRAME_MS = 20;
    public static final int VOICE_PCM_BYTES = 640; // 16000 * 2 * 1 * 0.02
    public static final int VOICE_HEADER_BYTES = 12; // 4-byte seq + 8-byte timestamp
    public static final int VOICE_PACKET_BYTES = VOICE_HEADER_BYTES + VOICE_PCM_BYTES; // 652 bytes

    // Direct Image & Video Call Constants
    public static final int MAX_IMAGE_SIZE_BYTES = 15 * 1024 * 1024; // 15 MB
    public static final int VIDEO_WIDTH = 320;
    public static final int VIDEO_HEIGHT = 240;
    public static final int VIDEO_TARGET_FPS = 15;
    public static final float VIDEO_JPEG_QUALITY = 0.5f;
    public static final int VIDEO_UDP_MAX_PACKET_BYTES = 1300;
    public static final byte[] VIDEO_UDP_MAGIC = new byte[]{'V', 'I', 'D', 0x01};
    public static final int VIDEO_UDP_HEADER_BYTES = 12; // 4B magic + 4B frameId + 2B chunkIndex + 2B totalChunks
    public static final int VIDEO_UDP_MAX_PAYLOAD_BYTES = VIDEO_UDP_MAX_PACKET_BYTES - VIDEO_UDP_HEADER_BYTES;
    public static final byte[] GROUP_VOICE_UDP_MAGIC = new byte[]{'G', 'V', 'C', 0x01};
}
