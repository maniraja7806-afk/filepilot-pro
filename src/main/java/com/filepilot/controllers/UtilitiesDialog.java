package com.filepilot.controllers;

import com.filepilot.config.AppContext;
import com.filepilot.config.ThemeManager;
import com.filepilot.services.preview.FilePreviewService;
import com.filepilot.services.security.HashService;
import com.filepilot.services.security.SecureDeleteService;
import com.filepilot.services.utilities.AdvancedUtilitiesService;
import com.filepilot.utilities.FormatUtils;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Advanced Utilities Suite: Hash Calculator & Verifier, Honest Extension Inspector & Image Converter,
 * Image Metadata Viewer, File Size Converter, File Splitter & Merger, and Optional Secure File Deletion.
 */
public class UtilitiesDialog {

    private final AppContext ctx;
    private final Path initialFile;
    private final Runnable onFilesChanged;

    private final HashService hashService = new HashService();
    private final AdvancedUtilitiesService utilService = new AdvancedUtilitiesService();
    private final SecureDeleteService secureDeleteService = new SecureDeleteService();
    private final FilePreviewService previewService = new FilePreviewService();

    public UtilitiesDialog(AppContext ctx, Path initialFile, Runnable onFilesChanged) {
        this.ctx = ctx;
        this.initialFile = initialFile;
        this.onFilesChanged = onFilesChanged;
    }

    public void show(Window owner) {
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.NONE);
        stage.setTitle("FilePilot Pro — Advanced Utilities Suite");

        TabPane tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        // --- TAB 1: Hash Calculator & SHA-256 Verifier ---
        TextField hashFileField = new TextField(initialFile != null ? initialFile.toString() : "");
        HBox.setHgrow(hashFileField, Priority.ALWAYS);
        Button browseHashBtn = new Button("Browse...");
        browseHashBtn.getStyleClass().add("toolbar-btn");
        browseHashBtn.setOnAction(e -> {
            File f = new FileChooser().showOpenDialog(stage);
            if (f != null) hashFileField.setText(f.getAbsolutePath());
        });
        ComboBox<HashService.Algorithm> algoCombo = new ComboBox<>(FXCollections.observableArrayList(HashService.Algorithm.values()));
        algoCombo.setValue(HashService.Algorithm.SHA256);
        TextField expectedHashField = new TextField();
        expectedHashField.setPromptText("Optional expected hash to verify against...");
        TextArea hashOutput = new TextArea();
        hashOutput.setEditable(false);
        hashOutput.setPrefHeight(130);

        Button calcHashBtn = new Button("Calculate & Verify");
        calcHashBtn.getStyleClass().add("primary-btn");
        calcHashBtn.setOnAction(e -> {
            if (hashFileField.getText().isBlank()) return;
            Path p = Paths.get(hashFileField.getText().trim());
            HashService.Algorithm algo = algoCombo.getValue();
            String expected = expectedHashField.getText().trim();
            hashOutput.setText("Computing " + algo.getJcaName() + "...");
            Thread t = new Thread(() -> {
                try {
                    String actual = hashService.computeHash(p, algo, new AtomicBoolean(false));
                    StringBuilder sb = new StringBuilder();
                    sb.append(algo.getJcaName()).append(": ").append(actual);
                    if (!expected.isEmpty()) {
                        boolean match = actual.equalsIgnoreCase(expected);
                        sb.append("\nVerification: ").append(match ? "MATCHES expected checksum" : "MISMATCH!");
                    }
                    Platform.runLater(() -> hashOutput.setText(sb.toString()));
                } catch (Exception ex) {
                    Platform.runLater(() -> hashOutput.setText("Error: " + ex.getMessage()));
                }
            }, "util-hash");
            t.setDaemon(true);
            t.start();
        });
        VBox hashTab = new VBox(10,
                new HBox(8, hashFileField, browseHashBtn, algoCombo),
                expectedHashField,
                calcHashBtn,
                hashOutput);
        hashTab.setPadding(new Insets(12));

