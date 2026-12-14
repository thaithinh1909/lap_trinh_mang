package com.hybridp2p.common.util;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Network interface discovery utilities to identify real LAN IPv4 addresses
 * (filtering out loopback and virtual hypervisor/VPN adapters when possible)
 * and enumerate subnet broadcast targets.
 */
public final class NetworkUtil {

    private NetworkUtil() {
    }

    public static String detectLanIp() {
        List<String> preferred = new ArrayList<>();
        List<String> fallbackSiteLocal = new ArrayList<>();
        List<String> fallbackNonLoopback = new ArrayList<>();

        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces != null) {
                for (NetworkInterface nif : Collections.list(interfaces)) {
                    if (!nif.isUp() || nif.isLoopback() || nif.isPointToPoint()) {
                        continue;
                    }
                    String nameLower = (nif.getName() + " " + nif.getDisplayName()).toLowerCase();
                    boolean virtualAdapter = nif.isVirtual()
                            || nameLower.contains("vmware")
                            || nameLower.contains("virtualbox")
                            || nameLower.contains("vbox")
                            || nameLower.contains("hyper-v")
                            || nameLower.contains("vethernet")
                            || nameLower.contains("wsl")
                            || nameLower.contains("docker")
                            || nameLower.contains("radmin")
                            || nameLower.contains("hamachi")
                            || nameLower.contains("loopback")
                            || nameLower.contains("zerotier")
                            || nameLower.contains("tailscale");

                    for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                        if (!(addr instanceof Inet4Address) || addr.isLoopbackAddress() || addr.isLinkLocalAddress()) {
                            continue;
                        }
                        String ip = addr.getHostAddress();
                        if (addr.isSiteLocalAddress()) {
                            if (!virtualAdapter) {
                                preferred.add(ip);
                            } else {
                                fallbackSiteLocal.add(ip);
                            }
                        } else {
                            fallbackNonLoopback.add(ip);
                        }
                    }
                }
            }
        } catch (SocketException ignored) {
            // Fall back to InetAddress.getLocalHost() below
        }

        if (!preferred.isEmpty()) {
            // Prefer 192.168.x.x or 10.x.x.x physical adapters first if multiple exist
            for (String ip : preferred) {
                if (ip.startsWith("192.168.") || ip.startsWith("10.")) {
                    return ip;
                }
            }
            return preferred.get(0);
        }
        if (!fallbackSiteLocal.isEmpty()) {
            return fallbackSiteLocal.get(0);
        }
        if (!fallbackNonLoopback.isEmpty()) {
            return fallbackNonLoopback.get(0);
        }
        try {
            return InetAddress.getLocalHost().getHostAddress();
        } catch (UnknownHostException e) {
            return "0.0.0.0";
        }
    }

    public static List<InetAddress> getBroadcastAddresses() {
        Set<InetAddress> result = new LinkedHashSet<>();
        try {
            result.add(InetAddress.getByName("255.255.255.255"));
        } catch (UnknownHostException ignored) {
        }
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces != null) {
                for (NetworkInterface nif : Collections.list(interfaces)) {
                    if (!nif.isUp() || nif.isLoopback()) {
                        continue;
                    }
                    for (InterfaceAddress ia : nif.getInterfaceAddresses()) {
                        InetAddress broadcast = ia.getBroadcast();
                        if (broadcast instanceof Inet4Address) {
                            result.add(broadcast);
                        }
                    }
                }
            }
        } catch (SocketException ignored) {
        }
        return new ArrayList<>(result);
    }
}
