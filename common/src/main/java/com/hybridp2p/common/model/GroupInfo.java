package com.hybridp2p.common.model;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Persistent chat group metadata stored in data/groups.json and shared with Admin/Clients.
 */
public class GroupInfo implements Serializable {
    private static final long serialVersionUID = 1L;

    private String groupId;
    private String groupName;
    private String owner;
    private List<String> members = new ArrayList<>();
    private long createdAt;

    public GroupInfo() {
    }

    public GroupInfo(String groupId, String groupName, String owner, List<String> members, long createdAt) {
        this.groupId = groupId;
        this.groupName = groupName;
        this.owner = owner;
        if (members != null) {
            this.members = new ArrayList<>(members);
        }
        this.createdAt = createdAt;
    }

    public String getGroupId() {
        return groupId;
    }

    public void setGroupId(String groupId) {
        this.groupId = groupId;
    }

    public String getGroupName() {
        return groupName;
    }

    public void setGroupName(String groupName) {
        this.groupName = groupName;
    }

    public String getOwner() {
        return owner;
    }

    public void setOwner(String owner) {
        this.owner = owner;
    }

    public List<String> getMembers() {
        return members;
    }

    public void setMembers(List<String> members) {
        this.members = members != null ? new ArrayList<>(members) : new ArrayList<>();
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }
}