        // --- TAB 2: Extension Inspector & Real Image Converter ---
        TextField convFileField = new TextField(initialFile != null ? initialFile.toString() : "");
        HBox.setHgrow(convFileField, Priority.ALWAYS);
        Button browseConvBtn = new Button("Browse...");
        browseConvBtn.getStyleClass().add("toolbar-btn");
        browseConvBtn.setOnAction(e -> {
            File f = new FileChooser().showOpenDialog(stage);
            if (f != null) convFileField.setText(f.getAbsolutePath());
        });
        Label inspectResultLbl = new Label("Inspect magic bytes to detect true format; never falsely renames extensions.");
        inspectResultLbl.setWrapText(true);
        Button inspectBtn = new Button("Inspect True Format");
        inspectBtn.getStyleClass().add("toolbar-btn");
        inspectBtn.setOnAction(e -> {
            if (convFileField.getText().isBlank()) return;
            try {
                var res = utilService.inspectMagicBytes(Paths.get(convFileField.getText().trim()));
                inspectResultLbl.setText(String.format("File: %s | Declared: .%s | Detected Signature: %s | Consistent: %s",
                        res.fileName(), res.declaredExtension(), res.detectedFormat(), res.matchesExtension() ? "Yes" : "MISMATCH"));
            } catch (Exception ex) {
                DialogHelper.showError(stage, ctx.getAppConfig(), "Inspection Failed", ex.getMessage());
            }
        });

        ComboBox<String> targetImgFmt = new ComboBox<>(FXCollections.observableArrayList("png", "jpg", "bmp", "gif"));
        targetImgFmt.setValue("png");
        Button convertImgBtn = new Button("Convert Image (Real Transcode)");
        convertImgBtn.getStyleClass().add("primary-btn");
        convertImgBtn.setOnAction(e -> {
            if (convFileField.getText().isBlank()) return;
            Path src = Paths.get(convFileField.getText().trim());
            String fmt = targetImgFmt.getValue();
            Path out = src.resolveSibling(FormatUtils.getBaseName(src.getFileName().toString()) + "_converted." + fmt);
            try {
                Path res = utilService.convertImageFormat(src, out, fmt);
                if (onFilesChanged != null) onFilesChanged.run();
                DialogHelper.showInfo(stage, ctx.getAppConfig(), "Image Converted", "Converted image saved to:\n" + res);
            } catch (Exception ex) {
                DialogHelper.showError(stage, ctx.getAppConfig(), "Conversion Failed", ex.getMessage());
            }
        });

