package com.hybridp2p.client.file;

import com.hybridp2p.client.ClientSessionContext;
import com.hybridp2p.client.net.PeerNetworkManager;
import com.hybridp2p.client.net.PeerNetworkManager.PeerChannel;
import com.hybridp2p.common.PacketType;
import com.hybridp2p.common.ProtocolConstants;
import com.hybridp2p.common.model.FileTransferMetadata;
import com.hybridp2p.common.model.PeerInfo;
import com.hybridp2p.common.model.TcpPacket;
import com.hybridp2p.common.net.FrameCodec;
import com.hybridp2p.common.util.GsonUtil;
import com.hybridp2p.common.util.SecurityUtil;

import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Manages large P2P file transfers using 64KB binary chunks, RandomAccessFile I/O,
 * Pause/Resume, automatic disconnect recovery from (fileId + disk offset),
 * and full-file SHA-256 integrity verification.
 */
public class FileTransferManager {

    public enum Status {
        PREPARING,
        WAITING_ACCEPT,
        TRANSFERRING,
        PAUSED,
        INTERRUPTED,
        VERIFYING,
        COMPLETED_VERIFIED,
        FAILED_HASH,
        CANCELLED,
        FAILED
    }

    public static class TransferRecord {
        private final String fileId;
        private final String fileName;
        private final long fileSize;
        private final boolean outgoing;
        private final String peerUsername;
        private final String peerDisplayName;
        private final String groupId;
        private volatile PeerInfo peerInfo;
        private volatile File localFile;
        private volatile String sha256;
        private volatile Status status = Status.PREPARING;
        private volatile String statusMessage = "Đang chuẩn bị...";
        private volatile long bytesTransferred;
        private volatile double speedMBps;
        private volatile boolean paused;
        private volatile boolean cancelled;
        private volatile boolean workerActive;
        private volatile boolean pendingRestart;
        private volatile PeerChannel activeChannel;
        private final Object stateLock = new Object();

        public TransferRecord(String fileId, String fileName, long fileSize, boolean outgoing,
                              PeerInfo peerInfo, String groupId, File localFile) {
            this.fileId = fileId;
            this.fileName = fileName;
            this.fileSize = fileSize;
            this.outgoing = outgoing;
            this.peerInfo = peerInfo;
            this.peerUsername = peerInfo.getUsername();
            this.peerDisplayName = peerInfo.getEffectiveDisplayName();
            this.groupId = groupId;
            this.localFile = localFile;
        }

        public String getFileId() {
            return fileId;
        }

        public String getFileName() {
            return fileName;
        }

        public long getFileSize() {
            return fileSize;
        }

        public boolean isOutgoing() {
            return outgoing;
        }

        public String getPeerUsername() {
            return peerUsername;
        }

        public String getPeerDisplayName() {
            return peerDisplayName;
        }

        public String getGroupId() {
            return groupId;
        }

        public String getConversationKey() {
            return (groupId != null && !groupId.isBlank()) ? "group:" + groupId : "peer:" + peerUsername;
        }

        public File getLocalFile() {
            return localFile;
        }

        public String getSha256() {
            return sha256;
        }

        public Status getStatus() {
            return status;
        }

        public String getStatusMessage() {
            return statusMessage;
        }

        public long getBytesTransferred() {
            return bytesTransferred;
        }

        public double getSpeedMBps() {
            return speedMBps;
        }

        public boolean isPaused() {
            return paused;
        }

        public boolean isCancelled() {
            return cancelled;
        }

        public int getProgressPercent() {
            if (fileSize <= 0) {
                return status == Status.COMPLETED_VERIFIED ? 100 : 0;
            }
            return (int) Math.min(100L, Math.round((bytesTransferred * 100.0) / fileSize));
        }
    }

    private final ClientSessionContext context;
    private final PeerNetworkManager peerNetwork;
    private final Map<String, TransferRecord> transfers = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newCachedThreadPool();

    private volatile Consumer<TransferRecord> onTransferCreated;
    private volatile Consumer<TransferRecord> onTransferUpdated;

    public FileTransferManager(ClientSessionContext context, PeerNetworkManager peerNetwork) {
        this.context = context;
        this.peerNetwork = peerNetwork;
    }

