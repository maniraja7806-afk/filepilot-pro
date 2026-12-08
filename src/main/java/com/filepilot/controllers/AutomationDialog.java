package com.filepilot.controllers;

import com.filepilot.config.AppContext;
import com.filepilot.config.ThemeManager;
import com.filepilot.models.AutomationHistoryEntry;
import com.filepilot.models.AutomationRule;
import com.filepilot.services.automation.AutomationEngineService;
import com.filepilot.utilities.FormatUtils;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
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
import java.nio.file.Paths;
import java.util.List;

/**
 * Rule-based file automation manager with explicit folder permission, dry-run preview,
 * manual/scheduled execution, execution logs, and undo support.
 */
public class AutomationDialog {

    private final AppContext ctx;
    private final AutomationEngineService engine;
    private final Runnable onFilesChanged;

    public AutomationDialog(AppContext ctx, AutomationEngineService engine, Runnable onFilesChanged) {
        this.ctx = ctx;
        this.engine = engine;
        this.onFilesChanged = onFilesChanged;
    }

    public void show(Window owner) {
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.NONE);
        stage.setTitle("FilePilot Pro — File Automation Engine");

        TabPane tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        // --- TAB 1: Rules ---
        TableView<AutomationRule> rulesTable = new TableView<>();
        TableColumn<AutomationRule, String> rName = new TableColumn<>("Rule Name");
        rName.setPrefWidth(180);
        rName.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().name()));
        TableColumn<AutomationRule, String> rEnabled = new TableColumn<>("Enabled");
        rEnabled.setPrefWidth(70);
        rEnabled.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().enabled() ? "Yes" : "No"));
        TableColumn<AutomationRule, String> rWatch = new TableColumn<>("Watch Folder");
        rWatch.setPrefWidth(230);
        rWatch.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().watchPath()));
        TableColumn<AutomationRule, String> rSched = new TableColumn<>("Schedule");
        rSched.setPrefWidth(90);
        rSched.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().scheduleMinutes() > 0 ? c.getValue().scheduleMinutes() + " min" : "Manual"));
        TableColumn<AutomationRule, String> rLast = new TableColumn<>("Last Run");
        rLast.setPrefWidth(130);
        rLast.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().lastRun() != null ? FormatUtils.formatTimestamp(c.getValue().lastRun()) : "Never"));
        rulesTable.getColumns().addAll(rName, rEnabled, rWatch, rSched, rLast);
        rulesTable.setPrefHeight(200);

        // Rule editor form
        TextField nameField = new TextField();
        nameField.setPromptText("e.g. Move PNGs from Downloads to Pictures");
        CheckBox enabledCheck = new CheckBox("Enabled");
        enabledCheck.setSelected(true);
        TextField watchField = new TextField(ctx.getAppConfig().getDefaultDownloadLocation());
        HBox.setHgrow(watchField, Priority.ALWAYS);
        Button browseWatchBtn = new Button("Watch Folder...");
        browseWatchBtn.getStyleClass().add("toolbar-btn");
        browseWatchBtn.setOnAction(e -> {
            DirectoryChooser dc = new DirectoryChooser();
            File f = dc.showDialog(stage);
            if (f != null) watchField.setText(f.getAbsolutePath());
        });
        Button authWatchBtn = new Button("Authorize Folder");
        authWatchBtn.getStyleClass().add("toolbar-btn");
        authWatchBtn.setOnAction(e -> {
            if (!watchField.getText().isBlank()) {
                Path p = Paths.get(watchField.getText().trim());
                ctx.getAppConfig().addAuthorizedAutomationFolder(p);
                DialogHelper.showInfo(stage, ctx.getAppConfig(), "Folder Authorized",
                        "Authorized folder for automation:\n" + p.toAbsolutePath());
            }
        });

        ComboBox<AutomationEngineService.RuleType> typeCombo = new ComboBox<>(
                FXCollections.observableArrayList(AutomationEngineService.RuleType.values()));
        typeCombo.setValue(AutomationEngineService.RuleType.MOVE_BY_EXTENSION);

        TextField extField = new TextField("png, jpg");
        Spinner<Integer> daysSpin = new Spinner<>(1, 3650, 30);
        daysSpin.setPrefWidth(80);
        TextField destField = new TextField(Paths.get(System.getProperty("user.home"), "Pictures").toString());
        HBox.setHgrow(destField, Priority.ALWAYS);
        Button browseDestBtn = new Button("Destination...");
        browseDestBtn.getStyleClass().add("toolbar-btn");
        browseDestBtn.setOnAction(e -> {
            DirectoryChooser dc = new DirectoryChooser();
            File f = dc.showDialog(stage);
            if (f != null) destField.setText(f.getAbsolutePath());
        });

        TextField prefixField = new TextField();
        prefixField.setPromptText("Rename prefix");
        TextField suffixField = new TextField();
        suffixField.setPromptText("Rename suffix");
        Spinner<Integer> schedSpin = new Spinner<>(0, 1440, 0);
        schedSpin.setPrefWidth(80);

        GridPane form = new GridPane();
        form.setHgap(10);
        form.setVgap(8);
        form.getStyleClass().add("card-panel");
        form.add(new Label("Rule Name:"), 0, 0);
        form.add(new HBox(8, nameField, enabledCheck), 1, 0);
        form.add(new Label("Watch Folder:"), 0, 1);
        form.add(new HBox(6, watchField, browseWatchBtn, authWatchBtn), 1, 1);
        form.add(new Label("Rule Action:"), 0, 2);
        form.add(typeCombo, 1, 2);
        form.add(new Label("Extensions / Days:"), 0, 3);
        form.add(new HBox(8, extField, new Label("Older than (days):"), daysSpin, new Label("Schedule (min, 0=manual):"), schedSpin), 1, 3);
        form.add(new Label("Target Folder:"), 0, 4);
        form.add(new HBox(6, destField, browseDestBtn), 1, 4);
        form.add(new Label("Rename Prefix/Suffix:"), 0, 5);
        form.add(new HBox(6, prefixField, suffixField), 1, 5);

        // --- TAB 2: History ---
        TableView<AutomationHistoryEntry> historyTable = new TableView<>();
        TableColumn<AutomationHistoryEntry, String> hTime = new TableColumn<>("Executed At");
        hTime.setPrefWidth(145);
        hTime.setCellValueFactory(c -> new SimpleStringProperty(FormatUtils.formatTimestampWithSeconds(c.getValue().executedAt())));
        TableColumn<AutomationHistoryEntry, String> hRule = new TableColumn<>("Rule");
        hRule.setPrefWidth(170);
        hRule.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().ruleName()));
        TableColumn<AutomationHistoryEntry, String> hAct = new TableColumn<>("Action Summary");
        hAct.setPrefWidth(240);
        hAct.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().actionSummary()));
        TableColumn<AutomationHistoryEntry, String> hStatus = new TableColumn<>("Status");
        hStatus.setPrefWidth(90);
        hStatus.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status()));
        TableColumn<AutomationHistoryEntry, String> hErr = new TableColumn<>("Error");
        hErr.setPrefWidth(200);
        hErr.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().errorMessage() != null ? c.getValue().errorMessage() : ""));
        historyTable.getColumns().addAll(hTime, hRule, hAct, hStatus, hErr);
        VBox.setVgrow(historyTable, Priority.ALWAYS);

        Runnable reloadAll = () -> {
            rulesTable.setItems(FXCollections.observableArrayList(ctx.getAutomationRepository().findAllRules()));
            historyTable.setItems(FXCollections.observableArrayList(ctx.getAutomationRepository().findHistory(200)));
        };
        reloadAll.run();

        rulesTable.getSelectionModel().selectedItemProperty().addListener((o, oldR, r) -> {
            if (r != null) {
                nameField.setText(r.name());
                enabledCheck.setSelected(r.enabled());
                watchField.setText(r.watchPath());
                schedSpin.getValueFactory().setValue(r.scheduleMinutes());
                try {
                    AutomationEngineService.RuleDefinition def = AutomationEngineService.parseDefinition(r.ruleJson());
                    typeCombo.setValue(def.getType());
                    extField.setText(def.getExtensionsCsv());
                    daysSpin.getValueFactory().setValue(def.getOlderThanDays());
                    destField.setText(def.getDestinationFolder());
                    prefixField.setText(def.getRenamePrefix());
                    suffixField.setText(def.getRenameSuffix());
                } catch (Exception ignored) {
                }
            }
        });

        Button addBtn = new Button("Create Rule");
        addBtn.getStyleClass().add("primary-btn");
        addBtn.setOnAction(e -> {
            if (nameField.getText().isBlank() || watchField.getText().isBlank()) return;
            AutomationEngineService.RuleDefinition def = buildDef(typeCombo, extField, daysSpin, destField, prefixField, suffixField);
            ctx.getAutomationRepository().insertRule(
                    nameField.getText().trim(), enabledCheck.isSelected(), watchField.getText().trim(),
                    AutomationEngineService.serializeDefinition(def), schedSpin.getValue());
            reloadAll.run();
        });

        Button updateBtn = new Button("Update Selected");
        updateBtn.getStyleClass().add("toolbar-btn");
        updateBtn.setOnAction(e -> {
            AutomationRule sel = rulesTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            AutomationEngineService.RuleDefinition def = buildDef(typeCombo, extField, daysSpin, destField, prefixField, suffixField);
            ctx.getAutomationRepository().updateRule(
                    sel.id(), nameField.getText().trim(), enabledCheck.isSelected(), watchField.getText().trim(),
                    AutomationEngineService.serializeDefinition(def), schedSpin.getValue());
            reloadAll.run();
        });

        Button deleteBtn = new Button("Delete Rule");
        deleteBtn.getStyleClass().add("danger-btn");
        deleteBtn.setOnAction(e -> {
            AutomationRule sel = rulesTable.getSelectionModel().getSelectedItem();
            if (sel != null) {
                ctx.getAutomationRepository().deleteRule(sel.id());
                reloadAll.run();
            }
        });

        Button previewBtn = new Button("Preview Actions");
        previewBtn.getStyleClass().add("toolbar-btn");
        previewBtn.setOnAction(e -> {
            AutomationRule sel = rulesTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            try {
                List<AutomationEngineService.PlannedAction> planned = engine.previewRule(sel);
                String msg = planned.isEmpty()
                        ? "No matching files found in " + sel.watchPath()
                        : planned.stream().limit(25)
                        .map(a -> a.source().getFileName() + " -> " + a.target())
                        .collect(java.util.stream.Collectors.joining("\n"));
                DialogHelper.showInfo(stage, ctx.getAppConfig(), "Dry-Run Preview (" + planned.size() + " actions)", msg);
            } catch (Exception ex) {
                DialogHelper.showError(stage, ctx.getAppConfig(), "Preview Blocked", ex.getMessage());
            }
        });

        Button runBtn = new Button("Run Selected Rule");
        runBtn.getStyleClass().add("primary-btn");
        runBtn.setOnAction(e -> {
            AutomationRule sel = rulesTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            try {
                int count = engine.executeRule(sel);
                reloadAll.run();
                if (onFilesChanged != null) onFilesChanged.run();
                DialogHelper.showInfo(stage, ctx.getAppConfig(), "Automation Executed",
                        "Rule '" + sel.name() + "' processed " + count + " file(s).");
            } catch (Exception ex) {
                reloadAll.run();
                DialogHelper.showError(stage, ctx.getAppConfig(), "Automation Error", ex.getMessage());
            }
        });

        Button undoHistBtn = new Button("Undo Selected Execution");
        undoHistBtn.getStyleClass().add("toolbar-btn");
        undoHistBtn.setOnAction(e -> {
            AutomationHistoryEntry sel = historyTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            try {
                int restored = engine.undoHistoryEntry(sel);
                reloadAll.run();
                if (onFilesChanged != null) onFilesChanged.run();
                DialogHelper.showInfo(stage, ctx.getAppConfig(), "Undo Complete", "Restored " + restored + " file(s).");
            } catch (Exception ex) {
                DialogHelper.showError(stage, ctx.getAppConfig(), "Undo Failed", ex.getMessage());
            }
        });

        VBox rulesTab = new VBox(10,
                rulesTable,
                new HBox(8, addBtn, updateBtn, deleteBtn, previewBtn, runBtn),
                form);
        rulesTab.setPadding(new Insets(12));

        VBox historyTab = new VBox(10, new HBox(8, undoHistBtn), historyTable);
        historyTab.setPadding(new Insets(12));

        tabs.getTabs().addAll(new Tab("Automation Rules", rulesTab), new Tab("Execution History & Undo", historyTab));

        VBox root = new VBox(tabs);
        root.getStyleClass().add("app-root");
        VBox.setVgrow(tabs, Priority.ALWAYS);

        Scene scene = new Scene(root, 920, 620);
        ThemeManager.applyTheme(scene, ctx.getAppConfig());
        stage.setScene(scene);
        stage.show();
    }

    private AutomationEngineService.RuleDefinition buildDef(ComboBox<AutomationEngineService.RuleType> typeCombo,
                                                            TextField extField,
                                                            Spinner<Integer> daysSpin,
                                                            TextField destField,
                                                            TextField prefixField,
                                                            TextField suffixField) {
        AutomationEngineService.RuleDefinition def = new AutomationEngineService.RuleDefinition();
        def.setType(typeCombo.getValue());
        def.setExtensionsCsv(extField.getText());
        def.setOlderThanDays(daysSpin.getValue());
        def.setDestinationFolder(destField.getText().trim());
        def.setRenamePrefix(prefixField.getText());
        def.setRenameSuffix(suffixField.getText());
        return def;
    }
}