        TableView<Map.Entry<String, String>> mdTable = new TableView<>();
        TableColumn<Map.Entry<String, String>, String> mdKey = new TableColumn<>("Metadata Tag");
        mdKey.setPrefWidth(260);
        mdKey.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getKey()));
        TableColumn<Map.Entry<String, String>, String> mdVal = new TableColumn<>("Value");
        mdVal.setPrefWidth(360);
        mdVal.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getValue()));
        mdTable.getColumns().addAll(mdKey, mdVal);
        VBox.setVgrow(mdTable, Priority.ALWAYS);

        Button readMdBtn = new Button("View Image / Media Metadata");
        readMdBtn.getStyleClass().add("toolbar-btn");
        readMdBtn.setOnAction(e -> {
            if (convFileField.getText().isBlank()) return;
            Map<String, String> md = previewService.extractMetadata(Paths.get(convFileField.getText().trim()));
            mdTable.setItems(FXCollections.observableArrayList(md.entrySet()));
        });

        VBox inspectTab = new VBox(10,
                new HBox(8, convFileField, browseConvBtn),
                new HBox(8, inspectBtn, targetImgFmt, convertImgBtn, readMdBtn),
                inspectResultLbl,
                mdTable);
        inspectTab.setPadding(new Insets(12));

        // --- TAB 3: File Splitter & Merger ---
        TextField splitFileField = new TextField(initialFile != null ? initialFile.toString() : "");
        HBox.setHgrow(splitFileField, Priority.ALWAYS);
        Button browseSplitBtn = new Button("File to Split...");
        browseSplitBtn.getStyleClass().add("toolbar-btn");
        browseSplitBtn.setOnAction(e -> {
            File f = new FileChooser().showOpenDialog(stage);
            if (f != null) splitFileField.setText(f.getAbsolutePath());
        });
        Spinner<Integer> chunkMbSpin = new Spinner<>(1, 4096, 10);
        Button splitBtn = new Button("Split File");
        splitBtn.getStyleClass().add("primary-btn");
        splitBtn.setOnAction(e -> {
            if (splitFileField.getText().isBlank()) return;
            Path src = Paths.get(splitFileField.getText().trim());
            DirectoryChooser dc = new DirectoryChooser();
            File dir = dc.showDialog(stage);
            if (dir == null) return;
            try {
                List<Path> parts = utilService.splitFile(src, dir.toPath(), chunkMbSpin.getValue() * 1024L * 1024L);
                if (onFilesChanged != null) onFilesChanged.run();
                DialogHelper.showInfo(stage, ctx.getAppConfig(), "Split Complete", "Created " + parts.size() + " part file(s).");
            } catch (Exception ex) {
                DialogHelper.showError(stage, ctx.getAppConfig(), "Split Failed", ex.getMessage());
            }
        });

        ListView<String> mergeList = new ListView<>();
        mergeList.setPrefHeight(160);
        Button addPartsBtn = new Button("Add Part Files (in order)...");
        addPartsBtn.getStyleClass().add("toolbar-btn");
        addPartsBtn.setOnAction(e -> {
            List<File> fs = new FileChooser().showOpenMultipleDialog(stage);
            if (fs != null) fs.forEach(f -> mergeList.getItems().add(f.getAbsolutePath()));
        });
        Button clearPartsBtn = new Button("Clear");
        clearPartsBtn.getStyleClass().add("toolbar-btn");
        clearPartsBtn.setOnAction(e -> mergeList.getItems().clear());
        Button mergeBtn = new Button("Merge Files...");
        mergeBtn.getStyleClass().add("primary-btn");
        mergeBtn.setOnAction(e -> {
            if (mergeList.getItems().isEmpty()) return;
            File out = new FileChooser().showSaveDialog(stage);
            if (out == null) return;
            try {
                utilService.mergeFiles(mergeList.getItems().stream().map(Paths::get).toList(), out.toPath());
                if (onFilesChanged != null) onFilesChanged.run();
                DialogHelper.showInfo(stage, ctx.getAppConfig(), "Merge Complete", "Merged file saved to:\n" + out.getAbsolutePath());
            } catch (Exception ex) {
                DialogHelper.showError(stage, ctx.getAppConfig(), "Merge Failed", ex.getMessage());
            }
        });

        VBox splitMergeTab = new VBox(10,
                new Label("Split Large File:"),
                new HBox(8, splitFileField, browseSplitBtn, new Label("Chunk (MB):"), chunkMbSpin, splitBtn),
                new Label("Merge Part Files:"),
                mergeList,
                new HBox(8, addPartsBtn, clearPartsBtn, mergeBtn));
        splitMergeTab.setPadding(new Insets(12));

        // --- TAB 4: File Size Converter & Secure Delete ---
        TextField sizeValField = new TextField("1024");
        ComboBox<String> sizeUnitCombo = new ComboBox<>(FXCollections.observableArrayList("Bytes", "KB (1000)", "MB (1000^2)", "GB (1000^3)", "KiB (1024)", "MiB (1024^2)", "GiB (1024^3)"));
        sizeUnitCombo.setValue("MiB (1024^2)");
        TextArea sizeConvOutput = new TextArea();
        sizeConvOutput.setEditable(false);
        sizeConvOutput.setPrefHeight(140);
        Button convSizeBtn = new Button("Convert Size");
        convSizeBtn.getStyleClass().add("primary-btn");
        convSizeBtn.setOnAction(e -> {
            try {
                double v = Double.parseDouble(sizeValField.getText().trim());
                double bytes = switch (sizeUnitCombo.getValue()) {
                    case "KB (1000)" -> v * 1_000.0;
                    case "MB (1000^2)" -> v * 1_000_000.0;
                    case "GB (1000^3)" -> v * 1_000_000_000.0;
                    case "KiB (1024)" -> v * 1024.0;
                    case "MiB (1024^2)" -> v * 1024.0 * 1024.0;
                    case "GiB (1024^3)" -> v * 1024.0 * 1024.0 * 1024.0;
                    default -> v;
                };
                sizeConvOutput.setText(String.format(
                        "Bytes: %.0f\nBinary KiB: %.4f\nBinary MiB: %.6f\nBinary GiB: %.6f\nDecimal KB: %.4f\nDecimal MB: %.6f\nDecimal GB: %.6f",
                        bytes, bytes / 1024.0, bytes / (1024.0 * 1024.0), bytes / (1024.0 * 1024.0 * 1024.0),
                        bytes / 1000.0, bytes / 1_000_000.0, bytes / 1_000_000_000.0));
            } catch (NumberFormatException ex) {
                sizeConvOutput.setText("Enter a valid numeric value.");
            }
        });

        TextField secDelField = new TextField();
        HBox.setHgrow(secDelField, Priority.ALWAYS);
        Button browseSecDelBtn = new Button("Select File...");
        browseSecDelBtn.getStyleClass().add("toolbar-btn");
        browseSecDelBtn.setOnAction(e -> {
            File f = new FileChooser().showOpenDialog(stage);
            if (f != null) secDelField.setText(f.getAbsolutePath());
        });
        Spinner<Integer> passesSpin = new Spinner<>(1, 7, 3);
        Button secDelBtn = new Button("Securely Overwrite & Delete");
        secDelBtn.getStyleClass().add("danger-btn");
        secDelBtn.setOnAction(e -> {
            if (secDelField.getText().isBlank()) return;
            Path p = Paths.get(secDelField.getText().trim());
            if (!DialogHelper.confirm(stage, ctx.getAppConfig(), "Confirm Secure File Deletion",
                    "Permanently overwrite (" + passesSpin.getValue() + " pass(es)) and delete '" + p.getFileName() + "'?",
                    "This cannot be undone and bypasses the Recycle Bin. Note: On SSDs with wear-leveling, BitLocker/Vault encryption is recommended for hardware-level privacy.")) {
                return;
            }
            try {
                secureDeleteService.secureDelete(p, passesSpin.getValue());
                if (onFilesChanged != null) onFilesChanged.run();
                secDelField.clear();
                DialogHelper.showInfo(stage, ctx.getAppConfig(), "Securely Deleted", "File overwritten and permanently deleted.");
            } catch (Exception ex) {
                DialogHelper.showError(stage, ctx.getAppConfig(), "Secure Delete Failed", ex.getMessage());
            }
        });

        VBox miscTab = new VBox(10,
                new Label("File Size Converter:"),
                new HBox(8, sizeValField, sizeUnitCombo, convSizeBtn),
                sizeConvOutput,
                new Label("Optional Secure File Deletion (multi-pass overwrite):"),
                new HBox(8, secDelField, browseSecDelBtn, new Label("Passes:"), passesSpin, secDelBtn));
        miscTab.setPadding(new Insets(12));

        tabs.getTabs().addAll(
                new Tab("Hash & Verify", hashTab),
                new Tab("Format & Image Tools", inspectTab),
                new Tab("Splitter & Merger", splitMergeTab),
                new Tab("Size Converter & Secure Delete", miscTab)
        );

        VBox root = new VBox(tabs);
        root.getStyleClass().add("app-root");
        VBox.setVgrow(tabs, Priority.ALWAYS);

        Scene scene = new Scene(root, 780, 520);
        ThemeManager.applyTheme(scene, ctx.getAppConfig());
        stage.setScene(scene);
        stage.show();
    }
}
