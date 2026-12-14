package com.hybridp2p.admin;

import com.hybridp2p.admin.ui.AdminLoginFrame;
import com.hybridp2p.admin.ui.AdminThemeManager;
import com.hybridp2p.common.util.ConfigUtil;

import javax.swing.SwingUtilities;
import java.util.Properties;

/**
 * Entry point for the Java RMI Admin application.
 */
public class AdminMain {

    public static void main(String[] args) {
        System.setProperty("sun.rmi.transport.connectionTimeout", "4000");
        System.setProperty("sun.rmi.transport.tcp.responseTimeout", "5000");

        Properties config = ConfigUtil.load("admin-config.properties");
        boolean dark = "dark".equalsIgnoreCase(config.getProperty("theme", "light"));

        SwingUtilities.invokeLater(() -> {
            AdminThemeManager.applyTheme(dark);
            new AdminLoginFrame().setVisible(true);
        });
    }
}
