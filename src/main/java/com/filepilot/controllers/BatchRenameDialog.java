package com.filepilot.controllers;

import com.filepilot.config.AppContext;
import com.filepilot.config.ThemeManager;
import com.filepilot.services.rename.BatchRenameService;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Preview-first batch rename dialog with collision detection, confirmation, and undo.
 */
public class BatchRenameDialog {

    private final AppContext ctx;
    private final List<Path> files;
    private final Runnable onCompleted;
    private final BatchRenameService renameService = new BatchRenameService();
    private final Deque<List<BatchRenameService.RenameRecord>> undoStack = new ArrayDeque<>();

    public BatchRenameDialog(AppContext ctx, List<Path> files, Runnable onCompleted) {
        this.ctx = ctx;
        this.files = files;
        this.onCompleted = onCompleted;
    }

    public void show(Window owner) {
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.APPLICATION_MODAL);
        stage.setTitle("Batch File Renaming (" + files.size() + " items)");

        TextField prefixField = new TextField();
        prefixField.setPromptText("Prefix (supports {date}, {parent})");
        TextField suffixField = new TextField();
        suffixField.setPromptText("Suffix (supports {date}, {exifdate})");
        TextField findField = new TextField();
        findField.setPromptText("Find text / regex...");
        TextField replaceField = new TextField();
        replaceField.setPromptText("Replace with...");
        CheckBox regexCheck = new CheckBox("Use Regex");
        TextField removeField = new TextField();
        removeField.setPromptText("Remove text...");

        ComboBox<BatchRenameService.CaseMode> caseCombo = new ComboBox<>(
                FXCollections.observableArrayList(BatchRenameService.CaseMode.values()));
        caseCombo.setValue(BatchRenameService.CaseMode.NONE);

        CheckBox numberingCheck = new CheckBox("Add Sequential Numbering");
        Spinner<Integer> startSpin = new Spinner<>(0, 100000, 1);
        startSpin.setPrefWidth(75);
        Spinner<Integer> stepSpin = new Spinner<>(1, 1000, 1);
        stepSpin.setPrefWidth(70);
        Spinner<Integer> padSpin = new Spinner<>(1, 8, 3);
        padSpin.setPrefWidth(65);
        ComboBox<String> numPosCombo = new ComboBox<>(FXCollections.observableArrayList("SUFFIX", "PREFIX"));
        numPosCombo.setValue("SUFFIX");

        TextField patternField = new TextField();
        patternField.setPromptText("Optional full template e.g. Vacation_{num} or {camera}_{exifdate}_{num}");

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.getStyleClass().add("card-panel");

        grid.add(new Label("Prefix / Suffix:"), 0, 0);
        grid.add(new HBox(6, prefixField, suffixField), 1, 0);
        grid.add(new Label("Find / Replace:"), 0, 1);
        grid.add(new HBox(6, findField, replaceField, regexCheck), 1, 1);
        grid.add(new Label("Remove / Case:"), 0, 2);
        grid.add(new HBox(6, removeField, caseCombo), 1, 2);
        grid.add(new Label("Numbering:"), 0, 3);
        grid.add(new HBox(6, numberingCheck, new Label("Start:"), startSpin, new Label("Step:"), stepSpin,
                new Label("Digits:"), padSpin, numPosCombo), 1, 3);
        grid.add(new Label("Template Override:"), 0, 4);
        grid.add(patternField, 1, 4);
        GridPane.setHgrow(patternField, Priority.ALWAYS);

