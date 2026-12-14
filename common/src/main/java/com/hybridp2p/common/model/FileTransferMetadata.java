package com.hybridp2p.common.model;

/**
 * File transfer metadata exchanged during FILE_OFFER, FILE_ACCEPT, resume, and SHA-256 verification.
 */
public class FileTransferMetadata {
    private String fileId;
    private String fileName;
    private long fileSize;
    private String sha256;
    private String sender;
    private String senderDisplayName;
    private String target;
    private String groupId;
    private long resumeOffset;
    private boolean valid;
    private String reason;

    public FileTransferMetadata() {
    }

    public String getFileId() {
        return fileId;
    }

    public void setFileId(String fileId) {
        this.fileId = fileId;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public long getFileSize() {
        return fileSize;
    }

    public void setFileSize(long fileSize) {
        this.fileSize = fileSize;
    }

    public String getSha256() {
        return sha256;
    }

    public void setSha256(String sha256) {
        this.sha256 = sha256;
    }

    public String getSender() {
        return sender;
    }

    public void setSender(String sender) {
        this.sender = sender;
    }

    public String getSenderDisplayName() {
        return senderDisplayName;
    }

    public void setSenderDisplayName(String senderDisplayName) {
        this.senderDisplayName = senderDisplayName;
    }

    public String getTarget() {
        return target;
    }

    public void setTarget(String target) {
        this.target = target;
    }

    public String getGroupId() {
        return groupId;
    }

    public void setGroupId(String groupId) {
        this.groupId = groupId;
    }

    public long getResumeOffset() {
        return resumeOffset;
    }

    public void setResumeOffset(long resumeOffset) {
        this.resumeOffset = resumeOffset;
    }

    public boolean isValid() {
        return valid;
    }

    public void setValid(boolean valid) {
        this.valid = valid;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}