    public void setOnTransferCreated(Consumer<TransferRecord> onTransferCreated) {
        this.onTransferCreated = onTransferCreated;
    }

    public void setOnTransferUpdated(Consumer<TransferRecord> onTransferUpdated) {
        this.onTransferUpdated = onTransferUpdated;
    }

    public TransferRecord getTransfer(String fileId) {
        return transfers.get(fileId);
    }

    public void initiateFileSend(PeerInfo targetPeer, File file, String groupId) {
        String fileId = UUID.randomUUID().toString();
        TransferRecord record = new TransferRecord(
                fileId, file.getName(), file.length(), true, targetPeer, groupId, file);
        record.status = Status.PREPARING;
        record.statusMessage = "Đang tính SHA-256...";
        transfers.put(fileId, record);
        notifyCreated(record);

        executor.submit(() -> {
            try {
                String hash = SecurityUtil.sha256(file);
                if (record.cancelled) {
                    return;
                }
                record.sha256 = hash;
                record.status = Status.WAITING_ACCEPT;
                record.statusMessage = "Đang gửi đề nghị nhận file...";
                notifyUpdated(record);

                FileTransferMetadata meta = buildMetadata(record, 0);
                peerNetwork.sendFileControl(targetPeer, PacketType.FILE_OFFER, meta);
            } catch (Exception e) {
                record.status = Status.FAILED;
                record.statusMessage = "Lỗi gửi file: " + e.getMessage();
                notifyUpdated(record);
            }
        });
    }

    public void handleControlPacket(PeerInfo remotePeer, TcpPacket pkt) {
        if (pkt.getData() == null || !pkt.getData().has("file")) {
            return;
        }
        FileTransferMetadata meta = GsonUtil.fromJson(pkt.getData().get("file"), FileTransferMetadata.class);
        if (meta == null || meta.getFileId() == null) {
            return;
        }
        String type = pkt.getType();
        switch (type) {
            case PacketType.FILE_OFFER -> handleFileOffer(remotePeer, meta);
            case PacketType.FILE_ACCEPT -> handleFileAccept(remotePeer, meta);
            case PacketType.FILE_REJECT -> {
                TransferRecord rec = transfers.get(meta.getFileId());
                if (rec != null) {
                    rec.cancelled = true;
                    rec.status = Status.CANCELLED;
                    rec.statusMessage = "Đối phương đã từ chối file.";
                    notifyUpdated(rec);
                }
            }
            case PacketType.FILE_PAUSE -> handleRemotePause(meta.getFileId());
            case PacketType.FILE_RESUME -> handleRemoteResume(remotePeer, meta.getFileId());
            case PacketType.FILE_CANCEL -> handleRemoteCancel(meta.getFileId());
            case PacketType.FILE_VERIFY_RESULT -> handleVerifyResult(meta);
            default -> {
            }
        }
    }

