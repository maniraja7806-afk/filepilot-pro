package com.filepilot.config;

import javafx.scene.Scene;

import java.net.URL;

/**
 * Applies Dark / Light themes, accent colors, and font scaling to JavaFX scenes.
 */
public final class ThemeManager {

    private ThemeManager() {
    }

    public static void applyTheme(Scene scene, AppConfig config) {
        if (scene == null) {
            return;
        }
        scene.getStylesheets().clear();
        URL baseCss = ThemeManager.class.getResource("/css/base.css");
        if (baseCss != null) {
            scene.getStylesheets().add(baseCss.toExternalForm());
        }
        String themeFile = config.getTheme() == AppConfig.ThemeMode.LIGHT
                ? "/css/light-theme.css"
                : "/css/dark-theme.css";
        URL themeCss = ThemeManager.class.getResource(themeFile);
        if (themeCss != null) {
            scene.getStylesheets().add(themeCss.toExternalForm());
        }

        if (scene.getRoot() != null) {
            String accent = config.getAccentColor();
            int fontSize = config.getFontSize();
            scene.getRoot().setStyle(String.format(
                    "-fx-font-size: %dpx; -fp-accent: %s;",
                    fontSize,
                    accent
            ));
        }
    }
}
