package com.filepilot.config;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.filepilot.repositories.SettingsRepository;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Manages customizable keyboard shortcuts persisted in SQLite.
 */
public class ShortcutManager {

    private static final Logger LOG = LoggerFactory.getLogger(ShortcutManager.class);
    private static final String SETTINGS_KEY = "keyboard_shortcuts";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public enum Action {
        COPY("Copy", "Ctrl+C"),
        CUT("Cut", "Ctrl+X"),
        PASTE("Paste", "Ctrl+V"),
        SELECT_ALL("Select All", "Ctrl+A"),
        RENAME("Rename", "F2"),
        DELETE_RECYCLE("Move to Recycle Bin", "Delete"),
        DELETE_PERMANENT("Permanent Delete", "Shift+Delete"),
        NEW_TAB("New Tab", "Ctrl+N"),
        CLOSE_TAB("Close Tab", "Ctrl+W"),
        SEARCH("Search", "Ctrl+F"),
        BACK("Back", "Alt+Left"),
        FORWARD("Forward", "Alt+Right"),
        REFRESH("Refresh", "F5"),
        DUPLICATE("Duplicate", "Ctrl+D"),
        NEW_FOLDER("New Folder", "Ctrl+Shift+N"),
        REOPEN_CLOSED_TAB("Reopen Closed Tab", "Ctrl+Shift+T"),
        SWITCH_PANE("Switch Pane Focus", "Tab");

        private final String displayName;
        private final String defaultCombo;

        Action(String displayName, String defaultCombo) {
            this.displayName = displayName;
            this.defaultCombo = defaultCombo;
        }

        public String getDisplayName() {
            return displayName;
        }

        public String getDefaultCombo() {
            return defaultCombo;
        }
    }

    private final SettingsRepository settingsRepo;
    private final Map<Action, String> bindings = new LinkedHashMap<>();

    public ShortcutManager(SettingsRepository settingsRepo) {
        this.settingsRepo = settingsRepo;
        load();
    }

    public void load() {
        bindings.clear();
        for (Action a : Action.values()) {
            bindings.put(a, a.getDefaultCombo());
        }
        settingsRepo.get(SETTINGS_KEY).ifPresent(json -> {
            try {
                Map<String, String> stored = MAPPER.readValue(json, new TypeReference<>() {});
                for (Map.Entry<String, String> entry : stored.entrySet()) {
                    try {
                        Action a = Action.valueOf(entry.getKey());
                        if (entry.getValue() != null && !entry.getValue().isBlank()) {
                            bindings.put(a, entry.getValue().trim());
                        }
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            } catch (Exception e) {
                LOG.warn("Failed to parse custom shortcuts, using defaults", e);
            }
        });
    }

    public void save() {
        try {
            Map<String, String> raw = new LinkedHashMap<>();
            bindings.forEach((k, v) -> raw.put(k.name(), v));
            settingsRepo.set(SETTINGS_KEY, MAPPER.writeValueAsString(raw));
        } catch (Exception e) {
            LOG.error("Failed to save custom shortcuts", e);
        }
    }

    public void resetDefaults() {
        for (Action a : Action.values()) {
            bindings.put(a, a.getDefaultCombo());
        }
        save();
    }

    public String getBinding(Action action) {
        return bindings.getOrDefault(action, action.getDefaultCombo());
    }

    public void setBinding(Action action, String comboText) {
        KeyCombination parsed = parseCombination(comboText);
        if (parsed == null) {
            throw new IllegalArgumentException("Invalid key combination: " + comboText);
        }
        bindings.put(action, comboText.trim());
        save();
    }

    public Map<Action, String> getAllBindings() {
        return Collections.unmodifiableMap(bindings);
    }

    public boolean matches(Action action, KeyEvent event) {
        String combo = getBinding(action);
        KeyCombination kc = parseCombination(combo);
        return kc != null && kc.match(event);
    }

    public static KeyCombination parseCombination(String comboText) {
        if (comboText == null || comboText.isBlank()) {
            return null;
        }
        try {
            String normalized = comboText.trim()
                    .replace("Ctrl+", "Shortcut+")
                    .replace("ctrl+", "Shortcut+");
            // Handle single keys like F2, F5, Delete, Tab
            if (!normalized.contains("+")) {
                KeyCode code = KeyCode.getKeyCode(normalized);
                if (code == null) {
                    code = KeyCode.valueOf(normalized.toUpperCase());
                }
                return new KeyCodeCombination(code);
            }
            return KeyCombination.keyCombination(normalized);
        } catch (Exception e) {
            return null;
        }
    }
}
