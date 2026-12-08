package com.filepilot.config;

import com.filepilot.models.TabState;
import com.filepilot.models.ViewMode;
import com.filepilot.repositories.SettingsRepository;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Persisted application configuration backed by SQLite application_settings.
 */
public class AppConfig {

    public enum ThemeMode {
        DARK, LIGHT
    }

    public enum StartupBehavior {
        RESTORE_TABS("Restore previous tabs"),
        DEFAULT_FOLDERS("Open default folders"),
        HOME("Open Home / Quick Access");

        private final String label;

        StartupBehavior(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    private final SettingsRepository settingsRepo;

    public AppConfig(SettingsRepository settingsRepo) {
        this.settingsRepo = settingsRepo;
    }

    public ThemeMode getTheme() {
        String v = settingsRepo.get("theme").orElse("DARK");
        try {
            return ThemeMode.valueOf(v);
        } catch (IllegalArgumentException e) {
            return ThemeMode.DARK;
        }
    }

    public void setTheme(ThemeMode theme) {
        settingsRepo.set("theme", theme.name());
    }

    public String getAccentColor() {
        return settingsRepo.get("accent_color").orElse("#3B82F6");
    }

    public void setAccentColor(String hexColor) {
        settingsRepo.set("accent_color", hexColor);
    }

    public int getFontSize() {
        return getInt("font_size", 13);
    }

    public void setFontSize(int size) {
        settingsRepo.set("font_size", Integer.toString(Math.max(11, Math.min(20, size))));
    }

    public int getIconSize() {
        return getInt("icon_size", 48);
    }

    public void setIconSize(int size) {
        settingsRepo.set("icon_size", Integer.toString(size));
    }

    public ViewMode getDefaultView() {
        String v = settingsRepo.get("default_view").orElse("DETAILS");
        try {
            return ViewMode.valueOf(v);
        } catch (IllegalArgumentException e) {
            return ViewMode.DETAILS;
        }
    }

    public void setDefaultView(ViewMode mode) {
        settingsRepo.set("default_view", mode.name());
    }

    public TabState.SortField getDefaultSortField() {
        String v = settingsRepo.get("default_sort_field").orElse("NAME");
        try {
            return TabState.SortField.valueOf(v);
        } catch (IllegalArgumentException e) {
            return TabState.SortField.NAME;
        }
    }

    public void setDefaultSortField(TabState.SortField field) {
        settingsRepo.set("default_sort_field", field.name());
    }

    public boolean isDefaultSortAscending() {
        return getBoolean("default_sort_ascending", true);
    }

    public void setDefaultSortAscending(boolean asc) {
        settingsRepo.set("default_sort_ascending", Boolean.toString(asc));
    }

    public boolean isShowHiddenFiles() {
        return getBoolean("show_hidden_files", false);
    }

    public void setShowHiddenFiles(boolean show) {
        settingsRepo.set("show_hidden_files", Boolean.toString(show));
    }

    public boolean isShowFileExtensions() {
        return getBoolean("show_file_extensions", true);
    }

    public void setShowFileExtensions(boolean show) {
        settingsRepo.set("show_file_extensions", Boolean.toString(show));
    }

    public boolean isConfirmDeletion() {
        return getBoolean("confirm_deletion", true);
    }

    public void setConfirmDeletion(boolean confirm) {
        settingsRepo.set("confirm_deletion", Boolean.toString(confirm));
    }

    public boolean isConfirmOverwrite() {
        return getBoolean("confirm_overwrite", true);
    }

    public void setConfirmOverwrite(boolean confirm) {
        settingsRepo.set("confirm_overwrite", Boolean.toString(confirm));
    }

    public boolean isPreviewEnabled() {
        return getBoolean("preview_enabled", true);
    }

    public void setPreviewEnabled(boolean enabled) {
        settingsRepo.set("preview_enabled", Boolean.toString(enabled));
    }

    public int getMaxPreviewSizeMb() {
        return getInt("max_preview_size_mb", 16);
    }

    public void setMaxPreviewSizeMb(int mb) {
        settingsRepo.set("max_preview_size_mb", Integer.toString(Math.max(1, mb)));
    }

    public String getDefaultDownloadLocation() {
        return settingsRepo.get("default_download_location")
                .orElse(Paths.get(System.getProperty("user.home"), "Downloads").toString());
    }

    public void setDefaultDownloadLocation(String path) {
        settingsRepo.set("default_download_location", path);
    }

    public boolean isAutomationEnabled() {
        return getBoolean("automation_enabled", false);
    }

    public void setAutomationEnabled(boolean enabled) {
        settingsRepo.set("automation_enabled", Boolean.toString(enabled));
    }

    public String getLanguage() {
        return settingsRepo.get("language").orElse("English (en-US)");
    }

    public void setLanguage(String language) {
        settingsRepo.set("language", language);
    }

    public StartupBehavior getStartupBehavior() {
        String v = settingsRepo.get("startup_behavior").orElse("RESTORE_TABS");
        try {
            return StartupBehavior.valueOf(v);
        } catch (IllegalArgumentException e) {
            return StartupBehavior.RESTORE_TABS;
        }
    }

    public void setStartupBehavior(StartupBehavior behavior) {
        settingsRepo.set("startup_behavior", behavior.name());
    }

    public boolean isDualPaneVisible() {
        return getBoolean("dual_pane_visible", true);
    }

    public void setDualPaneVisible(boolean visible) {
        settingsRepo.set("dual_pane_visible", Boolean.toString(visible));
    }

    public Set<String> getAuthorizedAutomationFolders() {
        String raw = settingsRepo.get("authorized_automation_folders").orElse("");
        if (raw.isBlank()) {
            return new LinkedHashSet<>();
        }
        return Arrays.stream(raw.split("\\|"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    public void addAuthorizedAutomationFolder(Path folder) {
        Set<String> set = getAuthorizedAutomationFolders();
        set.add(folder.toAbsolutePath().normalize().toString());
        settingsRepo.set("authorized_automation_folders", String.join("|", set));
    }

    public void removeAuthorizedAutomationFolder(String folder) {
        Set<String> set = getAuthorizedAutomationFolders();
        set.remove(folder);
        settingsRepo.set("authorized_automation_folders", String.join("|", set));
    }

    public boolean isFolderAuthorizedForAutomation(Path folder) {
        Path normalized = folder.toAbsolutePath().normalize();
        for (String auth : getAuthorizedAutomationFolders()) {
            Path authPath = Paths.get(auth).toAbsolutePath().normalize();
            if (normalized.equals(authPath) || normalized.startsWith(authPath)) {
                return true;
            }
        }
        return false;
    }

    public List<String> getPinnedNetworkLocations() {
        String raw = settingsRepo.get("network_locations").orElse("");
        if (raw.isBlank()) {
            return new ArrayList<>();
        }
        return Arrays.stream(raw.split("\\|"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toCollection(ArrayList::new));
    }

    public void addNetworkLocation(String uncPath) {
        List<String> list = getPinnedNetworkLocations();
        if (!list.contains(uncPath)) {
            list.add(uncPath);
            settingsRepo.set("network_locations", String.join("|", list));
        }
    }

    public void removeNetworkLocation(String uncPath) {
        List<String> list = getPinnedNetworkLocations();
        list.remove(uncPath);
        settingsRepo.set("network_locations", String.join("|", list));
    }

    private boolean getBoolean(String key, boolean defaultVal) {
        return settingsRepo.get(key).map(Boolean::parseBoolean).orElse(defaultVal);
    }

    private int getInt(String key, int defaultVal) {
        return settingsRepo.get(key).map(v -> {
            try {
                return Integer.parseInt(v);
            } catch (NumberFormatException e) {
                return defaultVal;
            }
        }).orElse(defaultVal);
    }
}
