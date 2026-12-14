package com.hybridp2p.admin.ui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.hybridp2p.common.ui.UiTheme;

import javax.swing.UIManager;

/**
 * Manages FlatLaf Light/Dark themes and centralized UiTheme design tokens for Admin UI.
 */
public final class AdminThemeManager {

    private AdminThemeManager() {
    }

    public static void applyTheme(boolean dark) {
        try {
            UiTheme.applyUIManagerDefaults(dark);
            if (dark) {
                UIManager.setLookAndFeel(new FlatDarkLaf());
            } else {
                UIManager.setLookAndFeel(new FlatLightLaf());
            }
            UiTheme.applyUIManagerDefaults(dark);
            FlatLaf.updateUI();
            UiTheme.notifyThemeListeners();
        } catch (Exception ignored) {
        }
    }

    public static boolean isDarkMode() {
        return UiTheme.isDarkMode();
    }
}
