package com.hybridp2p.common.model;

import java.io.Serializable;

/**
 * Aggregated server statistics returned to Admin Dashboard over Java RMI.
 */
public class AdminStats implements Serializable {
    private static final long serialVersionUID = 1L;

    private int totalUsers;
    private int onlineUsers;
    private int totalGroups;
    private int totalActiveConnections;
    private String serverLanIp;
    private long serverStartTime;
    private long uptimeSeconds;

    public AdminStats() {
    }

    public AdminStats(int totalUsers, int onlineUsers, int totalGroups, int totalActiveConnections,
                      String serverLanIp, long serverStartTime, long uptimeSeconds) {
        this.totalUsers = totalUsers;
        this.onlineUsers = onlineUsers;
        this.totalGroups = totalGroups;
        this.totalActiveConnections = totalActiveConnections;
        this.serverLanIp = serverLanIp;
        this.serverStartTime = serverStartTime;
        this.uptimeSeconds = uptimeSeconds;
    }

    public int getTotalUsers() {
        return totalUsers;
    }

    public void setTotalUsers(int totalUsers) {
        this.totalUsers = totalUsers;
    }

    public int getOnlineUsers() {
        return onlineUsers;
    }

    public void setOnlineUsers(int onlineUsers) {
        this.onlineUsers = onlineUsers;
    }

    public int getTotalGroups() {
        return totalGroups;
    }

    public void setTotalGroups(int totalGroups) {
        this.totalGroups = totalGroups;
    }

    public int getTotalActiveConnections() {
        return totalActiveConnections;
    }

    public void setTotalActiveConnections(int totalActiveConnections) {
        this.totalActiveConnections = totalActiveConnections;
    }

    public String getServerLanIp() {
        return serverLanIp;
    }

    public void setServerLanIp(String serverLanIp) {
        this.serverLanIp = serverLanIp;
    }

    public long getServerStartTime() {
        return serverStartTime;
    }

    public void setServerStartTime(long serverStartTime) {
        this.serverStartTime = serverStartTime;
    }

    private int totalBlocks;

    public long getUptimeSeconds() {
        return uptimeSeconds;
    }

    public void setUptimeSeconds(long uptimeSeconds) {
        this.uptimeSeconds = uptimeSeconds;
    }

    public int getTotalBlocks() {
        return totalBlocks;
    }

    public void setTotalBlocks(int totalBlocks) {
        this.totalBlocks = totalBlocks;
    }

    public int getTotalRooms() {
        return totalGroups;
    }
}
