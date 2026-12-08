package com.filepilot.controllers;

import com.filepilot.config.AppConfig;
import com.filepilot.config.AppContext;
import com.filepilot.config.ShortcutManager;
import com.filepilot.config.ThemeManager;
import com.filepilot.models.TabState;
import com.filepilot.models.ViewMode;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.File;
import java.nio.file.Path;
import java.util.Map;

/**
 * Full settings dialog persisting all preferences, authorized automation folders,
 * cache controls, and customizable keyboard shortcuts.
 */
public class SettingsDialog {

    private final AppContext ctx;
    private final Runnable onSettingsSaved;

    public SettingsDialog(AppContext ctx, Runnable onSettingsSaved) {
        this.ctx = ctx;
        this.onSettingsSaved = onSettingsSaved;
    }

    public void show(Window owner) {
        AppConfig cfg = ctx.getAppConfig();
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.APPLICATION_MODAL);
        stage.setTitle("FilePilot Pro — Settings");

        TabPane tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        // --- Tab 1: Appearance ---
        GridPane appearanceGrid = createGrid();
        ComboBox<AppConfig.ThemeMode> themeCombo = new ComboBox<>(FXCollections.observableArrayList(AppConfig.ThemeMode.values()));
        themeCombo.setValue(cfg.getTheme());

        ComboBox<String> accentCombo = new ComboBox<>(FXCollections.observableArrayList(
                "#3B82F6", "#10B981", "#8B5CF6", "#F59E0B", "#EF4444", "#06B6D4", "#EC4899"));
        accentCombo.setEditable(true);
        accentCombo.setValue(cfg.getAccentColor());

        Spinner<Integer> fontSpinner = new Spinner<>(11, 20, cfg.getFontSize());
        ComboBox<Integer> iconSizeCombo = new ComboBox<>(FXCollections.observableArrayList(24, 32, 48, 64, 96));
        iconSizeCombo.setValue(cfg.getIconSize());

        ComboBox<String> langCombo = new ComboBox<>(FXCollections.observableArrayList("English (en-US)", "English (en-GB)"));
        langCombo.setValue(cfg.getLanguage());

        appearanceGrid.add(new Label("Theme:"), 0, 0);
        appearanceGrid.add(themeCombo, 1, 0);
        appearanceGrid.add(new Label("Accent Color (Hex):"), 0, 1);
        appearanceGrid.add(accentCombo, 1, 1);
        appearanceGrid.add(new Label("Font Size (px):"), 0, 2);
        appearanceGrid.add(fontSpinner, 1, 2);
        appearanceGrid.add(new Label("Grid Icon Size (px):"), 0, 3);
        appearanceGrid.add(iconSizeCombo, 1, 3);
        appearanceGrid.add(new Label("Language:"), 0, 4);
        appearanceGrid.add(langCombo, 1, 4);

        // --- Tab 2: Browser & Safety ---
        GridPane browserGrid = createGrid();
        ComboBox<ViewMode> defaultViewCombo = new ComboBox<>(FXCollections.observableArrayList(ViewMode.values()));
        defaultViewCombo.setValue(cfg.getDefaultView());

        ComboBox<TabState.SortField> defaultSortCombo = new ComboBox<>(FXCollections.observableArrayList(TabState.SortField.values()));
        defaultSortCombo.setValue(cfg.getDefaultSortField());
        CheckBox sortAscCheck = new CheckBox("Sort ascending by default");
        sortAscCheck.setSelected(cfg.isDefaultSortAscending());

        ComboBox<AppConfig.StartupBehavior> startupCombo = new ComboBox<>(FXCollections.observableArrayList(AppConfig.StartupBehavior.values()));
        startupCombo.setValue(cfg.getStartupBehavior());

        CheckBox showHiddenCheck = new CheckBox("Show hidden files and folders");
        showHiddenCheck.setSelected(cfg.isShowHiddenFiles());

        CheckBox showExtCheck = new CheckBox("Show file extensions");
        showExtCheck.setSelected(cfg.isShowFileExtensions());

        CheckBox confirmDeleteCheck = new CheckBox("Confirm before moving items to Recycle Bin");
        confirmDeleteCheck.setSelected(cfg.isConfirmDeletion());

        CheckBox confirmOverwriteCheck = new CheckBox("Confirm / prompt on file conflict (overwrite)");
        confirmOverwriteCheck.setSelected(cfg.isConfirmOverwrite());

