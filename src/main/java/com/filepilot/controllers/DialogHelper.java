package com.filepilot.controllers;

import com.filepilot.config.AppConfig;
import com.filepilot.config.AppContext;
import com.filepilot.config.ThemeManager;
import com.filepilot.models.ConflictAction;
import com.filepilot.models.ConflictResolution;
import com.filepilot.models.FileItem;
import com.filepilot.models.FileTag;
import com.filepilot.utilities.FormatUtils;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Separator;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Shared themed dialogs for error display, confirmation, conflict resolution, and file properties.
 */
public final class DialogHelper {

    private DialogHelper() {
    }

    public static void showError(Window owner, AppConfig config, String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.initOwner(owner);
        alert.setTitle(title);
        alert.setHeaderText(title);
        alert.setContentText(message);
        styleDialog(alert, config);
        alert.showAndWait();
    }

    public static void showInfo(Window owner, AppConfig config, String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.initOwner(owner);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        styleDialog(alert, config);
        alert.showAndWait();
    }

    public static boolean confirm(Window owner, AppConfig config, String title, String header, String body) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.initOwner(owner);
        alert.setTitle(title);
        alert.setHeaderText(header);
        alert.setContentText(body);
        styleDialog(alert, config);
        Optional<ButtonType> res = alert.showAndWait();
        return res.isPresent() && res.get() == ButtonType.OK;
    }

    public static Optional<String> promptText(Window owner, AppConfig config, String title, String label, String initialValue) {
        TextInputDialog dlg = new TextInputDialog(initialValue);
        dlg.initOwner(owner);
        dlg.setTitle(title);
        dlg.setHeaderText(null);
        dlg.setContentText(label);
        styleDialog(dlg, config);
        return dlg.showAndWait().map(String::trim).filter(s -> !s.isEmpty());
    }

    private static void styleDialog(javafx.scene.control.Dialog<?> dialog, AppConfig config) {
        if (config != null && dialog.getDialogPane().getScene() != null) {
            ThemeManager.applyTheme(dialog.getDialogPane().getScene(), config);
        }
        dialog.setOnShowing(e -> {
            if (config != null && dialog.getDialogPane().getScene() != null) {
                ThemeManager.applyTheme(dialog.getDialogPane().getScene(), config);
            }
        });
    }

    /**
     * Thread-safe conflict resolution dialog that can be invoked from a background worker thread.
     */
    public static ConflictResolution askConflictResolution(Window owner, AppConfig config, Path source, Path target) {
        if (Platform.isFxApplicationThread()) {
            return showConflictModal(owner, config, source, target);
        }
        CompletableFuture<ConflictResolution> future = new CompletableFuture<>();
        Platform.runLater(() -> future.complete(showConflictModal(owner, config, source, target)));
        try {
            return future.get();
        } catch (Exception e) {
            return new ConflictResolution(ConflictAction.CANCEL, false);
        }
    }

    private static ConflictResolution showConflictModal(Window owner, AppConfig config, Path source, Path target) {
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.APPLICATION_MODAL);
        stage.setTitle("File Conflict — " + source.getFileName());

        FileItem srcItem = FileItem.fromPath(source);
        FileItem dstItem = FileItem.fromPath(target);

        VBox root = new VBox(12);
        root.getStyleClass().add("app-root");
        root.setPadding(new Insets(16));

        Label header = new Label("An item with the same name already exists in the destination.");
        header.setStyle("-fx-font-weight: bold; -fx-font-size: 1.05em;");

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(6);
        grid.getStyleClass().add("card-panel");

        grid.add(new Label("Source:"), 0, 0);
        grid.add(new Label(srcItem.getPath().toString()), 1, 0);
        grid.add(new Label("Size / Modified:"), 0, 1);
        grid.add(new Label(srcItem.getFormattedSize() + "  |  " + srcItem.getFormattedModifiedTime()), 1, 1);

        grid.add(new Label("Existing Target:"), 0, 2);
        grid.add(new Label(dstItem.getPath().toString()), 1, 2);
        grid.add(new Label("Size / Modified:"), 0, 3);
        grid.add(new Label(dstItem.getFormattedSize() + "  |  " + dstItem.getFormattedModifiedTime()), 1, 3);

        Label compareLabel = new Label("");
        compareLabel.setWrapText(true);
        compareLabel.getStyleClass().add("muted-label");

        CheckBox applyAll = new CheckBox("Apply this choice to all remaining conflicts");

        final ConflictAction[] chosen = {ConflictAction.CANCEL};

        Button btnReplace = new Button("Replace");
        btnReplace.getStyleClass().add("primary-btn");
        btnReplace.setOnAction(e -> {
            chosen[0] = ConflictAction.REPLACE;
            stage.close();
        });

        Button btnSkip = new Button("Skip");
        btnSkip.getStyleClass().add("toolbar-btn");
        btnSkip.setOnAction(e -> {
            chosen[0] = ConflictAction.SKIP;
            stage.close();
        });

        Button btnKeepBoth = new Button("Keep Both");
        btnKeepBoth.getStyleClass().add("toolbar-btn");
        btnKeepBoth.setOnAction(e -> {
            chosen[0] = ConflictAction.KEEP_BOTH;
            stage.close();
        });

        Button btnCompare = new Button("Compare");
        btnCompare.getStyleClass().add("toolbar-btn");
        btnCompare.setOnAction(e -> {
            String srcHash = Files.isRegularFile(source) ? computeSha256Quick(source) : "<Directory>";
            String dstHash = Files.isRegularFile(target) ? computeSha256Quick(target) : "<Directory>";
            boolean same = srcHash.equals(dstHash) && Files.isRegularFile(source) && Files.isRegularFile(target);
            compareLabel.setText("Source SHA-256: " + srcHash + "\nTarget SHA-256: " + dstHash
                    + (same ? "\nResult: Files have identical content." : "\nResult: Contents differ."));
            stage.sizeToScene();
        });

        Button btnCancel = new Button("Cancel");
        btnCancel.getStyleClass().add("danger-btn");
        btnCancel.setOnAction(e -> {
            chosen[0] = ConflictAction.CANCEL;
            stage.close();
        });

        HBox buttons = new HBox(8, btnReplace, btnSkip, btnKeepBoth, btnCompare, btnCancel);
        ButtonBar.setButtonData(btnCancel, ButtonBar.ButtonData.CANCEL_CLOSE);

        root.getChildren().addAll(header, grid, compareLabel, applyAll, buttons);
        Scene scene = new Scene(root, 620, 320);
        ThemeManager.applyTheme(scene, config);
        stage.setScene(scene);
        stage.showAndWait();

        return new ConflictResolution(chosen[0], applyAll.isSelected());
    }

    public static void showPropertiesDialog(Window owner, AppContext ctx, FileItem item) {
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.APPLICATION_MODAL);
        stage.setTitle("Properties — " + item.getName());

        VBox root = new VBox(12);
        root.getStyleClass().add("app-root");
        root.setPadding(new Insets(16));

        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(8);
        grid.getStyleClass().add("card-panel");

        int row = 0;
        addPropRow(grid, row++, "Name:", item.getName());
        addPropRow(grid, row++, "Type:", item.getTypeDescription());
        addPropRow(grid, row++, "Location:", item.getPath().getParent() != null ? item.getPath().getParent().toString() : item.getPath().toString());
        addPropRow(grid, row++, "Full Path:", item.getPath().toString());
        addPropRow(grid, row++, "Size:", item.isDirectory() ? "Folder (computing...)" : FormatUtils.formatSize(item.getSizeBytes()) + " (" + item.getSizeBytes() + " bytes)");
        addPropRow(grid, row++, "Created:", FormatUtils.formatTimestampWithSeconds(item.getCreatedTime()));
        addPropRow(grid, row++, "Modified:", FormatUtils.formatTimestampWithSeconds(item.getModifiedTime()));
        addPropRow(grid, row++, "Attributes:", (item.isReadOnly() ? "Read-only " : "Writable ")
                + (item.isHidden() ? "| Hidden " : "")
                + (item.isSymbolicLink() ? "| Symbolic Link" : ""));

        Label hashValue = new Label(item.isDirectory() ? "N/A for directories" : "Click 'Compute SHA-256' to calculate");
        hashValue.setWrapText(true);
        Button calcHashBtn = new Button("Compute SHA-256");
        calcHashBtn.getStyleClass().add("toolbar-btn");
        calcHashBtn.setDisable(item.isDirectory());
        calcHashBtn.setOnAction(e -> {
            calcHashBtn.setDisable(true);
            hashValue.setText("Calculating...");
            Thread t = new Thread(() -> {
                String hash = computeSha256Quick(item.getPath());
                Platform.runLater(() -> {
                    hashValue.setText(hash);
                    calcHashBtn.setDisable(false);
                });
            }, "prop-hash");
            t.setDaemon(true);
            t.start();
        });
        grid.add(new Label("SHA-256:"), 0, row);
        grid.add(new VBox(4, hashValue, calcHashBtn), 1, row++);

        // File tags section persisted in SQLite
        Label tagsHeader = new Label("File Tags (persisted in SQLite)");
        tagsHeader.setStyle("-fx-font-weight: bold;");
        ListView<String> tagsList = new ListView<>();
        tagsList.setPrefHeight(90);
        Runnable refreshTags = () -> {
            tagsList.getItems().clear();
            List<FileTag> tags = ctx.getFileTagRepository().findByFile(item.getPath().toString());
            for (FileTag ft : tags) {
                tagsList.getItems().add(ft.tag());
            }
        };
        refreshTags.run();

        TextField newTagField = new TextField();
        newTagField.setPromptText("Enter tag (e.g. Important, Tax-2026)...");
        HBox.setHgrow(newTagField, Priority.ALWAYS);
        Button addTagBtn = new Button("Add Tag");
        addTagBtn.getStyleClass().add("primary-btn");
        addTagBtn.setOnAction(e -> {
            if (!newTagField.getText().isBlank()) {
                ctx.getFileTagRepository().addTag(item.getPath().toString(), newTagField.getText(), ctx.getAppConfig().getAccentColor());
                newTagField.clear();
                refreshTags.run();
            }
        });
        Button removeTagBtn = new Button("Remove Selected");
        removeTagBtn.getStyleClass().add("toolbar-btn");
        removeTagBtn.setOnAction(e -> {
            String sel = tagsList.getSelectionModel().getSelectedItem();
            if (sel != null) {
                ctx.getFileTagRepository().removeTag(item.getPath().toString(), sel);
                refreshTags.run();
            }
        });

        HBox tagInputRow = new HBox(6, newTagField, addTagBtn, removeTagBtn);

        Button closeBtn = new Button("Close");
        closeBtn.getStyleClass().add("primary-btn");
        closeBtn.setOnAction(e -> stage.close());
        HBox footer = new HBox(closeBtn);
        footer.setStyle("-fx-alignment: CENTER_RIGHT;");

        root.getChildren().addAll(grid, new Separator(), tagsHeader, tagsList, tagInputRow, footer);
        Scene scene = new Scene(root, 560, 520);
        ThemeManager.applyTheme(scene, ctx.getAppConfig());
        stage.setScene(scene);
        stage.show();
    }

    private static void addPropRow(GridPane grid, int row, String label, String value) {
        Label k = new Label(label);
        k.getStyleClass().add("muted-label");
        Label v = new Label(value == null ? "" : value);
        v.setWrapText(true);
        grid.add(k, 0, row);
        grid.add(v, 1, row);
    }

    public static String computeSha256Quick(Path path) {
        try (InputStream in = Files.newInputStream(path)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (IOException | java.security.NoSuchAlgorithmException e) {
            return "Error: " + e.getMessage();
        }
    }
}
