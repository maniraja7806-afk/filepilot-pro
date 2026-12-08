package com.filepilot.controllers;

import com.filepilot.config.AppContext;
import com.filepilot.config.ThemeManager;
import com.filepilot.services.archive.ArchiveService;
import com.filepilot.utilities.FormatUtils;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.SelectionMode;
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
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * Full-featured Archive Manager dialog supporting ZIP, TAR, TAR.GZ, GZIP, BZIP2, and 7Z.
 */
public class ArchiveDialog {

    private final AppContext ctx;
    private final List<Path> initialSelection;
    private final Path currentFolder;
    private final Runnable onCompleted;
    private final ArchiveService archiveService = new ArchiveService();

    public ArchiveDialog(AppContext ctx, List<Path> initialSelection, Path currentFolder, Runnable onCompleted) {
        this.ctx = ctx;
        this.initialSelection = initialSelection;
        this.currentFolder = currentFolder;
        this.onCompleted = onCompleted;
    }

    public void show(Window owner) {
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.NONE);
        stage.setTitle("FilePilot Pro — Archive Manager");

        TabPane tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        // --- TAB 1: Inspect & Extract ---
        TextField archivePathField = new TextField();
        if (initialSelection != null && initialSelection.size() == 1 && !Files.isDirectory(initialSelection.get(0))) {
            String n = initialSelection.get(0).getFileName().toString().toLowerCase();
            if (n.endsWith(".zip") || n.endsWith(".tar") || n.endsWith(".tar.gz") || n.endsWith(".tgz")
                    || n.endsWith(".gz") || n.endsWith(".bz2") || n.endsWith(".7z")) {
                archivePathField.setText(initialSelection.get(0).toString());
            }
        }
        HBox.setHgrow(archivePathField, Priority.ALWAYS);

        PasswordField openPassField = new PasswordField();
        openPassField.setPromptText("ZIP password (if encrypted)");
        openPassField.setPrefWidth(170);

