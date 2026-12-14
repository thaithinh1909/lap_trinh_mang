package com.hybridp2p.common;

import com.hybridp2p.common.model.TcpPacket;
import com.hybridp2p.common.net.FrameCodec;
import com.hybridp2p.common.util.NetworkUtil;
import com.hybridp2p.common.util.SecurityUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class CommonCodecAndSecurityTest {

    @Test
    void testPbkdf2HashingAndVerification() {
        String salt = SecurityUtil.generateSalt();
        String hash = SecurityUtil.hashPasswordPBKDF2("secret123", salt);

        assertTrue(SecurityUtil.verifyPassword("secret123", salt, hash));
        assertFalse(SecurityUtil.verifyPassword("wrong", salt, hash));
        assertNotEquals(hash, SecurityUtil.hashPasswordPBKDF2("secret123", SecurityUtil.generateSalt()));
    }

    @Test
    void testSha256FileDigest(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("sample.bin");
        byte[] content = "HybridP2P-SHA256-Test-Payload".getBytes(StandardCharsets.UTF_8);
        Files.write(file, content);

        String fileHash = SecurityUtil.sha256(file.toFile());
        String memHash = SecurityUtil.sha256(content);
        assertEquals(memHash, fileHash);
        assertEquals(64, fileHash.length());
    }

    @Test
    void testTcpFrameCodecJsonAndBinaryChunk() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);

        TcpPacket req = TcpPacket.request(PacketType.CHAT_PRIVATE);
        req.setSender("alice");
        req.setTarget("bob");
        req.setMessage("Xin chào P2P!");
        FrameCodec.sendJsonFrame(dos, req);

        byte[] rawChunk = new byte[ProtocolConstants.FILE_CHUNK_SIZE];
        for (int i = 0; i < rawChunk.length; i++) {
            rawChunk[i] = (byte) (i % 251);
        }
        FrameCodec.sendFileChunk(dos, "file-001", 65536L, rawChunk, rawChunk.length);
        dos.flush();

        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(baos.toByteArray()));
        FrameCodec.Frame f1 = FrameCodec.readFrame(dis);
        assertEquals(ProtocolConstants.FRAME_JSON, f1.getType());
        TcpPacket decodedPkt = FrameCodec.parseJsonPacket(f1);
        assertEquals(req.getRequestId(), decodedPkt.getRequestId());
        assertEquals("Xin chào P2P!", decodedPkt.getMessage());

        FrameCodec.Frame f2 = FrameCodec.readFrame(dis);
        assertEquals(ProtocolConstants.FRAME_BINARY_CHUNK, f2.getType());
        FrameCodec.FileChunkData decodedChunk = FrameCodec.decodeFileChunk(f2.getPayload());
        assertEquals("file-001", decodedChunk.getFileId());
        assertEquals(65536L, decodedChunk.getOffset());
        assertArrayEquals(rawChunk, decodedChunk.getData());
    }

    @Test
    void testLanIpDetectionNotBlank() {
        String lanIp = NetworkUtil.detectLanIp();
        assertNotNull(lanIp);
        assertFalse(lanIp.isBlank());
    }
}
