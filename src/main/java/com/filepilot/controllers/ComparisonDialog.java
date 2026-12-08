package com.filepilot.controllers;

import com.filepilot.config.AppContext;
import com.filepilot.config.ThemeManager;
import com.filepilot.services.comparison.FileComparisonService;
import com.filepilot.utilities.FormatUtils;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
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

/**
 * Side-by-side text diff and folder comparison dialog with SHA-256 verification and CSV export.
 */
public class ComparisonDialog {

    private final AppContext ctx;
    private final Path initialLeft;
    private final Path initialRight;
    private final FileComparisonService compService = new FileComparisonService();

    public ComparisonDialog(AppContext ctx, Path initialLeft, Path initialRight) {
        this.ctx = ctx;
        this.initialLeft = initialLeft;
        this.initialRight = initialRight;
    }

    public void show(Window owner) {
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.NONE);
        stage.setTitle("FilePilot Pro — File & Folder Comparison");

        TabPane tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        // --- TAB 1: Side-by-Side Text File Diff ---
        TextField leftFileField = new TextField(initialLeft != null && Files.isRegularFile(initialLeft) ? initialLeft.toString() : "");
        TextField rightFileField = new TextField(initialRight != null && Files.isRegularFile(initialRight) ? initialRight.toString() : "");
        HBox.setHgrow(leftFileField, Priority.ALWAYS);
        HBox.setHgrow(rightFileField, Priority.ALWAYS);

