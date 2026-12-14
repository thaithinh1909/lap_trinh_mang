package com.hybridp2p.common.rmi;

import com.hybridp2p.common.model.AdminChatMessage;
import com.hybridp2p.common.model.AdminLoginResult;
import com.hybridp2p.common.model.AdminOnlineUser;
import com.hybridp2p.common.model.AdminStats;
import com.hybridp2p.common.model.GroupInfo;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;

/**
 * Remote interface exposed by Server over Java RMI (Registry 1099, Export 1100)
 * for remote administration across LAN.
 */
public interface AdminRmiService extends Remote {

    boolean ping() throws RemoteException;

    AdminLoginResult login(String username, String password) throws RemoteException;

    void logout(String adminToken) throws RemoteException;

    AdminStats getStats(String adminToken) throws RemoteException;

    List<AdminOnlineUser> getOnlineUsers(String adminToken) throws RemoteException;

    List<GroupInfo> getGroups(String adminToken) throws RemoteException;

    List<String> getAllRegisteredUsernames(String adminToken) throws RemoteException;

    boolean kickUser(String adminToken, String username, String reason) throws RemoteException;

    void broadcastAnnouncement(String adminToken, String message) throws RemoteException;

    void sendDirectMessageToUser(String adminSessionToken, String targetUsername, String content) throws RemoteException;

    List<AdminChatMessage> getAdminMessages(String adminSessionToken) throws RemoteException;
}
