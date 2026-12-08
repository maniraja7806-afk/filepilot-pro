package com.filepilot.controllers;

import com.filepilot.config.AppContext;
import com.filepilot.config.ThemeManager;
import com.filepilot.services.security.VaultService;
import com.filepilot.utilities.FormatUtils;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Password-protected local AES-256-GCM encrypted vault dialog.
 */
public class VaultDialog {

    private final AppContext ctx;
    private final List<Path> initialFiles;
    private final VaultService vaultService;
    private final Runnable onFilesChanged;

    public VaultDialog(AppContext ctx, List<Path> initialFiles, Runnable onFilesChanged) {
        this.ctx = ctx;
        this.initialFiles = initialFiles;
        this.vaultService = new VaultService(ctx.getSettingsRepository());
        this.onFilesChanged = onFilesChanged;
    }

    public void show(Window owner) {
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.APPLICATION_MODAL);
        stage.setTitle("FilePilot Pro — AES-256-GCM Security Vault");

        Label infoLbl = new Label(vaultService.isVaultInitialized()
                ? "Enter your master vault password to unlock encrypted files. Passwords are never stored in plain text."
                : "Create a master password (min 6 chars) to initialize your local AES-256-GCM encrypted vault.");
        infoLbl.setWrapText(true);

        PasswordField masterPwdField = new PasswordField();
        masterPwdField.setPromptText("Master Vault Password...");
        HBox.setHgrow(masterPwdField, Priority.ALWAYS);

        Button unlockBtn = new Button(vaultService.isVaultInitialized() ? "Unlock Vault" : "Initialize Vault");
        unlockBtn.getStyleClass().add("primary-btn");

        TableView<Path> vaultTable = new TableView<>();
        TableColumn<Path, String> nameCol = new TableColumn<>("Encrypted Vault Entry");
        nameCol.setPrefWidth(360);
        nameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getFileName().toString()));
        TableColumn<Path, String> sizeCol = new TableColumn<>("Encrypted Size");
        sizeCol.setPrefWidth(120);
        sizeCol.setCellValueFactory(c -> {
            try {
                return new SimpleStringProperty(FormatUtils.formatSize(Files.size(c.getValue())));
            } catch (Exception e) {
                return new SimpleStringProperty("-");
            }
        });
        vaultTable.getColumns().addAll(nameCol, sizeCol);
        vaultTable.setDisable(true);
        VBox.setVgrow(vaultTable, Priority.ALWAYS);

        Button encryptAddBtn = new Button("Encrypt & Add File...");
        encryptAddBtn.getStyleClass().add("primary-btn");
        encryptAddBtn.setDisable(true);

        Button decryptExtractBtn = new Button("Decrypt & Export...");
        decryptExtractBtn.getStyleClass().add("toolbar-btn");
        decryptExtractBtn.setDisable(true);

        Button deleteVaultBtn = new Button("Remove Encrypted Copy");
        deleteVaultBtn.getStyleClass().add("danger-btn");
        deleteVaultBtn.setDisable(true);

        Label statusLbl = new Label("Vault locked.");
        final char[][] unlockedPassword = {null};

        Runnable refreshTable = () -> vaultTable.setItems(FXCollections.observableArrayList(vaultService.listVaultFiles()));

        unlockBtn.setOnAction(e -> {
            char[] pwd = masterPwdField.getText().toCharArray();
            if (!vaultService.isVaultInitialized()) {
                try {
                    vaultService.initializeVaultPassword(pwd);
                    unlockBtn.setText("Unlock Vault");
                } catch (Exception ex) {
                    DialogHelper.showError(stage, ctx.getAppConfig(), "Vault Setup Failed", ex.getMessage());
                    return;
                }
            } else if (!vaultService.verifyVaultPassword(pwd)) {
                DialogHelper.showError(stage, ctx.getAppConfig(), "Access Denied", "Incorrect vault password.");
                return;
            }
            unlockedPassword[0] = pwd;
            vaultTable.setDisable(false);
            encryptAddBtn.setDisable(false);
            decryptExtractBtn.setDisable(false);
            deleteVaultBtn.setDisable(false);
            statusLbl.setText("Vault unlocked at: " + vaultService.getVaultDirectory());
            refreshTable.run();
        });

        encryptAddBtn.setOnAction(e -> {
            if (unlockedPassword[0] == null) return;
            FileChooser fc = new FileChooser();
            List<File> chosen = fc.showOpenMultipleDialog(stage);
            if (chosen != null) {
                for (File f : chosen) {
                    Path out = vaultService.getVaultDirectory().resolve(f.getName() + ".fpvault");
                    vaultService.encryptFile(f.toPath(), out, unlockedPassword[0]);
                }
                refreshTable.run();
                statusLbl.setText("Encrypted " + chosen.size() + " file(s) (originals preserved).");
            }
        });

        decryptExtractBtn.setOnAction(e -> {
            if (unlockedPassword[0] == null) return;
            Path sel = vaultTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            DirectoryChooser dc = new DirectoryChooser();
            File dest = dc.showDialog(stage);
            if (dest != null) {
                try {
                    Path out = vaultService.decryptFile(sel, dest.toPath(), unlockedPassword[0]);
                    if (onFilesChanged != null) onFilesChanged.run();
                    DialogHelper.showInfo(stage, ctx.getAppConfig(), "Decrypted", "Decrypted file to:\n" + out);
                } catch (Exception ex) {
                    DialogHelper.showError(stage, ctx.getAppConfig(), "Decryption Failed", ex.getMessage());
                }
            }
        });

        deleteVaultBtn.setOnAction(e -> {
            Path sel = vaultTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            if (DialogHelper.confirm(stage, ctx.getAppConfig(), "Delete Encrypted Vault File",
                    "Permanently remove '" + sel.getFileName() + "' from the vault?", "")) {
                try {
                    Files.deleteIfExists(sel);
                    refreshTable.run();
                } catch (Exception ex) {
                    DialogHelper.showError(stage, ctx.getAppConfig(), "Error", ex.getMessage());
                }
            }
        });

        VBox root = new VBox(10,
                infoLbl,
                new HBox(8, masterPwdField, unlockBtn),
                new HBox(8, encryptAddBtn, decryptExtractBtn, deleteVaultBtn),
                vaultTable,
                statusLbl);
        root.setPadding(new Insets(14));
        root.getStyleClass().add("app-root");

        Scene scene = new Scene(root, 680, 480);
        ThemeManager.applyTheme(scene, ctx.getAppConfig());
        stage.setScene(scene);
        stage.showAndWait();
    }
}
