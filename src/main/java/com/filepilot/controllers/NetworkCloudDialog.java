package com.filepilot.controllers;

import com.filepilot.config.AppContext;
import com.filepilot.config.ThemeManager;
import com.filepilot.services.filesystem.CloudProviderService;
import com.filepilot.utilities.PathSecurityUtils;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.awt.Desktop;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * Manages Windows UNC network locations and honest OAuth2/local-sync cloud providers.
 */
public class NetworkCloudDialog {

    private final AppContext ctx;
    private final CloudProviderService cloudService;
    private final Consumer<Path> onNavigate;
    private final Runnable onSidebarRefresh;

    public NetworkCloudDialog(AppContext ctx, Consumer<Path> onNavigate, Runnable onSidebarRefresh) {
        this.ctx = ctx;
        this.cloudService = new CloudProviderService(ctx.getSettingsRepository());
        this.onNavigate = onNavigate;
        this.onSidebarRefresh = onSidebarRefresh;
    }

    public void show(Window owner) {
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.APPLICATION_MODAL);
        stage.setTitle("FilePilot Pro — Network & Cloud Providers");

        // --- Network Shares ---
        TextField uncField = new TextField("\\\\server\\share");
        HBox.setHgrow(uncField, Priority.ALWAYS);
        ListView<String> uncList = new ListView<>(FXCollections.observableArrayList(ctx.getAppConfig().getPinnedNetworkLocations()));
        uncList.setPrefHeight(110);

        Button addUncBtn = new Button("Add & Open UNC Path");
        addUncBtn.getStyleClass().add("primary-btn");
        addUncBtn.setOnAction(e -> {
            String raw = uncField.getText().trim();
            if (!raw.isEmpty()) {
                ctx.getAppConfig().addNetworkLocation(raw);
                uncList.getItems().setAll(ctx.getAppConfig().getPinnedNetworkLocations());
                if (onSidebarRefresh != null) onSidebarRefresh.run();
                Path p = PathSecurityUtils.parsePathSafe(raw);
                if (p != null && Files.isDirectory(p) && onNavigate != null) {
                    onNavigate.accept(p);
                    stage.close();
                } else {
                    DialogHelper.showInfo(stage, ctx.getAppConfig(), "Saved Network Location",
                            "Saved " + raw + ". Note: Path is not currently reachable or requires Windows credentials.");
                }
            }
        });

        Button removeUncBtn = new Button("Remove Selected");
        removeUncBtn.getStyleClass().add("toolbar-btn");
        removeUncBtn.setOnAction(e -> {
            String sel = uncList.getSelectionModel().getSelectedItem();
            if (sel != null) {
                ctx.getAppConfig().removeNetworkLocation(sel);
                uncList.getItems().setAll(ctx.getAppConfig().getPinnedNetworkLocations());
                if (onSidebarRefresh != null) onSidebarRefresh.run();
            }
        });

        // --- Cloud Providers (Honest OAuth2 & Local Sync Detection) ---
        Label cloudNote = new Label(
                "Cloud integrations require official OAuth2 Client IDs and user browser authorization. "
                        + "FilePilot Pro never simulates fake cloud connections; if a local desktop sync folder is installed, you can open it directly.");
        cloudNote.setWrapText(true);
        cloudNote.getStyleClass().add("muted-label");

        TableView<CloudProviderService.CloudAccountStatus> cloudTable = new TableView<>();
        TableColumn<CloudProviderService.CloudAccountStatus, String> vCol = new TableColumn<>("Provider");
        vCol.setPrefWidth(140);
        vCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().vendor().getDisplayName()));
        TableColumn<CloudProviderService.CloudAccountStatus, String> sCol = new TableColumn<>("Connection Status");
        sCol.setPrefWidth(320);
        sCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().statusMessage()));
        TableColumn<CloudProviderService.CloudAccountStatus, String> syncCol = new TableColumn<>("Detected Local Sync Folder");
        syncCol.setPrefWidth(230);
        syncCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().detectedLocalSyncFolder() != null ? c.getValue().detectedLocalSyncFolder().toString() : "Not installed locally"));
        cloudTable.getColumns().addAll(vCol, sCol, syncCol);
        cloudTable.setItems(FXCollections.observableArrayList(cloudService.getProviderStatuses()));
        VBox.setVgrow(cloudTable, Priority.ALWAYS);

        Button configOauthBtn = new Button("Configure OAuth2 Client ID...");
        configOauthBtn.getStyleClass().add("toolbar-btn");
        configOauthBtn.setOnAction(e -> {
            var sel = cloudTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            DialogHelper.promptText(stage, ctx.getAppConfig(),
                    sel.vendor().getDisplayName() + " OAuth2 Client ID",
                    "Enter your official OAuth2 Client ID (" + sel.vendor().getApiBaseUrl() + "):",
                    sel.clientId())
                    .ifPresent(cid -> {
                        cloudService.saveClientId(sel.vendor(), cid);
                        cloudTable.setItems(FXCollections.observableArrayList(cloudService.getProviderStatuses()));
                        try {
                            if (Desktop.isDesktopSupported()) {
                                Desktop.getDesktop().browse(URI.create(sel.vendor().getOauthAuthorizeEndpoint()
                                        + "?client_id=" + cid + "&response_type=code"));
                            }
                        } catch (Exception ignored) {
                        }
                    });
        });

        Button openSyncBtn = new Button("Open Local Sync Folder");
        openSyncBtn.getStyleClass().add("primary-btn");
        openSyncBtn.setOnAction(e -> {
            var sel = cloudTable.getSelectionModel().getSelectedItem();
            if (sel != null && sel.detectedLocalSyncFolder() != null && onNavigate != null) {
                onNavigate.accept(sel.detectedLocalSyncFolder());
                stage.close();
            } else {
                DialogHelper.showInfo(stage, ctx.getAppConfig(), "No Sync Folder",
                        "No local sync folder was detected for the selected cloud provider.");
            }
        });

        VBox root = new VBox(10,
                new Label("Network Shared Folders (UNC / Mapped Drives):"),
                new HBox(8, uncField, addUncBtn, removeUncBtn),
                uncList,
                new Label("Cloud Storage Providers:"),
                cloudNote,
                cloudTable,
                new HBox(8, configOauthBtn, openSyncBtn));
        root.setPadding(new Insets(14));
        root.getStyleClass().add("app-root");

        Scene scene = new Scene(root, 760, 540);
        ThemeManager.applyTheme(scene, ctx.getAppConfig());
        stage.setScene(scene);
        stage.show();
    }
}
