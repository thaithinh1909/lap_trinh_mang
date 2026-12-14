package com.hybridp2p.common.ui;

import javax.swing.BorderFactory;
import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Centralized Light/Dark Design System tokens and FlatLaf UIManager configuration
 * shared across both Client and Admin desktop applications.
 */
public final class UiTheme {

    @FunctionalInterface
    public interface ThemeListener {
        void onThemeChanged(boolean darkMode);
    }

    private static volatile boolean darkMode = false;
    private static final List<ThemeListener> LISTENERS = new CopyOnWriteArrayList<>();

    private UiTheme() {
    }

    public static boolean isDarkMode() {
        return darkMode;
    }

    public static void setDarkMode(boolean dark) {
        darkMode = dark;
    }

    public static void addThemeListener(ThemeListener listener) {
        if (listener != null && !LISTENERS.contains(listener)) {
            LISTENERS.add(listener);
        }
    }

    public static void removeThemeListener(ThemeListener listener) {
        LISTENERS.remove(listener);
    }

    public static void notifyThemeListeners() {
        boolean dark = darkMode;
        for (ThemeListener l : LISTENERS) {
            l.onThemeChanged(dark);
        }
    }

    /**
     * Applies consistent modern FlatLaf defaults (thin rounded scrollbars, soft corners, borderless scrollpanes).
     */
    public static void applyUIManagerDefaults(boolean dark) {
        darkMode = dark;
        UIManager.put("defaultFont", new Font("Segoe UI", Font.PLAIN, 13));
        UIManager.put("Component.arc", 12);
        UIManager.put("Button.arc", 12);
        UIManager.put("TextComponent.arc", 16);
        UIManager.put("CheckBox.arc", 6);
        UIManager.put("ProgressBar.arc", 999);

        UIManager.put("ScrollBar.width", 7);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.trackArc", 999);
        UIManager.put("ScrollBar.showButtons", false);

        UIManager.put("ScrollPane.border", BorderFactory.createEmptyBorder());
        UIManager.put("SplitPane.dividerSize", 1);
        UIManager.put("SplitPaneDivider.border", BorderFactory.createEmptyBorder());

        UIManager.put("Table.showVerticalLines", false);
        UIManager.put("Table.showHorizontalLines", false);
        UIManager.put("Table.intercellSpacing", new Dimension(0, 0));
        UIManager.put("Table.focusCellHighlightBorder", BorderFactory.createEmptyBorder());
    }

    // --- Semantic Color Palette ---

    public static Color railBg() {
        return darkMode ? new Color(0x0F172A) : new Color(0x1E293B);
    }

    public static Color railHoverBg() {
        return darkMode ? new Color(0x1E293B) : new Color(0x334155);
    }

    public static Color railActiveBg() {
        return accent();
    }

    public static Color sidebarBg() {
        return darkMode ? new Color(0x161E2E) : new Color(0xF8FAFC);
    }

    public static Color chatBg() {
        return darkMode ? new Color(0x0B1120) : new Color(0xEFF3F8);
    }

    public static Color cardBg() {
        return darkMode ? new Color(0x1E293B) : new Color(0xFFFFFF);
    }

    public static Color elevatedBg() {
        return darkMode ? new Color(0x243247) : new Color(0xF1F5F9);
    }

    public static Color inputBg() {
        return darkMode ? new Color(0x1E293B) : new Color(0xFFFFFF);
    }

    public static Color accent() {
        return darkMode ? new Color(0x3B82F6) : new Color(0x2563EB);
    }

    public static Color accentDark() {
        return darkMode ? new Color(0x2563EB) : new Color(0x1D4ED8);
    }

    public static Color accentSoft() {
        return darkMode ? new Color(0x1E3A5F) : new Color(0xDBEAFE);
    }

    public static Color online() {
        return new Color(0x10B981);
    }

    public static Color onlineSoft() {
        return darkMode ? new Color(0x064E3B) : new Color(0xD1FAE5);
    }

    public static Color onlineText() {
        return darkMode ? new Color(0x6EE7B7) : new Color(0x065F46);
    }

    public static Color danger() {
        return new Color(0xEF4444);
    }

    public static Color dangerSoft() {
        return darkMode ? new Color(0x7F1D1D) : new Color(0xFEE2E2);
    }

    public static Color dangerText() {
        return darkMode ? new Color(0xFCA5A5) : new Color(0x991B1B);
    }

    public static Color warning() {
        return new Color(0xF59E0B);
    }

    public static Color warningSoft() {
        return darkMode ? new Color(0x78350F) : new Color(0xFEF3C7);
    }

    public static Color warningText() {
        return darkMode ? new Color(0xFCD34D) : new Color(0x92400E);
    }

    public static Color purple() {
        return new Color(0x8B5CF6);
    }

    public static Color borderHairline() {
        return darkMode ? new Color(0x2D3B4E) : new Color(0xE2E8F0);
    }

    public static Color textPrimary() {
        return darkMode ? new Color(0xF1F5F9) : new Color(0x0F172A);
    }

    public static Color textSecondary() {
        return darkMode ? new Color(0x94A3B8) : new Color(0x64748B);
    }

    public static Color hoverRowBg() {
        return darkMode ? new Color(0x1E293B) : new Color(0xEEF2F7);
    }

    public static Color selectedRowBg() {
        return darkMode ? new Color(0x1E3A5F) : new Color(0xE0ECFF);
    }

    public static Color zebraRowBg() {
        return darkMode ? new Color(0x1A2436) : new Color(0xF8FAFC);
    }

    public static Color pillNoticeBg() {
        return darkMode ? new Color(0x1E293B) : new Color(0xE2E8F0);
    }

    public static Color consoleBg() {
        return new Color(0x0B1120);
    }

    public static Color consoleBorder() {
        return new Color(0x1E293B);
    }
}