        CheckBox previewEnabledCheck = new CheckBox("Enable right-panel file preview");
        previewEnabledCheck.setSelected(cfg.isPreviewEnabled());

        Spinner<Integer> maxPreviewMb = new Spinner<>(1, 256, cfg.getMaxPreviewSizeMb());

        TextField downloadLocField = new TextField(cfg.getDefaultDownloadLocation());
        HBox.setHgrow(downloadLocField, Priority.ALWAYS);
        Button browseDownloadBtn = new Button("Browse...");
        browseDownloadBtn.getStyleClass().add("toolbar-btn");
        browseDownloadBtn.setOnAction(e -> {
            DirectoryChooser dc = new DirectoryChooser();
            File chosen = dc.showDialog(stage);
            if (chosen != null) downloadLocField.setText(chosen.getAbsolutePath());
        });

        int r = 0;
        browserGrid.add(new Label("Startup Behavior:"), 0, r); browserGrid.add(startupCombo, 1, r++);
        browserGrid.add(new Label("Default View:"), 0, r); browserGrid.add(defaultViewCombo, 1, r++);
        browserGrid.add(new Label("Default Sort Field:"), 0, r); browserGrid.add(defaultSortCombo, 1, r++);
        browserGrid.add(sortAscCheck, 1, r++);
        browserGrid.add(showHiddenCheck, 1, r++);
        browserGrid.add(showExtCheck, 1, r++);
        browserGrid.add(confirmDeleteCheck, 1, r++);
        browserGrid.add(confirmOverwriteCheck, 1, r++);
        browserGrid.add(previewEnabledCheck, 1, r++);
        browserGrid.add(new Label("Max Text Preview (MB):"), 0, r); browserGrid.add(maxPreviewMb, 1, r++);
        browserGrid.add(new Label("Default Download Folder:"), 0, r);
        browserGrid.add(new HBox(6, downloadLocField, browseDownloadBtn), 1, r);

        // --- Tab 3: Automation & Cache ---
        VBox autoBox = new VBox(10);
        autoBox.setPadding(new Insets(14));
        CheckBox autoEnabledCheck = new CheckBox("Enable scheduled automation rules");
        autoEnabledCheck.setSelected(cfg.isAutomationEnabled());

        Label authHeader = new Label("Authorized Automation Folders (explicit permission required):");
        ListView<String> authList = new ListView<>(FXCollections.observableArrayList(cfg.getAuthorizedAutomationFolders()));
        authList.setPrefHeight(160);

        Button addAuthBtn = new Button("Authorize Folder...");
        addAuthBtn.getStyleClass().add("toolbar-btn");
        addAuthBtn.setOnAction(e -> {
            DirectoryChooser dc = new DirectoryChooser();
            File dir = dc.showDialog(stage);
            if (dir != null) {
                cfg.addAuthorizedAutomationFolder(dir.toPath());
                authList.getItems().setAll(cfg.getAuthorizedAutomationFolders());
            }
        });
        Button removeAuthBtn = new Button("Revoke Selected");
        removeAuthBtn.getStyleClass().add("toolbar-btn");
        removeAuthBtn.setOnAction(e -> {
            String sel = authList.getSelectionModel().getSelectedItem();
            if (sel != null) {
                cfg.removeAuthorizedAutomationFolder(sel);
                authList.getItems().setAll(cfg.getAuthorizedAutomationFolders());
            }
        });

        Label cacheLabel = new Label("Cache & History Management:");
        Button clearRecentBtn = new Button("Clear Recent Locations History");
        clearRecentBtn.getStyleClass().add("toolbar-btn");
        clearRecentBtn.setOnAction(e -> {
            ctx.getRecentLocationRepository().clearAll();
            DialogHelper.showInfo(stage, cfg, "Cache Cleared", "Recent locations history has been cleared.");
        });

        autoBox.getChildren().addAll(autoEnabledCheck, authHeader, authList, new HBox(8, addAuthBtn, removeAuthBtn), cacheLabel, clearRecentBtn);

