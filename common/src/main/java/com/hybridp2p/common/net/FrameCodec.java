package com.hybridp2p.common.net;

import com.hybridp2p.common.ProtocolConstants;
import com.hybridp2p.common.model.TcpPacket;
import com.hybridp2p.common.util.GsonUtil;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Length-prefixed TCP framing codec:
 * [4-byte big-endian totalLength = 1 + payload.length][1-byte frameType][payload bytes]
 * FrameType 0x01 = JSON control envelope, 0x02 = raw binary file chunk.
 */
public final class FrameCodec {

    private FrameCodec() {
    }

    public static class Frame {
        private final byte type;
        private final byte[] payload;

        public Frame(byte type, byte[] payload) {
            this.type = type;
            this.payload = payload;
        }

        public byte getType() {
            return type;
        }

        public byte[] getPayload() {
            return payload;
        }

        public String payloadAsUtf8() {
            return new String(payload, StandardCharsets.UTF_8);
        }
    }

    public static class FileChunkData {
        private final String fileId;
        private final long offset;
        private final byte[] data;

        public FileChunkData(String fileId, long offset, byte[] data) {
            this.fileId = fileId;
            this.offset = offset;
            this.data = data;
        }

        public String getFileId() {
            return fileId;
        }

        public long getOffset() {
            return offset;
        }

        public byte[] getData() {
            return data;
        }
    }

    public static void sendJsonFrame(DataOutputStream out, TcpPacket packet) throws IOException {
        byte[] payload = GsonUtil.toJson(packet).getBytes(StandardCharsets.UTF_8);
        sendRawFrame(out, ProtocolConstants.FRAME_JSON, payload);
    }

    public static void sendBinaryFrame(DataOutputStream out, byte[] payload) throws IOException {
        sendRawFrame(out, ProtocolConstants.FRAME_BINARY_CHUNK, payload);
    }

    public static void sendFileChunk(DataOutputStream out, String fileId, long offset, byte[] buffer, int length)
            throws IOException {
        byte[] payload = encodeFileChunk(fileId, offset, buffer, length);
        sendBinaryFrame(out, payload);
    }

    public static void sendRawFrame(DataOutputStream out, byte type, byte[] payload) throws IOException {
        if (payload == null) {
            payload = new byte[0];
        }
        int totalLength = 1 + payload.length;
        if (totalLength > ProtocolConstants.MAX_FRAME_SIZE) {
            throw new IOException("Frame size exceeds limit: " + totalLength);
        }
        synchronized (out) {
            out.writeInt(totalLength);
            out.writeByte(type);
            if (payload.length > 0) {
                out.write(payload);
            }
            out.flush();
        }
    }

    public static Frame readFrame(DataInputStream in) throws IOException {
        int totalLength = in.readInt();
        if (totalLength < 1 || totalLength > ProtocolConstants.MAX_FRAME_SIZE) {
            throw new IOException("Invalid TCP frame length: " + totalLength);
        }
        byte type = in.readByte();
        int payloadLen = totalLength - 1;
        byte[] payload = new byte[payloadLen];
        in.readFully(payload);
        return new Frame(type, payload);
    }

    public static TcpPacket parseJsonPacket(Frame frame) throws IOException {
        if (frame.getType() != ProtocolConstants.FRAME_JSON) {
            throw new IOException("Expected JSON frame (0x01) but got: 0x" + Integer.toHexString(frame.getType() & 0xFF));
        }
        return GsonUtil.fromJson(frame.payloadAsUtf8(), TcpPacket.class);
    }

    public static byte[] encodeFileChunk(String fileId, long offset, byte[] buffer, int length) throws IOException {
        byte[] idBytes = fileId.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream baos = new ByteArrayOutputStream(4 + idBytes.length + 8 + 4 + length);
        DataOutputStream dos = new DataOutputStream(baos);
        dos.writeInt(idBytes.length);
        dos.write(idBytes);
        dos.writeLong(offset);
        dos.writeInt(length);
        dos.write(buffer, 0, length);
        dos.flush();
        return baos.toByteArray();
    }

    public static FileChunkData decodeFileChunk(byte[] payload) throws IOException {
        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(payload));
        int idLen = dis.readInt();
        if (idLen <= 0 || idLen > 1024) {
            throw new IOException("Invalid fileId length in binary chunk: " + idLen);
        }
        byte[] idBytes = new byte[idLen];
        dis.readFully(idBytes);
        String fileId = new String(idBytes, StandardCharsets.UTF_8);
        long offset = dis.readLong();
        int dataLen = dis.readInt();
        if (dataLen < 0 || dataLen > ProtocolConstants.MAX_FRAME_SIZE) {
            throw new IOException("Invalid chunk data length: " + dataLen);
        }
        byte[] data = new byte[dataLen];
        dis.readFully(data);
        return new FileChunkData(fileId, offset, data);
    }
}
