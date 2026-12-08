package com.filepilot.controllers;

import com.filepilot.config.AppContext;
import com.filepilot.config.ThemeManager;
import com.filepilot.models.DriveInfo;
import com.filepilot.models.FileItem;
import com.filepilot.services.duplicate.DuplicateFinderService;
import com.filepilot.utilities.FormatUtils;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.cell.CheckBoxTableCell;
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
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Duplicate file finder dialog with multi-method detection, smart selection helpers,
 * recoverable space summary, explicit confirmation before deletion, and CSV export.
 */
public class DuplicateFinderDialog {

    public static class DuplicateRow {
        private final DuplicateFinderService.DuplicateGroup group;
        private final FileItem item;
        private final BooleanProperty selected = new SimpleBooleanProperty(false);

        public DuplicateRow(DuplicateFinderService.DuplicateGroup group, FileItem item) {
            this.group = group;
            this.item = item;
        }

        public DuplicateFinderService.DuplicateGroup getGroup() { return group; }
        public FileItem getItem() { return item; }
        public BooleanProperty selectedProperty() { return selected; }
        public boolean isSelected() { return selected.get(); }
        public void setSelected(boolean s) { selected.set(s); }
    }

    private final AppContext ctx;
    private final Path initialFolder;
    private final Consumer<Path> onNavigate;
    private final DuplicateFinderService service = new DuplicateFinderService();

    public DuplicateFinderDialog(AppContext ctx, Path initialFolder, Consumer<Path> onNavigate) {
        this.ctx = ctx;
        this.initialFolder = initialFolder;
        this.onNavigate = onNavigate;
    }

    public void show(Window owner) {
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.NONE);
        stage.setTitle("FilePilot Pro — Duplicate File Finder");

        ListView<String> scopeList = new ListView<>();
        scopeList.setPrefHeight(70);
        if (initialFolder != null) {
            scopeList.getItems().add(initialFolder.toString());
        }

        Button addFolderBtn = new Button("Add Folder...");
        addFolderBtn.getStyleClass().add("toolbar-btn");
        addFolderBtn.setOnAction(e -> {
            DirectoryChooser dc = new DirectoryChooser();
            File f = dc.showDialog(stage);
            if (f != null && !scopeList.getItems().contains(f.getAbsolutePath())) {
                scopeList.getItems().add(f.getAbsolutePath());
            }
        });

        ComboBox<DriveInfo> driveCombo = new ComboBox<>(FXCollections.observableArrayList(ctx.getLocalLocationProvider().listRoots()));
        driveCombo.setPromptText("Select Drive...");
        Button addDriveBtn = new Button("Add Drive");
        addDriveBtn.getStyleClass().add("toolbar-btn");
        addDriveBtn.setOnAction(e -> {
            DriveInfo sel = driveCombo.getValue();
            if (sel != null && !scopeList.getItems().contains(sel.rootPath().toString())) {
                scopeList.getItems().add(sel.rootPath().toString());
            }
        });

        Button removeScopeBtn = new Button("Remove");
        removeScopeBtn.getStyleClass().add("toolbar-btn");
        removeScopeBtn.setOnAction(e -> {
            String sel = scopeList.getSelectionModel().getSelectedItem();
            if (sel != null) scopeList.getItems().remove(sel);
        });

        ComboBox<DuplicateFinderService.DetectionMethod> methodCombo = new ComboBox<>(
                FXCollections.observableArrayList(DuplicateFinderService.DetectionMethod.values()));
        methodCombo.setValue(DuplicateFinderService.DetectionMethod.SHA256_HASH);

        CheckBox ignoreEmptyCheck = new CheckBox("Ignore empty (0 B) files");
        ignoreEmptyCheck.setSelected(true);

        ObservableList<DuplicateRow> rows = FXCollections.observableArrayList();
        TableView<DuplicateRow> table = new TableView<>(rows);
        table.setEditable(true);

        TableColumn<DuplicateRow, Boolean> selCol = new TableColumn<>("Delete?");
        selCol.setPrefWidth(65);
        selCol.setEditable(true);
        selCol.setCellValueFactory(c -> c.getValue().selectedProperty());
        selCol.setCellFactory(CheckBoxTableCell.forTableColumn(selCol));