        ObservableList<BatchRenameService.RenamePreviewItem> previewItems = FXCollections.observableArrayList();
        TableView<BatchRenameService.RenamePreviewItem> previewTable = new TableView<>(previewItems);
        TableColumn<BatchRenameService.RenamePreviewItem, String> origCol = new TableColumn<>("Current Name");
        origCol.setPrefWidth(260);
        origCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().originalName()));
        TableColumn<BatchRenameService.RenamePreviewItem, String> propCol = new TableColumn<>("New Name (Preview)");
        propCol.setPrefWidth(260);
        propCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().proposedName()));
        TableColumn<BatchRenameService.RenamePreviewItem, String> statusCol = new TableColumn<>("Status");
        statusCol.setPrefWidth(160);
        statusCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status()));
        previewTable.getColumns().addAll(origCol, propCol, statusCol);
        VBox.setVgrow(previewTable, Priority.ALWAYS);

        Label summaryLbl = new Label("Preview updates live before any rename happens.");
        Button applyBtn = new Button("Confirm & Rename");
        applyBtn.getStyleClass().add("primary-btn");
        Button undoBtn = new Button("Undo Last Rename");
        undoBtn.getStyleClass().add("toolbar-btn");
        undoBtn.setDisable(true);

        Runnable refreshPreview = () -> {
            try {
                BatchRenameService.RenameOptions opts = new BatchRenameService.RenameOptions();
                opts.setPrefix(prefixField.getText());
                opts.setSuffix(suffixField.getText());
                opts.setFindText(findField.getText());
                opts.setReplaceText(replaceField.getText());
                opts.setUseRegex(regexCheck.isSelected());
                opts.setRemoveText(removeField.getText());
                opts.setCaseMode(caseCombo.getValue());
                opts.setAddNumbering(numberingCheck.isSelected());
                opts.setStartNumber(startSpin.getValue());
                opts.setStepNumber(stepSpin.getValue());
                opts.setZeroPadding(padSpin.getValue());
                opts.setNumberingPosition(numPosCombo.getValue());
                opts.setPatternOverride(patternField.getText());

                List<BatchRenameService.RenamePreviewItem> list = renameService.preview(files, opts);
                previewItems.setAll(list);

                long errors = list.stream().filter(i -> !i.valid()).count();
                long changes = list.stream().filter(i -> i.valid() && !i.originalName().equals(i.proposedName())).count();
                applyBtn.setDisable(errors > 0 || changes == 0);
                summaryLbl.setText(errors > 0
                        ? errors + " conflict(s) or invalid output name(s) detected. Resolve before renaming."
                        : changes + " file(s) ready to rename.");
            } catch (Exception ex) {
                applyBtn.setDisable(true);
                summaryLbl.setText("Pattern error: " + ex.getMessage());
            }
        };

        prefixField.textProperty().addListener((o, a, b) -> refreshPreview.run());
        suffixField.textProperty().addListener((o, a, b) -> refreshPreview.run());
        findField.textProperty().addListener((o, a, b) -> refreshPreview.run());
        replaceField.textProperty().addListener((o, a, b) -> refreshPreview.run());
        regexCheck.selectedProperty().addListener((o, a, b) -> refreshPreview.run());
        removeField.textProperty().addListener((o, a, b) -> refreshPreview.run());
        caseCombo.valueProperty().addListener((o, a, b) -> refreshPreview.run());
        numberingCheck.selectedProperty().addListener((o, a, b) -> refreshPreview.run());
        startSpin.valueProperty().addListener((o, a, b) -> refreshPreview.run());
        stepSpin.valueProperty().addListener((o, a, b) -> refreshPreview.run());
        padSpin.valueProperty().addListener((o, a, b) -> refreshPreview.run());
        numPosCombo.valueProperty().addListener((o, a, b) -> refreshPreview.run());
        patternField.textProperty().addListener((o, a, b) -> refreshPreview.run());

        refreshPreview.run();

        applyBtn.setOnAction(e -> {
            long changes = previewItems.stream().filter(i -> !i.originalName().equals(i.proposedName())).count();
            if (!DialogHelper.confirm(stage, ctx.getAppConfig(), "Confirm Batch Rename",
                    "Rename " + changes + " item(s) according to preview?",
                    "You can undo this batch rename immediately afterwards.")) {
                return;
            }
            try {
                List<BatchRenameService.RenameRecord> recs = renameService.execute(previewItems);
                undoStack.push(recs);
                undoBtn.setDisable(false);
                applyBtn.setDisable(true);
                summaryLbl.setText("Renamed " + recs.size() + " item(s).");
                if (onCompleted != null) onCompleted.run();
            } catch (Exception ex) {
                DialogHelper.showError(stage, ctx.getAppConfig(), "Batch Rename Failed", ex.getMessage());
            }
        });

        undoBtn.setOnAction(e -> {
            if (undoStack.isEmpty()) return;
            try {
                List<BatchRenameService.RenameRecord> recs = undoStack.pop();
                renameService.undo(recs);
                undoBtn.setDisable(undoStack.isEmpty());
                summaryLbl.setText("Undid rename of " + recs.size() + " item(s).");
                if (onCompleted != null) onCompleted.run();
            } catch (Exception ex) {
                DialogHelper.showError(stage, ctx.getAppConfig(), "Undo Failed", ex.getMessage());
            }
        });

        HBox footer = new HBox(10, summaryLbl, undoBtn, applyBtn);
        footer.setStyle("-fx-alignment: CENTER_RIGHT;");

        VBox root = new VBox(10, grid, previewTable, footer);
        root.setPadding(new Insets(14));
        root.getStyleClass().add("app-root");

        Scene scene = new Scene(root, 860, 600);
        ThemeManager.applyTheme(scene, ctx.getAppConfig());
        stage.setScene(scene);
        stage.show();
    }
}