        Button browseLeftFile = new Button("Left File...");
        browseLeftFile.getStyleClass().add("toolbar-btn");
        browseLeftFile.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            File f = fc.showOpenDialog(stage);
            if (f != null) leftFileField.setText(f.getAbsolutePath());
        });
        Button browseRightFile = new Button("Right File...");
        browseRightFile.getStyleClass().add("toolbar-btn");
        browseRightFile.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            File f = fc.showOpenDialog(stage);
            if (f != null) rightFileField.setText(f.getAbsolutePath());
        });

        TableView<FileComparisonService.TextDiffLine> textDiffTable = new TableView<>();
        TableColumn<FileComparisonService.TextDiffLine, String> lNumCol = new TableColumn<>("#");
        lNumCol.setPrefWidth(48);
        lNumCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().leftLineNum() > 0 ? Integer.toString(c.getValue().leftLineNum()) : ""));

        TableColumn<FileComparisonService.TextDiffLine, String> lTextCol = new TableColumn<>("Left Content");
        lTextCol.setPrefWidth(380);
        lTextCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().leftText()));

        TableColumn<FileComparisonService.TextDiffLine, String> rNumCol = new TableColumn<>("#");
        rNumCol.setPrefWidth(48);
        rNumCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().rightLineNum() > 0 ? Integer.toString(c.getValue().rightLineNum()) : ""));

        TableColumn<FileComparisonService.TextDiffLine, String> rTextCol = new TableColumn<>("Right Content");
        rTextCol.setPrefWidth(380);
        rTextCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().rightText()));

        TableColumn<FileComparisonService.TextDiffLine, String> typeCol = new TableColumn<>("Diff");
        typeCol.setPrefWidth(80);
        typeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().type().name()));

        textDiffTable.getColumns().addAll(lNumCol, lTextCol, rNumCol, rTextCol, typeCol);
        textDiffTable.setRowFactory(tv -> new TableRow<>() {
            @Override
            protected void updateItem(FileComparisonService.TextDiffLine item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setStyle("");
                } else {
                    switch (item.type()) {
                        case ADDED -> setStyle("-fx-background-color: rgba(16, 185, 129, 0.22);");
                        case REMOVED -> setStyle("-fx-background-color: rgba(239, 68, 68, 0.22);");
                        case EQUAL -> setStyle("");
                    }
                }
            }
        });
        VBox.setVgrow(textDiffTable, Priority.ALWAYS);

        Label textSummary = new Label("Select two text files to compare side by side.");
        Button runTextDiff = new Button("Compare Files");
        runTextDiff.getStyleClass().add("primary-btn");
        runTextDiff.setOnAction(e -> {
            if (leftFileField.getText().isBlank() || rightFileField.getText().isBlank()) return;
            try {
                List<FileComparisonService.TextDiffLine> lines = compService.compareTextFiles(
                        Paths.get(leftFileField.getText().trim()),
                        Paths.get(rightFileField.getText().trim()));
                textDiffTable.setItems(FXCollections.observableArrayList(lines));
                long diffs = lines.stream().filter(l -> l.type() != FileComparisonService.DiffType.EQUAL).count();
                textSummary.setText(lines.size() + " lines compared, " + diffs + " differing line(s).");
            } catch (Exception ex) {
                DialogHelper.showError(stage, ctx.getAppConfig(), "Comparison Failed", ex.getMessage());
            }
        });

        VBox textTab = new VBox(10,
                new HBox(8, leftFileField, browseLeftFile, rightFileField, browseRightFile, runTextDiff),
                textSummary,
                textDiffTable);
        textTab.setPadding(new Insets(12));

        // --- TAB 2: Folder Comparison ---
        TextField leftDirField = new TextField(initialLeft != null && Files.isDirectory(initialLeft) ? initialLeft.toString() : "");
        TextField rightDirField = new TextField(initialRight != null && Files.isDirectory(initialRight) ? initialRight.toString() : "");
        HBox.setHgrow(leftDirField, Priority.ALWAYS);
        HBox.setHgrow(rightDirField, Priority.ALWAYS);

        Button browseLeftDir = new Button("Left Folder...");
        browseLeftDir.getStyleClass().add("toolbar-btn");
        browseLeftDir.setOnAction(e -> {
            DirectoryChooser dc = new DirectoryChooser();
            File f = dc.showDialog(stage);
            if (f != null) leftDirField.setText(f.getAbsolutePath());
        });
        Button browseRightDir = new Button("Right Folder...");
        browseRightDir.getStyleClass().add("toolbar-btn");
        browseRightDir.setOnAction(e -> {
            DirectoryChooser dc = new DirectoryChooser();
            File f = dc.showDialog(stage);
            if (f != null) rightDirField.setText(f.getAbsolutePath());
        });

        CheckBox hashCheck = new CheckBox("Verify SHA-256 hashes");
        hashCheck.setSelected(true);

        TableView<FileComparisonService.FolderDiffItem> folderTable = new TableView<>();
        TableColumn<FileComparisonService.FolderDiffItem, String> relCol = new TableColumn<>("Relative Path");
        relCol.setPrefWidth(320);
        relCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().relativePath()));

        TableColumn<FileComparisonService.FolderDiffItem, String> stCol = new TableColumn<>("Status");
        stCol.setPrefWidth(120);
        stCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status().getLabel()));

        TableColumn<FileComparisonService.FolderDiffItem, String> lSzCol = new TableColumn<>("Left Size");
        lSzCol.setPrefWidth(95);
        lSzCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().leftSize() >= 0 ? FormatUtils.formatSize(c.getValue().leftSize()) : "-"));

        TableColumn<FileComparisonService.FolderDiffItem, String> rSzCol = new TableColumn<>("Right Size");
        rSzCol.setPrefWidth(95);
        rSzCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().rightSize() >= 0 ? FormatUtils.formatSize(c.getValue().rightSize()) : "-"));

        TableColumn<FileComparisonService.FolderDiffItem, String> hashCol = new TableColumn<>("Left / Right SHA-256");
        hashCol.setPrefWidth(260);
        hashCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().leftHash().isEmpty() && c.getValue().rightHash().isEmpty()
                        ? ""
                        : shorten(c.getValue().leftHash()) + " | " + shorten(c.getValue().rightHash())));

        folderTable.getColumns().addAll(relCol, stCol, lSzCol, rSzCol, hashCol);
        VBox.setVgrow(folderTable, Priority.ALWAYS);

        Label folderSummary = new Label("Select two folders to compare contents.");
        Button runFolderDiff = new Button("Compare Folders");
        runFolderDiff.getStyleClass().add("primary-btn");
        Button exportCsvBtn = new Button("Export CSV Report...");
        exportCsvBtn.getStyleClass().add("toolbar-btn");
        exportCsvBtn.setDisable(true);

        runFolderDiff.setOnAction(e -> {
            if (leftDirField.getText().isBlank() || rightDirField.getText().isBlank()) return;
            Path lDir = Paths.get(leftDirField.getText().trim());
            Path rDir = Paths.get(rightDirField.getText().trim());
            List<FileComparisonService.FolderDiffItem> diff = compService.compareFolders(lDir, rDir, hashCheck.isSelected());
            folderTable.setItems(FXCollections.observableArrayList(diff));
            exportCsvBtn.setDisable(diff.isEmpty());

            long identical = diff.stream().filter(i -> i.status() == FileComparisonService.FolderDiffStatus.IDENTICAL).count();
            long changed = diff.stream().filter(i -> i.status() == FileComparisonService.FolderDiffStatus.CHANGED).count();
            long leftOnly = diff.stream().filter(i -> i.status() == FileComparisonService.FolderDiffStatus.MISSING_IN_RIGHT).count();
            long rightOnly = diff.stream().filter(i -> i.status() == FileComparisonService.FolderDiffStatus.MISSING_IN_LEFT).count();

            String summary = String.format("Identical: %d | Changed: %d | Only in Left: %d | Only in Right: %d",
                    identical, changed, leftOnly, rightOnly);
            folderSummary.setText(summary);
            ctx.getSavedComparisonRepository().save(
                    lDir.getFileName() + " vs " + rDir.getFileName(),
                    lDir.toString(), rDir.toString(), "FOLDER", "{\"summary\":\"" + summary + "\"}");
        });

        exportCsvBtn.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setInitialFileName("folder-comparison.csv");
            File out = fc.showSaveDialog(stage);
            if (out != null) {
                compService.exportFolderDiffCsv(folderTable.getItems(), out.toPath());
                DialogHelper.showInfo(stage, ctx.getAppConfig(), "Exported", "Saved CSV report to:\n" + out.getAbsolutePath());
            }
        });

        VBox folderTab = new VBox(10,
                new HBox(8, leftDirField, browseLeftDir, rightDirField, browseRightDir),
                new HBox(10, hashCheck, runFolderDiff, exportCsvBtn, folderSummary),
                folderTable);
        folderTab.setPadding(new Insets(12));

        tabs.getTabs().addAll(
                new Tab("Text File Diff", textTab),
                new Tab("Folder Comparison", folderTab)
        );
        if (initialLeft != null && Files.isDirectory(initialLeft)) {
            tabs.getSelectionModel().select(1);
        }

        VBox root = new VBox(tabs);
        root.getStyleClass().add("app-root");
        VBox.setVgrow(tabs, Priority.ALWAYS);

        Scene scene = new Scene(root, 980, 620);
        ThemeManager.applyTheme(scene, ctx.getAppConfig());
        stage.setScene(scene);
        stage.show();
    }

    private String shorten(String hash) {
        return hash != null && hash.length() > 12 ? hash.substring(0, 12) + "..." : (hash == null ? "" : hash);
    }
}