        TableColumn<DuplicateRow, String> groupCol = new TableColumn<>("Group Key");
        groupCol.setPrefWidth(145);
        groupCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getGroup().key().length() > 18
                        ? c.getValue().getGroup().key().substring(0, 18) + "..."
                        : c.getValue().getGroup().key()));

        TableColumn<DuplicateRow, String> countCol = new TableColumn<>("Copies");
        countCol.setPrefWidth(60);
        countCol.setCellValueFactory(c -> new SimpleStringProperty(Integer.toString(c.getValue().getGroup().count())));

        TableColumn<DuplicateRow, String> nameCol = new TableColumn<>("File Name");
        nameCol.setPrefWidth(180);
        nameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getItem().getName()));

        TableColumn<DuplicateRow, String> pathCol = new TableColumn<>("Full Path");
        pathCol.setPrefWidth(320);
        pathCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getItem().getPath().toString()));

        TableColumn<DuplicateRow, String> sizeCol = new TableColumn<>("Size");
        sizeCol.setPrefWidth(85);
        sizeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getItem().getFormattedSize()));

        TableColumn<DuplicateRow, String> modCol = new TableColumn<>("Modified");
        modCol.setPrefWidth(130);
        modCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getItem().getFormattedModifiedTime()));

        table.getColumns().addAll(selCol, groupCol, countCol, nameCol, pathCol, sizeCol, modCol);
        VBox.setVgrow(table, Priority.ALWAYS);

        Label summaryLbl = new Label("Select locations and scan for duplicates. Files are never deleted automatically.");
        final List<DuplicateFinderService.DuplicateGroup> currentGroups = new ArrayList<>();
        final AtomicBoolean[] cancelFlag = {new AtomicBoolean(false)};

        Button scanBtn = new Button("Scan for Duplicates");
        scanBtn.getStyleClass().add("primary-btn");
        Button cancelBtn = new Button("Cancel");
        cancelBtn.getStyleClass().add("danger-btn");
        cancelBtn.setDisable(true);

        scanBtn.setOnAction(e -> {
            if (scopeList.getItems().isEmpty()) {
                DialogHelper.showError(stage, ctx.getAppConfig(), "No Scope", "Add at least one folder or drive to scan.");
                return;
            }
            cancelFlag[0] = new AtomicBoolean(false);
            scanBtn.setDisable(true);
            cancelBtn.setDisable(false);
            rows.clear();
            currentGroups.clear();

            List<Path> roots = scopeList.getItems().stream().map(Paths::get).toList();
            DuplicateFinderService.DetectionMethod method = methodCombo.getValue();
            boolean ignoreEmpty = ignoreEmptyCheck.isSelected();

            Thread t = new Thread(() -> {
                try {
                    List<DuplicateFinderService.DuplicateGroup> found = service.findDuplicates(
                            roots, method, ignoreEmpty, cancelFlag[0],
                            msg -> Platform.runLater(() -> summaryLbl.setText(msg)));
                    long recoverable = found.stream().mapToLong(DuplicateFinderService.DuplicateGroup::recoverableBytes).sum();
                    Platform.runLater(() -> {
                        currentGroups.addAll(found);
                        for (DuplicateFinderService.DuplicateGroup g : found) {
                            for (FileItem fi : g.files()) {
                                rows.add(new DuplicateRow(g, fi));
                            }
                        }
                        scanBtn.setDisable(false);
                        cancelBtn.setDisable(true);
                        summaryLbl.setText(found.size() + " duplicate group(s), " + rows.size() + " files | Recoverable: "
                                + FormatUtils.formatSize(recoverable));
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> {
                        scanBtn.setDisable(false);
                        cancelBtn.setDisable(true);
                        summaryLbl.setText("Scan stopped: " + ex.getMessage());
                    });
                }
            }, "dup-finder");
            t.setDaemon(true);
            t.start();
        });

        cancelBtn.setOnAction(e -> cancelFlag[0].set(true));

        Button selectOlderBtn = new Button("Select Older Copies");
        selectOlderBtn.getStyleClass().add("toolbar-btn");
        selectOlderBtn.setOnAction(e -> {
            rows.forEach(r -> r.setSelected(false));
            for (DuplicateFinderService.DuplicateGroup g : currentGroups) {
                List<DuplicateRow> groupRows = rows.stream().filter(r -> r.getGroup() == g).toList();
                DuplicateRow newest = groupRows.stream()
                        .max(Comparator.comparing(r -> r.getItem().getModifiedTime() != null ? r.getItem().getModifiedTime() : Instant.EPOCH))
                        .orElse(null);
                for (DuplicateRow r : groupRows) {
                    if (r != newest) r.setSelected(true);
                }
            }
        });

        Button selectFolderBtn = new Button("Select in Folder...");
        selectFolderBtn.getStyleClass().add("toolbar-btn");
        selectFolderBtn.setOnAction(e -> {
            DirectoryChooser dc = new DirectoryChooser();
            File f = dc.showDialog(stage);
            if (f != null) {
                Path prefix = f.toPath().toAbsolutePath().normalize();
                for (DuplicateFinderService.DuplicateGroup g : currentGroups) {
                    List<DuplicateRow> groupRows = rows.stream().filter(r -> r.getGroup() == g).toList();
                    long outsideCount = groupRows.stream().filter(r -> !r.getItem().getPath().startsWith(prefix)).count();
                    // Never select all copies inside a group automatically if all copies reside in that folder
                    boolean skipFirstInside = outsideCount == 0;
                    boolean skipped = false;
                    for (DuplicateRow r : groupRows) {
                        if (r.getItem().getPath().startsWith(prefix)) {
                            if (skipFirstInside && !skipped) {
                                skipped = true;
                                continue;
                            }
                            r.setSelected(true);
                        }
                    }
                }
            }
        });

        Button clearSelBtn = new Button("Clear Checks");
        clearSelBtn.getStyleClass().add("toolbar-btn");
        clearSelBtn.setOnAction(e -> rows.forEach(r -> r.setSelected(false)));

        Button openLocBtn = new Button("Open Location");
        openLocBtn.getStyleClass().add("toolbar-btn");
        openLocBtn.setOnAction(e -> {
            DuplicateRow sel = table.getSelectionModel().getSelectedItem();
            if (sel != null && onNavigate != null) {
                onNavigate.accept(sel.getItem().getPath().getParent());
            }
        });

        Button recycleCheckedBtn = new Button("Move Checked to Recycle Bin");
        recycleCheckedBtn.getStyleClass().add("danger-btn");
        recycleCheckedBtn.setOnAction(e -> {
            List<Path> toDelete = rows.stream().filter(DuplicateRow::isSelected).map(r -> r.getItem().getPath()).toList();
            if (toDelete.isEmpty()) return;
            long bytes = rows.stream().filter(DuplicateRow::isSelected).mapToLong(r -> r.getItem().getSizeBytes()).sum();
            if (!DialogHelper.confirm(stage, ctx.getAppConfig(), "Confirm Duplicate Removal",
                    "Move " + toDelete.size() + " selected duplicate(s) (" + FormatUtils.formatSize(bytes) + ") to the Recycle Bin?",
                    "Original non-selected copies will be preserved.")) {
                return;
            }
            try {
                ctx.getFileOperationsService().moveToRecycleBin(toDelete);
                rows.removeIf(DuplicateRow::isSelected);
            } catch (Exception ex) {
                DialogHelper.showError(stage, ctx.getAppConfig(), "Delete Failed", ex.getMessage());
            }
        });

        Button exportBtn = new Button("Export CSV...");
        exportBtn.getStyleClass().add("toolbar-btn");
        exportBtn.setOnAction(e -> {
            if (currentGroups.isEmpty()) return;
            FileChooser fc = new FileChooser();
            fc.setInitialFileName("duplicate-report.csv");
            File out = fc.showSaveDialog(stage);
            if (out != null) {
                service.exportCsvReport(currentGroups, out.toPath());
                DialogHelper.showInfo(stage, ctx.getAppConfig(), "Report Exported", "Saved CSV report to:\n" + out.getAbsolutePath());
            }
        });

        stage.setOnCloseRequest(e -> cancelFlag[0].set(true));

        VBox root = new VBox(10,
                new HBox(8, addFolderBtn, driveCombo, addDriveBtn, removeScopeBtn, methodCombo, ignoreEmptyCheck),
                scopeList,
                new HBox(8, scanBtn, cancelBtn, selectOlderBtn, selectFolderBtn, clearSelBtn, openLocBtn, exportBtn, recycleCheckedBtn),
                summaryLbl,
                table);
        root.setPadding(new Insets(14));
        root.getStyleClass().add("app-root");

        Scene scene = new Scene(root, 1060, 660);
        ThemeManager.applyTheme(scene, ctx.getAppConfig());
        stage.setScene(scene);
        stage.show();
    }
}