    private void handleFileOffer(PeerInfo remotePeer, FileTransferMetadata meta) {
        try {
            Path partialDir = getPartialDir();
            Files.createDirectories(partialDir);
            Path partPath = partialDir.resolve(meta.getFileId() + ".part");
            long existingOffset = Files.exists(partPath) ? Math.min(Files.size(partPath), meta.getFileSize()) : 0L;

            TransferRecord record = new TransferRecord(
                    meta.getFileId(), meta.getFileName(), meta.getFileSize(), false,
                    remotePeer, meta.getGroupId(), partPath.toFile());
            record.sha256 = meta.getSha256();
            record.bytesTransferred = existingOffset;
            record.status = Status.TRANSFERRING;
            record.statusMessage = existingOffset > 0 ? "Đang nối lại từ " + existingOffset + " B..." : "Đang nhận dữ liệu...";
            transfers.put(meta.getFileId(), record);
            saveMetaFile(record);
            notifyCreated(record);

            FileTransferMetadata accept = buildMetadata(record, existingOffset);
            peerNetwork.sendFileControl(remotePeer, PacketType.FILE_ACCEPT, accept);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private void handleFileAccept(PeerInfo remotePeer, FileTransferMetadata meta) {
        TransferRecord record = transfers.get(meta.getFileId());
        if (record == null || !record.outgoing || record.cancelled) {
            return;
        }
        record.peerInfo = remotePeer;
        record.bytesTransferred = meta.getResumeOffset();
        record.status = Status.TRANSFERRING;
        record.statusMessage = "Đang truyền file...";
        notifyUpdated(record);
        startSendWorkerIfIdle(record);
    }

    private void startSendWorkerIfIdle(TransferRecord record) {
        synchronized (record.stateLock) {
            if (record.cancelled || record.status == Status.COMPLETED_VERIFIED) {
                return;
            }
            if (record.workerActive) {
                record.pendingRestart = true;
                return;
            }
            record.workerActive = true;
            record.pendingRestart = false;
        }
        executor.submit(() -> runSendWorker(record));
    }

    private void runSendWorker(TransferRecord record) {
        int retries = 0;
        final int maxAutoRetries = 6;
        try {
            while (!record.cancelled && record.status != Status.COMPLETED_VERIFIED) {
                if (record.paused) {
                    record.status = Status.PAUSED;
                    record.speedMBps = 0;
                    record.statusMessage = "Đã tạm dừng (" + record.getProgressPercent() + "%)";
                    notifyUpdated(record);
                    return;
                }

                PeerInfo latestPeer = peerNetwork.getKnownPeer(record.peerUsername);
                if (latestPeer == null) {
                    latestPeer = record.peerInfo;
                }
                if (latestPeer == null || !latestPeer.isOnline() || latestPeer.getIp() == null) {
                    record.status = Status.INTERRUPTED;
                    record.speedMBps = 0;
                    record.statusMessage = "Peer tạm offline - Bấm Tiếp tục khi online";
                    notifyUpdated(record);
                    return;
                }

                PeerChannel channel = null;
                try {
                    channel = peerNetwork.openVerifiedSocket(latestPeer, "FILE");
                    record.activeChannel = channel;

                    // Query receiver's disk offset so resume always aligns with persisted bytes
                    TcpPacket resumeReq = TcpPacket.request(PacketType.FILE_RESUME_REQUEST);
                    resumeReq.ensureData().add("file", GsonUtil.gson().toJsonTree(buildMetadata(record, record.bytesTransferred)));
                    channel.sendJson(resumeReq);

                    FrameCodec.Frame respFrame = FrameCodec.readFrame(channel.getIn());
                    TcpPacket resumeResp = FrameCodec.parseJsonPacket(respFrame);
                    if (resumeResp == null || !resumeResp.isSuccess() || resumeResp.getData() == null) {
                        throw new IOException("Peer từ chối hoặc không thể xác định vị trí resume.");
                    }
                    FileTransferMetadata respMeta = GsonUtil.fromJson(resumeResp.getData().get("file"), FileTransferMetadata.class);
                    long offset = respMeta != null ? Math.max(0L, Math.min(respMeta.getResumeOffset(), record.fileSize)) : 0L;

                    record.bytesTransferred = offset;
                    record.status = Status.TRANSFERRING;
                    record.statusMessage = offset > 0 ? "Đang nối lại từ " + formatSize(offset) + "..." : "Đang truyền file...";
                    notifyUpdated(record);

                    byte[] buffer = new byte[ProtocolConstants.FILE_CHUNK_SIZE];
                    long lastUiUpdateNanos = System.nanoTime();
                    long windowStartNanos = System.nanoTime();
                    long windowBytes = 0;
                    int lastNotifiedPercent = record.getProgressPercent();

                    try (RandomAccessFile raf = new RandomAccessFile(record.localFile, "r")) {
                        raf.seek(offset);
                        while (offset < record.fileSize && !record.paused && !record.cancelled) {
                            int read = raf.read(buffer);
                            if (read == -1) {
                                break;
                            }
                            channel.sendFileChunk(record.fileId, offset, buffer, read);
                            offset += read;
                            windowBytes += read;
                            record.bytesTransferred = offset;

                            long now = System.nanoTime();
                            int currentPercent = record.getProgressPercent();
                            if (now - lastUiUpdateNanos >= 80_000_000L || currentPercent >= lastNotifiedPercent + 5) {
                                double elapsedSec = Math.max(0.001, (now - windowStartNanos) / 1_000_000_000.0);
                                record.speedMBps = (windowBytes / (1024.0 * 1024.0)) / elapsedSec;
                                record.statusMessage = String.format("Đang gửi %.2f MB/s", record.speedMBps);
                                notifyUpdated(record);
                                lastUiUpdateNanos = now;
                                lastNotifiedPercent = currentPercent;
                                if (elapsedSec >= 1.5) {
                                    windowStartNanos = now;
                                    windowBytes = 0;
                                }
                            }
                        }
                    }

                    if (record.cancelled) {
                        return;
                    }
                    if (record.paused) {
                        record.status = Status.PAUSED;
                        record.speedMBps = 0;
                        record.statusMessage = "Đã tạm dừng (" + record.getProgressPercent() + "%)";
                        notifyUpdated(record);
                        return;
                    }

                    if (offset >= record.fileSize) {
                        record.status = Status.VERIFYING;
                        record.speedMBps = 0;
                        record.statusMessage = "Đang đối chiếu SHA-256...";
                        notifyUpdated(record);

                        TcpPacket completePkt = new TcpPacket(PacketType.FILE_COMPLETE);
                        completePkt.ensureData().add("file", GsonUtil.gson().toJsonTree(buildMetadata(record, offset)));
                        channel.sendJson(completePkt);

                        FrameCodec.Frame verifyFrame = FrameCodec.readFrame(channel.getIn());
                        TcpPacket verifyPkt = FrameCodec.parseJsonPacket(verifyFrame);
                        if (verifyPkt != null && verifyPkt.getData() != null && verifyPkt.getData().has("file")) {
                            FileTransferMetadata verifyMeta = GsonUtil.fromJson(verifyPkt.getData().get("file"), FileTransferMetadata.class);
                            applyVerificationResult(record, verifyMeta);
                        }
                        return;
                    }
                    retries = 0;
                } catch (IOException e) {
                    if (record.cancelled || record.paused) {
                        return;
                    }
                    retries++;
                    record.speedMBps = 0;
                    if (retries > maxAutoRetries) {
                        record.status = Status.INTERRUPTED;
                        record.statusMessage = "Mất kết nối (" + record.getProgressPercent() + "%) - Bấm Tiếp tục để nối lại";
                        notifyUpdated(record);
                        return;
                    }
                    record.status = Status.INTERRUPTED;
                    record.statusMessage = "Mất kết nối - Tự nối lại lần " + retries + "/" + maxAutoRetries + "...";
                    notifyUpdated(record);
                    try {
                        Thread.sleep(1500);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                } finally {
                    if (channel != null) {
                        channel.closeSilently();
                    }
                    record.activeChannel = null;
                }
            }
        } finally {
            boolean restart = false;
            synchronized (record.stateLock) {
                if (record.pendingRestart && !record.paused && !record.cancelled
                        && record.status != Status.COMPLETED_VERIFIED) {
                    record.pendingRestart = false;
                    restart = true;
                } else {
                    record.workerActive = false;
                }
            }
            if (restart) {
                executor.submit(() -> runSendWorker(record));
            }
        }
    }

    public void handleIncomingFileStream(PeerInfo remotePeer, TcpPacket firstPacket, PeerChannel channel) {
        if (firstPacket == null || !PacketType.FILE_RESUME_REQUEST.equals(firstPacket.getType())
                || firstPacket.getData() == null || !firstPacket.getData().has("file")) {
            channel.closeSilently();
            return;
        }
        FileTransferMetadata reqMeta = GsonUtil.fromJson(firstPacket.getData().get("file"), FileTransferMetadata.class);
        if (reqMeta == null || reqMeta.getFileId() == null) {
            channel.closeSilently();
            return;
        }

        String fileId = reqMeta.getFileId();
        TransferRecord record = transfers.get(fileId);
        Path partialDir = getPartialDir();
        Path partPath = partialDir.resolve(fileId + ".part");

        try {
            Files.createDirectories(partialDir);
            if (record == null) {
                record = loadMetaRecordOrNew(remotePeer, reqMeta, partPath.toFile());
                transfers.put(fileId, record);
                notifyCreated(record);
            } else {
                record.peerInfo = remotePeer;
                if (reqMeta.getSha256() != null) {
                    record.sha256 = reqMeta.getSha256();
                }
            }

            if (record.cancelled) {
                TcpPacket err = TcpPacket.response(firstPacket.getRequestId(), false, "Transfer cancelled");
                channel.sendJson(err);
                channel.closeSilently();
                return;
            }

            long diskOffset = Files.exists(partPath) ? Math.min(Files.size(partPath), record.fileSize) : 0L;
            record.bytesTransferred = diskOffset;
            record.paused = false;
            record.status = Status.TRANSFERRING;
            record.statusMessage = diskOffset > 0 ? "Đang nhận nối tiếp từ " + formatSize(diskOffset) + "..." : "Đang nhận file...";
            record.activeChannel = channel;
            notifyUpdated(record);

            TcpPacket resp = TcpPacket.response(firstPacket.getRequestId(), true, "OK");
            resp.setType(PacketType.FILE_RESUME_RESPONSE);
            resp.ensureData().add("file", GsonUtil.gson().toJsonTree(buildMetadata(record, diskOffset)));
            channel.sendJson(resp);

            long lastUiUpdateNanos = System.nanoTime();
            long windowStartNanos = System.nanoTime();
            long windowBytes = 0;
            int lastNotifiedPercent = record.getProgressPercent();
            AtomicBoolean completedCleanly = new AtomicBoolean(false);

            try (RandomAccessFile raf = new RandomAccessFile(partPath.toFile(), "rw")) {
                long currentPos = diskOffset;
                raf.seek(currentPos);

                while (!record.cancelled && !channel.isClosed()) {
                    FrameCodec.Frame frame = FrameCodec.readFrame(channel.getIn());
                    if (frame.getType() == ProtocolConstants.FRAME_BINARY_CHUNK) {
                        FrameCodec.FileChunkData chunk = FrameCodec.decodeFileChunk(frame.getPayload());
                        if (chunk.getOffset() != currentPos) {
                            raf.seek(chunk.getOffset());
                            currentPos = chunk.getOffset();
                        }
                        byte[] bytes = chunk.getData();
                        raf.write(bytes);
                        currentPos += bytes.length;
                        windowBytes += bytes.length;
                        record.bytesTransferred = Math.max(record.bytesTransferred, currentPos);

                        long now = System.nanoTime();
                        int currentPercent = record.getProgressPercent();
                        if (now - lastUiUpdateNanos >= 80_000_000L || currentPercent >= lastNotifiedPercent + 5) {
                            double elapsedSec = Math.max(0.001, (now - windowStartNanos) / 1_000_000_000.0);
                            record.speedMBps = (windowBytes / (1024.0 * 1024.0)) / elapsedSec;
                            record.statusMessage = String.format("Đang nhận %.2f MB/s", record.speedMBps);
                            saveMetaFile(record);
                            notifyUpdated(record);
                            lastUiUpdateNanos = now;
                            lastNotifiedPercent = currentPercent;
                            if (elapsedSec >= 1.5) {
                                windowStartNanos = now;
                                windowBytes = 0;
                            }
                        }
                    } else if (frame.getType() == ProtocolConstants.FRAME_JSON) {
                        TcpPacket pkt = FrameCodec.parseJsonPacket(frame);
                        if (pkt != null && PacketType.FILE_COMPLETE.equals(pkt.getType())) {
                            if (pkt.getData() != null && pkt.getData().has("file")) {
                                FileTransferMetadata endMeta = GsonUtil.fromJson(pkt.getData().get("file"), FileTransferMetadata.class);
                                if (endMeta != null && endMeta.getSha256() != null) {
                                    record.sha256 = endMeta.getSha256();
                                }
                            }
                            completedCleanly.set(true);
                            break;
                        }
                    }
                }
            } catch (EOFException eof) {
                // Socket closed mid-transfer (pause or drop)
            }

            if (record.cancelled) {
                deletePartialFiles(fileId);
                return;
            }

            if (completedCleanly.get()) {
                record.status = Status.VERIFYING;
                record.speedMBps = 0;
                record.statusMessage = "Đang kiểm tra SHA-256...";
                notifyUpdated(record);

                String actualHash = SecurityUtil.sha256(partPath.toFile());
                boolean matched = record.sha256 != null && record.sha256.equalsIgnoreCase(actualHash);

                FileTransferMetadata verifyMeta = buildMetadata(record, record.fileSize);
                verifyMeta.setSha256(actualHash);
                verifyMeta.setValid(matched);

                if (matched) {
                    Path finalPath = resolveUniqueDownloadPath(record.fileName);
                    Files.createDirectories(finalPath.getParent());
                    Files.move(partPath, finalPath, StandardCopyOption.REPLACE_EXISTING);
                    Files.deleteIfExists(partialDir.resolve(fileId + ".meta.json"));
                    record.localFile = finalPath.toFile();
                    record.bytesTransferred = record.fileSize;
                    record.status = Status.COMPLETED_VERIFIED;
                    record.statusMessage = "SHA-256 Hợp lệ";
                } else {
                    record.status = Status.FAILED_HASH;
                    record.statusMessage = "Lỗi toàn vẹn SHA-256";
                }
                notifyUpdated(record);

                TcpPacket verifyResp = new TcpPacket(PacketType.FILE_VERIFY_RESULT);
                verifyResp.ensureData().add("file", GsonUtil.gson().toJsonTree(verifyMeta));
                try {
                    channel.sendJson(verifyResp);
                } catch (IOException ignored) {
                }
            } else {
                // Connection dropped or paused: keep .part & .meta.json on disk for resume
                saveMetaFile(record);
                record.speedMBps = 0;
                if (!record.paused) {
                    record.status = Status.INTERRUPTED;
                    record.statusMessage = "Mất kết nối (" + record.getProgressPercent() + "%) - Sẵn sàng nối lại";
                }
                notifyUpdated(record);
            }
        } catch (IOException e) {
            saveMetaFile(record);
            record.speedMBps = 0;
            if (!record.cancelled && !record.paused) {
                record.status = Status.INTERRUPTED;
                record.statusMessage = "Gián đoạn (" + record.getProgressPercent() + "%) - Có thể nối lại";
                notifyUpdated(record);
            }
        } finally {
            if (record != null) {
                record.activeChannel = null;
            }
            channel.closeSilently();
        }
    }

    public void pauseTransfer(String fileId) {
        TransferRecord record = transfers.get(fileId);
        if (record == null || record.cancelled || record.status == Status.COMPLETED_VERIFIED) {
            return;
        }
        record.paused = true;
        record.status = Status.PAUSED;
        record.speedMBps = 0;
        record.statusMessage = "Đã tạm dừng (" + record.getProgressPercent() + "%)";
        notifyUpdated(record);

        PeerChannel channelToClose = record.activeChannel;
        PeerInfo peer = resolvePeer(record);
        executor.submit(() -> {
            if (channelToClose != null) {
                channelToClose.closeSilently();
            }
            if (peer != null) {
                try {
                    peerNetwork.sendFileControl(peer, PacketType.FILE_PAUSE, buildMetadata(record, record.bytesTransferred));
                } catch (IOException ignored) {
                }
            }
        });
    }

    public void resumeTransfer(String fileId) {
        TransferRecord record = transfers.get(fileId);
        if (record == null || record.cancelled || record.status == Status.COMPLETED_VERIFIED) {
            return;
        }
        record.paused = false;
        record.status = Status.TRANSFERRING;
        record.statusMessage = "Đang tiếp tục truyền...";
        notifyUpdated(record);

        if (record.outgoing) {
            startSendWorkerIfIdle(record);
        } else {
            PeerInfo peer = resolvePeer(record);
            if (peer != null) {
                executor.submit(() -> {
                    try {
                        peerNetwork.sendFileControl(peer, PacketType.FILE_RESUME,
                                buildMetadata(record, record.bytesTransferred));
                    } catch (IOException e) {
                        record.status = Status.INTERRUPTED;
                        record.statusMessage = "Peer chưa kết nối lại: " + e.getMessage();
                        notifyUpdated(record);
                    }
                });
            }
        }
    }

    public void cancelTransfer(String fileId) {
        TransferRecord record = transfers.get(fileId);
        if (record == null) {
            return;
        }
        record.cancelled = true;
        record.paused = false;
        record.speedMBps = 0;
        record.status = Status.CANCELLED;
        record.statusMessage = "Đã hủy truyền file";
        notifyUpdated(record);

        PeerChannel channelToClose = record.activeChannel;
        PeerInfo peer = resolvePeer(record);
        executor.submit(() -> {
            if (channelToClose != null) {
                channelToClose.closeSilently();
            }
            if (!record.outgoing) {
                deletePartialFiles(fileId);
            }
            if (peer != null) {
                try {
                    peerNetwork.sendFileControl(peer, PacketType.FILE_CANCEL, buildMetadata(record, record.bytesTransferred));
                } catch (IOException ignored) {
                }
            }
        });
    }

    public void handlePeerBecameOnline(PeerInfo peer) {
        if (peer == null || peer.getUsername() == null) {
            return;
        }
        for (TransferRecord record : transfers.values()) {
            if (record.outgoing
                    && record.peerUsername.equalsIgnoreCase(peer.getUsername())
                    && !record.paused
                    && !record.cancelled
                    && record.status == Status.INTERRUPTED) {
                record.peerInfo = peer;
                startSendWorkerIfIdle(record);
            }
        }
    }

    public void handlePeerDisconnectedOrKicked(String username) {
        if (username == null) {
            return;
        }
        for (TransferRecord record : transfers.values()) {
            if (record.peerUsername.equalsIgnoreCase(username)
                    && record.status == Status.TRANSFERRING) {
                if (record.activeChannel != null) {
                    record.activeChannel.closeSilently();
                }
                record.status = Status.INTERRUPTED;
                record.speedMBps = 0;
                record.statusMessage = "Peer bị ngắt kết nối";
                notifyUpdated(record);
            }
        }
    }

    private void handleRemotePause(String fileId) {
        TransferRecord record = transfers.get(fileId);
        if (record == null || record.cancelled || record.status == Status.COMPLETED_VERIFIED) {
            return;
        }
        record.paused = true;
        record.speedMBps = 0;
        record.status = Status.PAUSED;
        record.statusMessage = "Đối phương đã tạm dừng (" + record.getProgressPercent() + "%)";
        notifyUpdated(record);
        if (record.activeChannel != null) {
            record.activeChannel.closeSilently();
        }
    }

    private void handleRemoteResume(PeerInfo remotePeer, String fileId) {
        TransferRecord record = transfers.get(fileId);
        if (record == null || record.cancelled || record.status == Status.COMPLETED_VERIFIED) {
            return;
        }
        record.peerInfo = remotePeer;
        record.paused = false;
        record.status = Status.TRANSFERRING;
        record.statusMessage = "Đang tiếp tục truyền...";
        notifyUpdated(record);
        if (record.outgoing) {
            startSendWorkerIfIdle(record);
        }
    }

    private void handleRemoteCancel(String fileId) {
        TransferRecord record = transfers.get(fileId);
        if (record == null) {
            return;
        }
        record.cancelled = true;
        record.speedMBps = 0;
        record.status = Status.CANCELLED;
        record.statusMessage = "Đối phương đã hủy truyền file";
        notifyUpdated(record);
        if (record.activeChannel != null) {
            record.activeChannel.closeSilently();
        }
        if (!record.outgoing) {
            deletePartialFiles(fileId);
        }
    }

    private void handleVerifyResult(FileTransferMetadata meta) {
        TransferRecord record = transfers.get(meta.getFileId());
        if (record != null) {
            applyVerificationResult(record, meta);
        }
    }

    private void applyVerificationResult(TransferRecord record, FileTransferMetadata meta) {
        if (meta != null && meta.isValid()) {
            record.bytesTransferred = record.fileSize;
            record.status = Status.COMPLETED_VERIFIED;
            record.statusMessage = "SHA-256 Hợp lệ";
        } else {
            record.status = Status.FAILED_HASH;
            record.statusMessage = "Lỗi toàn vẹn SHA-256";
        }
        record.speedMBps = 0;
        notifyUpdated(record);
    }

    private PeerInfo resolvePeer(TransferRecord record) {
        PeerInfo latest = peerNetwork.getKnownPeer(record.peerUsername);
        return latest != null ? latest : record.peerInfo;
    }

    private FileTransferMetadata buildMetadata(TransferRecord rec, long resumeOffset) {
        FileTransferMetadata meta = new FileTransferMetadata();
        meta.setFileId(rec.fileId);
        meta.setFileName(rec.fileName);
        meta.setFileSize(rec.fileSize);
        meta.setSha256(rec.sha256);
        meta.setSender(context.getUsername());
        meta.setSenderDisplayName(context.getDisplayName());
        meta.setTarget(rec.peerUsername);
        meta.setGroupId(rec.groupId);
        meta.setResumeOffset(resumeOffset);
        return meta;
    }

    private Path getPartialDir() {
        return context.getDownloadDir().resolve(".partial");
    }

    private void saveMetaFile(TransferRecord record) {
        if (record == null || record.outgoing) {
            return;
        }
        try {
            Path partialDir = getPartialDir();
            Files.createDirectories(partialDir);
            Path metaPath = partialDir.resolve(record.fileId + ".meta.json");
            FileTransferMetadata meta = new FileTransferMetadata();
            meta.setFileId(record.fileId);
            meta.setFileName(record.fileName);
            meta.setFileSize(record.fileSize);
            meta.setSha256(record.sha256);
            meta.setSender(record.peerUsername);
            meta.setGroupId(record.groupId);
            meta.setResumeOffset(record.bytesTransferred);
            Files.writeString(metaPath, GsonUtil.toJson(meta), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    private TransferRecord loadMetaRecordOrNew(PeerInfo remotePeer, FileTransferMetadata reqMeta, File partFile) {
        Path metaPath = getPartialDir().resolve(reqMeta.getFileId() + ".meta.json");
        FileTransferMetadata stored = null;
        if (Files.exists(metaPath)) {
            try {
                stored = GsonUtil.fromJson(Files.readString(metaPath, StandardCharsets.UTF_8), FileTransferMetadata.class);
            } catch (IOException ignored) {
            }
        }
        String fileName = (stored != null && stored.getFileName() != null) ? stored.getFileName() : reqMeta.getFileName();
        long fileSize = (stored != null && stored.getFileSize() > 0) ? stored.getFileSize() : reqMeta.getFileSize();
        String sha = (reqMeta.getSha256() != null) ? reqMeta.getSha256() : (stored != null ? stored.getSha256() : null);
        String groupId = reqMeta.getGroupId() != null ? reqMeta.getGroupId() : (stored != null ? stored.getGroupId() : null);

        TransferRecord rec = new TransferRecord(
                reqMeta.getFileId(), fileName, fileSize, false, remotePeer, groupId, partFile);
        rec.sha256 = sha;
        return rec;
    }

    private void deletePartialFiles(String fileId) {
        try {
            Path partialDir = getPartialDir();
            Files.deleteIfExists(partialDir.resolve(fileId + ".part"));
            Files.deleteIfExists(partialDir.resolve(fileId + ".meta.json"));
        } catch (IOException ignored) {
        }
    }

    private Path resolveUniqueDownloadPath(String originalFileName) {
        String safeName = new File(originalFileName).getName();
        if (safeName.isBlank()) {
            safeName = "received_file";
        }
        Path dir = context.getDownloadDir();
        Path candidate = dir.resolve(safeName);
        if (!Files.exists(candidate)) {
            return candidate;
        }
        int dot = safeName.lastIndexOf('.');
        String base = dot > 0 ? safeName.substring(0, dot) : safeName;
        String ext = dot > 0 ? safeName.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            candidate = dir.resolve(base + " (" + i + ")" + ext);
            if (!Files.exists(candidate)) {
                return candidate;
            }
        }
        return dir.resolve(System.currentTimeMillis() + "_" + safeName);
    }

    private void notifyCreated(TransferRecord record) {
        if (onTransferCreated != null) {
            onTransferCreated.accept(record);
        }
    }

    private void notifyUpdated(TransferRecord record) {
        if (onTransferUpdated != null) {
            onTransferUpdated.accept(record);
        }
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format("%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format("%.2f MB", mb);
        }
        return String.format("%.2f GB", mb / 1024.0);
    }

    public void stop() {
        for (TransferRecord rec : transfers.values()) {
            if (rec.activeChannel != null) {
                rec.activeChannel.closeSilently();
            }
        }
        executor.shutdownNow();
    }
}