        // --- Tab 4: Keyboard Shortcuts ---
        VBox shortcutBox = new VBox(10);
        shortcutBox.setPadding(new Insets(14));
        ShortcutManager sm = ctx.getShortcutManager();
        TableView<Map.Entry<ShortcutManager.Action, String>> scTable = new TableView<>();
        TableColumn<Map.Entry<ShortcutManager.Action, String>, String> actCol = new TableColumn<>("Action");
        actCol.setPrefWidth(220);
        actCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getKey().getDisplayName()));
        TableColumn<Map.Entry<ShortcutManager.Action, String>, String> keyCol = new TableColumn<>("Shortcut");
        keyCol.setPrefWidth(180);
        keyCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getValue()));
        scTable.getColumns().addAll(actCol, keyCol);
        scTable.getItems().setAll(sm.getAllBindings().entrySet());
        VBox.setVgrow(scTable, Priority.ALWAYS);

        TextField newComboField = new TextField();
        newComboField.setPromptText("e.g. Ctrl+Alt+F or F6");
        Button updateScBtn = new Button("Update Selected");
        updateScBtn.getStyleClass().add("toolbar-btn");
        updateScBtn.setOnAction(e -> {
            var sel = scTable.getSelectionModel().getSelectedItem();
            if (sel != null && !newComboField.getText().isBlank()) {
                try {
                    sm.setBinding(sel.getKey(), newComboField.getText());
                    scTable.getItems().setAll(sm.getAllBindings().entrySet());
                    newComboField.clear();
                } catch (IllegalArgumentException ex) {
                    DialogHelper.showError(stage, cfg, "Invalid Shortcut", ex.getMessage());
                }
            }
        });
        Button resetScBtn = new Button("Reset Defaults");
        resetScBtn.getStyleClass().add("toolbar-btn");
        resetScBtn.setOnAction(e -> {
            sm.resetDefaults();
            scTable.getItems().setAll(sm.getAllBindings().entrySet());
        });
        shortcutBox.getChildren().addAll(scTable, new HBox(8, newComboField, updateScBtn, resetScBtn));

        tabs.getTabs().addAll(
                new Tab("Appearance", appearanceGrid),
                new Tab("Browser & Safety", browserGrid),
                new Tab("Automation & Cache", autoBox),
                new Tab("Keyboard Shortcuts", shortcutBox)
        );

        Button saveBtn = new Button("Save & Apply");
        saveBtn.getStyleClass().add("primary-btn");
        saveBtn.setOnAction(e -> {
            cfg.setTheme(themeCombo.getValue());
            cfg.setAccentColor(accentCombo.getEditor().getText().isBlank() ? accentCombo.getValue() : accentCombo.getEditor().getText().trim());
            cfg.setFontSize(fontSpinner.getValue());
            cfg.setIconSize(iconSizeCombo.getValue());
            cfg.setLanguage(langCombo.getValue());
            cfg.setStartupBehavior(startupCombo.getValue());
            cfg.setDefaultView(defaultViewCombo.getValue());
            cfg.setDefaultSortField(defaultSortCombo.getValue());
            cfg.setDefaultSortAscending(sortAscCheck.isSelected());
            cfg.setShowHiddenFiles(showHiddenCheck.isSelected());
            cfg.setShowFileExtensions(showExtCheck.isSelected());
            cfg.setConfirmDeletion(confirmDeleteCheck.isSelected());
            cfg.setConfirmOverwrite(confirmOverwriteCheck.isSelected());
            cfg.setPreviewEnabled(previewEnabledCheck.isSelected());
            cfg.setMaxPreviewSizeMb(maxPreviewMb.getValue());
            cfg.setDefaultDownloadLocation(downloadLocField.getText().trim());
            cfg.setAutomationEnabled(autoEnabledCheck.isSelected());
            if (onSettingsSaved != null) {
                onSettingsSaved.run();
            }
            stage.close();
        });

        Button cancelBtn = new Button("Cancel");
        cancelBtn.getStyleClass().add("toolbar-btn");
        cancelBtn.setOnAction(e -> stage.close());

        HBox footer = new HBox(8, cancelBtn, saveBtn);
        footer.setStyle("-fx-alignment: CENTER_RIGHT; -fx-padding: 10 14 14 14;");

        VBox root = new VBox(tabs, footer);
        root.getStyleClass().add("app-root");
        VBox.setVgrow(tabs, Priority.ALWAYS);

        Scene scene = new Scene(root, 680, 560);
        ThemeManager.applyTheme(scene, cfg);
        stage.setScene(scene);
        stage.showAndWait();
    }

    private GridPane createGrid() {
        GridPane gp = new GridPane();
        gp.setHgap(14);
        gp.setVgap(10);
        gp.setPadding(new Insets(16));
        return gp;
    }
}
