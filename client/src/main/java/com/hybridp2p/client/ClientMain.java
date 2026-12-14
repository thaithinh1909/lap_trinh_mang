package com.hybridp2p.client;

import com.hybridp2p.client.ui.ClientLoginFrame;
import com.hybridp2p.client.ui.ClientThemeManager;
import com.hybridp2p.common.util.ConfigUtil;

import javax.swing.SwingUtilities;
import java.util.Properties;

/**
 * Entry point for the Hybrid P2P Client Swing application.
 */
public class ClientMain {

    public static void main(String[] args) {
        Properties config = ConfigUtil.load(ClientSessionContext.CONFIG_FILE);
        boolean dark = "dark".equalsIgnoreCase(config.getProperty("theme", "light"));

        SwingUtilities.invokeLater(() -> {
            ClientThemeManager.applyTheme(dark);
            new ClientLoginFrame().setVisible(true);
        });
    }
}