        ObservableList<ArchiveService.ArchiveEntryInfo> entries = FXCollections.observableArrayList();
        TableView<ArchiveService.ArchiveEntryInfo> entryTable = new TableView<>(entries);
        entryTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        TableColumn<ArchiveService.ArchiveEntryInfo, String> entryNameCol = new TableColumn<>("Entry Path");
        entryNameCol.setPrefWidth(340);
        entryNameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().name()));
        TableColumn<ArchiveService.ArchiveEntryInfo, String> entrySizeCol = new TableColumn<>("Size");
        entrySizeCol.setPrefWidth(95);
        entrySizeCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().directory() ? "<DIR>" : FormatUtils.formatSize(c.getValue().size())));
        TableColumn<ArchiveService.ArchiveEntryInfo, String> entryCompCol = new TableColumn<>("Compressed");
        entryCompCol.setPrefWidth(95);
        entryCompCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().compressedSize() >= 0 ? FormatUtils.formatSize(c.getValue().compressedSize()) : "-"));
        TableColumn<ArchiveService.ArchiveEntryInfo, String> entryEncCol = new TableColumn<>("Encrypted");
        entryEncCol.setPrefWidth(80);
        entryEncCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().encrypted() ? "Yes" : "No"));
        entryTable.getColumns().addAll(entryNameCol, entrySizeCol, entryCompCol, entryEncCol);
        VBox.setVgrow(entryTable, Priority.ALWAYS);

        Label inspectStatus = new Label("Select an archive to inspect its contents.");
        ProgressBar inspectProgress = new ProgressBar(0);
        inspectProgress.setPrefWidth(150);
        final AtomicBoolean[] extractCancel = {new AtomicBoolean(false)};

        Runnable loadEntries = () -> {
            if (archivePathField.getText().isBlank()) return;
            Path p = Paths.get(archivePathField.getText().trim());
            try {
                char[] pwd = openPassField.getText().toCharArray();
                List<ArchiveService.ArchiveEntryInfo> list = archiveService.listContents(p, pwd);
                entries.setAll(list);
                inspectStatus.setText("Loaded " + list.size() + " entry(ies).");
            } catch (Exception ex) {
                DialogHelper.showError(stage, ctx.getAppConfig(), "Archive Error", ex.getMessage());
            }
        };

        Button browseArchiveBtn = new Button("Browse...");
        browseArchiveBtn.getStyleClass().add("toolbar-btn");
        browseArchiveBtn.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            File f = fc.showOpenDialog(stage);
            if (f != null) {
                archivePathField.setText(f.getAbsolutePath());
                loadEntries.run();
            }
        });

        Button loadBtn = new Button("Load");
        loadBtn.getStyleClass().add("toolbar-btn");
        loadBtn.setOnAction(e -> loadEntries.run());

        Button extractAllBtn = new Button("Extract All...");
        extractAllBtn.getStyleClass().add("primary-btn");
        Button extractSelBtn = new Button("Extract Selected...");
        extractSelBtn.getStyleClass().add("toolbar-btn");
        Button verifyBtn = new Button("Verify Integrity");
        verifyBtn.getStyleClass().add("toolbar-btn");
        Button addZipBtn = new Button("Add Files (ZIP)");
        addZipBtn.getStyleClass().add("toolbar-btn");
        Button removeZipBtn = new Button("Remove Selected (ZIP)");
        removeZipBtn.getStyleClass().add("toolbar-btn");
        Button renameZipBtn = new Button("Rename Entry (ZIP)");
        renameZipBtn.getStyleClass().add("toolbar-btn");
        Button cancelExtractBtn = new Button("Cancel");
        cancelExtractBtn.getStyleClass().add("danger-btn");
        cancelExtractBtn.setDisable(true);

        java.util.function.Consumer<Boolean> doExtract = selectedOnly -> {
            if (archivePathField.getText().isBlank()) return;
            Path arch = Paths.get(archivePathField.getText().trim());
            Set<String> chosen = selectedOnly
                    ? entryTable.getSelectionModel().getSelectedItems().stream()
                    .map(ArchiveService.ArchiveEntryInfo::name).collect(Collectors.toSet())
                    : Set.of();
            if (selectedOnly && chosen.isEmpty()) {
                DialogHelper.showError(stage, ctx.getAppConfig(), "No Entries Selected", "Select one or more archive entries first.");
                return;
            }
            DirectoryChooser dc = new DirectoryChooser();
            if (currentFolder != null && Files.isDirectory(currentFolder)) {
                dc.setInitialDirectory(currentFolder.toFile());
            }
            File dest = dc.showDialog(stage);
            if (dest == null) return;

            extractCancel[0] = new AtomicBoolean(false);
            cancelExtractBtn.setDisable(false);
            inspectStatus.setText("Extracting...");
            char[] pwd = openPassField.getText().toCharArray();

            Thread t = new Thread(() -> {
                try {
                    archiveService.extractArchive(arch, dest.toPath(), chosen, pwd,
                            (done, total) -> Platform.runLater(() -> inspectProgress.setProgress((double) done / Math.max(1, total))),
                            extractCancel[0]);
                    Platform.runLater(() -> {
                        cancelExtractBtn.setDisable(true);
                        inspectProgress.setProgress(1.0);
                        inspectStatus.setText("Extracted to " + dest.getAbsolutePath());
                        if (onCompleted != null) onCompleted.run();
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> {
                        cancelExtractBtn.setDisable(true);
                        inspectStatus.setText("Extraction error: " + ex.getMessage());
                        DialogHelper.showError(stage, ctx.getAppConfig(), "Extraction Failed", ex.getMessage());
                    });
                }
            }, "archive-extract");
            t.setDaemon(true);
            t.start();
        };

        extractAllBtn.setOnAction(e -> doExtract.accept(false));
        extractSelBtn.setOnAction(e -> doExtract.accept(true));
        cancelExtractBtn.setOnAction(e -> extractCancel[0].set(true));

        verifyBtn.setOnAction(e -> {
            if (archivePathField.getText().isBlank()) return;
            Path arch = Paths.get(archivePathField.getText().trim());
            ArchiveService.IntegrityReport rep = archiveService.verifyIntegrity(arch, openPassField.getText().toCharArray());
            if (rep.valid()) {
                DialogHelper.showInfo(stage, ctx.getAppConfig(), "Integrity Check Passed", rep.message());
            } else {
                DialogHelper.showError(stage, ctx.getAppConfig(), "Integrity Check Failed", rep.message());
            }
        });

        addZipBtn.setOnAction(e -> {
            if (archivePathField.getText().isBlank()) return;
            Path arch = Paths.get(archivePathField.getText().trim());
            FileChooser fc = new FileChooser();
            List<File> files = fc.showOpenMultipleDialog(stage);
            if (files != null && !files.isEmpty()) {
                try {
                    archiveService.addFilesToZip(arch, files.stream().map(File::toPath).toList(), openPassField.getText().toCharArray());
                    loadEntries.run();
                } catch (Exception ex) {
                    DialogHelper.showError(stage, ctx.getAppConfig(), "Add to ZIP Failed", ex.getMessage());
                }
            }
        });

        removeZipBtn.setOnAction(e -> {
            if (archivePathField.getText().isBlank()) return;
            var sel = entryTable.getSelectionModel().getSelectedItems();
            if (sel.isEmpty()) return;
            if (!DialogHelper.confirm(stage, ctx.getAppConfig(), "Remove ZIP Entries",
                    "Remove " + sel.size() + " entry(ies) from ZIP archive?", "")) {
                return;
            }
            try {
                archiveService.removeEntriesFromZip(
                        Paths.get(archivePathField.getText().trim()),
                        sel.stream().map(ArchiveService.ArchiveEntryInfo::name).toList(),
                        openPassField.getText().toCharArray());
                loadEntries.run();
            } catch (Exception ex) {
                DialogHelper.showError(stage, ctx.getAppConfig(), "Remove Entry Failed", ex.getMessage());
            }
        });

        renameZipBtn.setOnAction(e -> {
            var sel = entryTable.getSelectionModel().getSelectedItem();
            if (sel == null || archivePathField.getText().isBlank()) return;
            DialogHelper.promptText(stage, ctx.getAppConfig(), "Rename ZIP Entry", "New entry path:", sel.name())
                    .ifPresent(newName -> {
                        try {
                            archiveService.renameEntryInZip(
                                    Paths.get(archivePathField.getText().trim()),
                                    sel.name(), newName,
                                    openPassField.getText().toCharArray());
                            loadEntries.run();
                        } catch (Exception ex) {
                            DialogHelper.showError(stage, ctx.getAppConfig(), "Rename Entry Failed", ex.getMessage());
                        }
                    });
        });

        VBox inspectTab = new VBox(10,
                new HBox(8, new Label("Archive:"), archivePathField, browseArchiveBtn, openPassField, loadBtn),
                new HBox(8, extractAllBtn, extractSelBtn, verifyBtn, addZipBtn, removeZipBtn, renameZipBtn),
                entryTable,
                new HBox(10, inspectProgress, cancelExtractBtn, inspectStatus));
        inspectTab.setPadding(new Insets(12));

        // --- TAB 2: Create Archive ---
        ListView<String> inputList = new ListView<>();
        inputList.setPrefHeight(170);
        if (initialSelection != null) {
            initialSelection.forEach(p -> inputList.getItems().add(p.toString()));
        }

        Button addFilesBtn = new Button("Add Files...");
        addFilesBtn.getStyleClass().add("toolbar-btn");
        addFilesBtn.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            List<File> fs = fc.showOpenMultipleDialog(stage);
            if (fs != null) fs.forEach(f -> inputList.getItems().add(f.getAbsolutePath()));
        });
        Button addFolderBtn = new Button("Add Folder...");
        addFolderBtn.getStyleClass().add("toolbar-btn");
        addFolderBtn.setOnAction(e -> {
            DirectoryChooser dc = new DirectoryChooser();
            File f = dc.showDialog(stage);
            if (f != null) inputList.getItems().add(f.getAbsolutePath());
        });
        Button removeInputBtn = new Button("Remove Selected");
        removeInputBtn.getStyleClass().add("toolbar-btn");
        removeInputBtn.setOnAction(e -> {
            String sel = inputList.getSelectionModel().getSelectedItem();
            if (sel != null) inputList.getItems().remove(sel);
        });

        ComboBox<ArchiveService.ArchiveFormat> formatCombo = new ComboBox<>(
                FXCollections.observableArrayList(ArchiveService.ArchiveFormat.values()));
        formatCombo.setValue(ArchiveService.ArchiveFormat.ZIP);

        ComboBox<ArchiveService.CompressionPreset> presetCombo = new ComboBox<>(
                FXCollections.observableArrayList(ArchiveService.CompressionPreset.values()));
        presetCombo.setValue(ArchiveService.CompressionPreset.NORMAL);

        String defaultOut = (currentFolder != null ? currentFolder : Paths.get(System.getProperty("user.home")))
                .resolve("archive" + formatCombo.getValue().getExtension()).toString();
        TextField outputArchiveField = new TextField(defaultOut);
        HBox.setHgrow(outputArchiveField, Priority.ALWAYS);

        formatCombo.valueProperty().addListener((o, oldFmt, newFmt) -> {
            if (newFmt != null && oldFmt != null) {
                String txt = outputArchiveField.getText();
                if (txt.endsWith(oldFmt.getExtension())) {
                    outputArchiveField.setText(txt.substring(0, txt.length() - oldFmt.getExtension().length()) + newFmt.getExtension());
                }
            }
        });

        PasswordField createZipPass = new PasswordField();
        createZipPass.setPromptText("Optional AES password (ZIP only)");

        ProgressBar createProgress = new ProgressBar(0);
        createProgress.setPrefWidth(180);
        Label createStatus = new Label("Ready to create archive.");
        final AtomicBoolean[] createCancel = {new AtomicBoolean(false)};

        Button createBtn = new Button("Create Archive");
        createBtn.getStyleClass().add("primary-btn");
        Button cancelCreateBtn = new Button("Cancel");
        cancelCreateBtn.getStyleClass().add("danger-btn");
        cancelCreateBtn.setDisable(true);

        createBtn.setOnAction(e -> {
            if (inputList.getItems().isEmpty() || outputArchiveField.getText().isBlank()) {
                DialogHelper.showError(stage, ctx.getAppConfig(), "Missing Inputs", "Add at least one file/folder and specify an output path.");
                return;
            }
            List<Path> inputs = inputList.getItems().stream().map(Paths::get).toList();
            Path out = Paths.get(outputArchiveField.getText().trim());
            ArchiveService.ArchiveFormat fmt = formatCombo.getValue();
            ArchiveService.CompressionPreset preset = presetCombo.getValue();
            char[] pwd = createZipPass.getText().toCharArray();

            createCancel[0] = new AtomicBoolean(false);
            createBtn.setDisable(true);
            cancelCreateBtn.setDisable(false);
            createStatus.setText("Creating " + fmt.name() + " archive...");

            Thread t = new Thread(() -> {
                try {
                    archiveService.createArchive(inputs, out, fmt, preset, pwd,
                            (done, total) -> Platform.runLater(() -> createProgress.setProgress((double) done / Math.max(1, total))),
                            createCancel[0]);
                    Platform.runLater(() -> {
                        createBtn.setDisable(false);
                        cancelCreateBtn.setDisable(true);
                        createProgress.setProgress(1.0);
                        createStatus.setText("Created: " + out.getFileName());
                        if (onCompleted != null) onCompleted.run();
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> {
                        createBtn.setDisable(false);
                        cancelCreateBtn.setDisable(true);
                        createStatus.setText("Failed: " + ex.getMessage());
                        DialogHelper.showError(stage, ctx.getAppConfig(), "Archive Creation Failed", ex.getMessage());
                    });
                }
            }, "archive-create");
            t.setDaemon(true);
            t.start();
        });
        cancelCreateBtn.setOnAction(e -> createCancel[0].set(true));

        GridPane createGrid = new GridPane();
        createGrid.setHgap(10);
        createGrid.setVgap(8);
        createGrid.add(new Label("Format / Level:"), 0, 0);
        createGrid.add(new HBox(8, formatCombo, presetCombo), 1, 0);
        createGrid.add(new Label("Output Path:"), 0, 1);
        createGrid.add(outputArchiveField, 1, 1);
        GridPane.setHgrow(outputArchiveField, Priority.ALWAYS);
        createGrid.add(new Label("ZIP Password:"), 0, 2);
        createGrid.add(createZipPass, 1, 2);

        VBox createTab = new VBox(10,
                new Label("Files & Folders to Archive:"),
                inputList,
                new HBox(8, addFilesBtn, addFolderBtn, removeInputBtn),
                createGrid,
                new HBox(10, createBtn, cancelCreateBtn, createProgress, createStatus));
        createTab.setPadding(new Insets(12));

        tabs.getTabs().addAll(
                new Tab("Inspect & Extract", inspectTab),
                new Tab("Create Archive", createTab)
        );
        if (!archivePathField.getText().isBlank()) {
            loadEntries.run();
        } else if (initialSelection != null && !initialSelection.isEmpty()) {
            tabs.getSelectionModel().select(1);
        }

        VBox root = new VBox(tabs);
        root.getStyleClass().add("app-root");
        VBox.setVgrow(tabs, Priority.ALWAYS);

        Scene scene = new Scene(root, 860, 580);
        ThemeManager.applyTheme(scene, ctx.getAppConfig());
        stage.setScene(scene);
        stage.show();
    }
}
