package com.filepilot.controllers;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.filepilot.config.AppContext;
import com.filepilot.config.ThemeManager;
import com.filepilot.models.DriveInfo;
import com.filepilot.models.SavedSearch;
import com.filepilot.services.search.SearchEngineService;
import com.filepilot.utilities.FormatUtils;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Advanced search dialog supporting explicit multi-location scopes, rich metadata/content filters,
 * saved search profiles, live streaming results, and direct navigation to matches.
 */
public class SearchDialog {

    private static final ObjectMapper MAPPER = new ObjectMapper().registerModule(new JavaTimeModule());

    private final AppContext ctx;
    private final Path initialFolder;
    private final Consumer<Path> onOpenLocation;
    private final SearchEngineService searchService = new SearchEngineService();

    public SearchDialog(AppContext ctx, Path initialFolder, Consumer<Path> onOpenLocation) {
        this.ctx = ctx;
        this.initialFolder = initialFolder;
        this.onOpenLocation = onOpenLocation;
    }

    public void show(Window owner) {
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.NONE);
        stage.setTitle("FilePilot Pro — Advanced Search Engine");

        // Scope list
        ListView<String> scopeList = new ListView<>();
        scopeList.setPrefHeight(75);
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

        ComboBox<DriveInfo> drivePicker = new ComboBox<>(FXCollections.observableArrayList(ctx.getLocalLocationProvider().listRoots()));
        drivePicker.setPromptText("Add Drive...");
        Button addDriveBtn = new Button("Add Drive");
        addDriveBtn.getStyleClass().add("toolbar-btn");
        addDriveBtn.setOnAction(e -> {
            DriveInfo sel = drivePicker.getValue();
            if (sel != null && !scopeList.getItems().contains(sel.rootPath().toString())) {
                scopeList.getItems().add(sel.rootPath().toString());
            }
        });

        Button removeScopeBtn = new Button("Remove Selected");
        removeScopeBtn.getStyleClass().add("toolbar-btn");
        removeScopeBtn.setOnAction(e -> {
            String sel = scopeList.getSelectionModel().getSelectedItem();
            if (sel != null) scopeList.getItems().remove(sel);
        });

        // Filter inputs
        TextField nameField = new TextField();
        nameField.setPromptText("Name, wildcard (*.pdf), or regex...");
        CheckBox regexCheck = new CheckBox("Regex");
        TextField extField = new TextField();
        extField.setPromptText("Extensions (e.g. pdf, docx, png)");
        ComboBox<SearchEngineService.FileTypeFilter> typeCombo = new ComboBox<>(
                FXCollections.observableArrayList(SearchEngineService.FileTypeFilter.values()));
        typeCombo.setValue(SearchEngineService.FileTypeFilter.ALL);

        TextField minSizeMbField = new TextField();
        minSizeMbField.setPromptText("Min MB");
        minSizeMbField.setPrefWidth(80);
        TextField maxSizeMbField = new TextField();
        maxSizeMbField.setPromptText("Max MB");
        maxSizeMbField.setPrefWidth(80);

        DatePicker createdAfter = new DatePicker();
        DatePicker createdBefore = new DatePicker();
        DatePicker modifiedAfter = new DatePicker();
        DatePicker modifiedBefore = new DatePicker();

        TextField pathContainsField = new TextField();
        pathContainsField.setPromptText("Folder path contains...");
        TextField contentQueryField = new TextField();
        contentQueryField.setPromptText("Search inside text files...");
        CheckBox includeHiddenCheck = new CheckBox("Include hidden files");

        // Saved searches
        ComboBox<SavedSearch> savedCombo = new ComboBox<>(FXCollections.observableArrayList(ctx.getSavedSearchRepository().findAll()));
        savedCombo.setPromptText("Saved searches...");
        savedCombo.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(SavedSearch item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.name());
            }
        });
        savedCombo.setButtonCell(new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(SavedSearch item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "Saved searches..." : item.name());
            }
        });
        savedCombo.valueProperty().addListener((obs, o, n) -> {
            if (n != null) {
                try {
                    SearchEngineService.SearchCriteria c = MAPPER.readValue(n.filterJson(), SearchEngineService.SearchCriteria.class);
                    nameField.setText(c.getNameQuery());
                    regexCheck.setSelected(c.isRegexName());
                    extField.setText(c.getExtensionsCsv());
                    typeCombo.setValue(c.getTypeFilter());
                    minSizeMbField.setText(c.getMinSizeBytes() != null ? Long.toString(c.getMinSizeBytes() / (1024 * 1024)) : "");
                    maxSizeMbField.setText(c.getMaxSizeBytes() != null ? Long.toString(c.getMaxSizeBytes() / (1024 * 1024)) : "");
                    createdAfter.setValue(c.getCreatedAfter());
                    createdBefore.setValue(c.getCreatedBefore());
                    modifiedAfter.setValue(c.getModifiedAfter());
                    modifiedBefore.setValue(c.getModifiedBefore());
                    pathContainsField.setText(c.getPathContains());
                    contentQueryField.setText(c.getContentQuery());
                    includeHiddenCheck.setSelected(c.isIncludeHidden());
                } catch (Exception ignored) {
                }
            }
        });

        Button saveFilterBtn = new Button("Save Filter");
        saveFilterBtn.getStyleClass().add("toolbar-btn");
        saveFilterBtn.setOnAction(e -> DialogHelper.promptText(stage, ctx.getAppConfig(), "Save Search Filter", "Filter name:", "")
                .ifPresent(filterName -> {
                    try {
                        SearchEngineService.SearchCriteria c = buildCriteria(scopeList, nameField, regexCheck, extField,
                                typeCombo, minSizeMbField, maxSizeMbField, createdAfter, createdBefore,
                                modifiedAfter, modifiedBefore, pathContainsField, contentQueryField, includeHiddenCheck);
                        ctx.getSavedSearchRepository().save(filterName, MAPPER.writeValueAsString(c));
                        savedCombo.setItems(FXCollections.observableArrayList(ctx.getSavedSearchRepository().findAll()));
                    } catch (Exception ex) {
                        DialogHelper.showError(stage, ctx.getAppConfig(), "Save Failed", ex.getMessage());
                    }
                }));

        GridPane filterGrid = new GridPane();
        filterGrid.setHgap(10);
        filterGrid.setVgap(8);
        filterGrid.getStyleClass().add("card-panel");

        filterGrid.add(new Label("Name / Pattern:"), 0, 0);
        filterGrid.add(new HBox(6, nameField, regexCheck), 1, 0);
        HBox.setHgrow(nameField, Priority.ALWAYS);

        filterGrid.add(new Label("Extensions / Type:"), 0, 1);
        filterGrid.add(new HBox(6, extField, typeCombo), 1, 1);

        filterGrid.add(new Label("Size Range (MB):"), 0, 2);
        filterGrid.add(new HBox(6, new Label("Min:"), minSizeMbField, new Label("Max:"), maxSizeMbField, includeHiddenCheck), 1, 2);

        filterGrid.add(new Label("Created Date:"), 0, 3);
        filterGrid.add(new HBox(6, new Label("After:"), createdAfter, new Label("Before:"), createdBefore), 1, 3);

        filterGrid.add(new Label("Modified Date:"), 0, 4);
        filterGrid.add(new HBox(6, new Label("After:"), modifiedAfter, new Label("Before:"), modifiedBefore), 1, 4);

        filterGrid.add(new Label("Path / Content:"), 0, 5);
        filterGrid.add(new HBox(6, pathContainsField, contentQueryField), 1, 5);
        HBox.setHgrow(pathContainsField, Priority.ALWAYS);
        HBox.setHgrow(contentQueryField, Priority.ALWAYS);

        // Results table
        ObservableList<SearchEngineService.SearchResult> results = FXCollections.observableArrayList();
        TableView<SearchEngineService.SearchResult> table = new TableView<>(results);
        TableColumn<SearchEngineService.SearchResult, String> nameCol = new TableColumn<>("Name");
        nameCol.setPrefWidth(190);
        nameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().item().getName()));

        TableColumn<SearchEngineService.SearchResult, String> pathCol = new TableColumn<>("Location");
        pathCol.setPrefWidth(320);
        pathCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().item().getPath().toString()));

        TableColumn<SearchEngineService.SearchResult, String> sizeCol = new TableColumn<>("Size");
        sizeCol.setPrefWidth(90);
        sizeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().item().getFormattedSize()));

        TableColumn<SearchEngineService.SearchResult, String> modCol = new TableColumn<>("Modified");
        modCol.setPrefWidth(130);
        modCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().item().getFormattedModifiedTime()));

        TableColumn<SearchEngineService.SearchResult, String> snippetCol = new TableColumn<>("Content Match");
        snippetCol.setPrefWidth(220);
        snippetCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().matchedLineNumber() > 0
                        ? "L" + c.getValue().matchedLineNumber() + ": " + c.getValue().matchedSnippet()
                        : ""));

        table.getColumns().addAll(nameCol, pathCol, sizeCol, modCol, snippetCol);
        table.setRowFactory(tv -> {
            TableRow<SearchEngineService.SearchResult> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (!row.isEmpty() && e.getClickCount() == 2 && onOpenLocation != null) {
                    Path p = row.getItem().item().getPath();
                    onOpenLocation.accept(row.getItem().item().isDirectory() ? p : p.getParent());
                }
            });
            return row;
        });
        VBox.setVgrow(table, Priority.ALWAYS);

        Label statusLabel = new Label("Select locations and click Search. Never auto-scans drives without permission.");
        statusLabel.getStyleClass().add("muted-label");

        final AtomicBoolean[] activeCancel = {new AtomicBoolean(false)};
        Button searchBtn = new Button("Search");
        searchBtn.getStyleClass().add("primary-btn");
        Button cancelBtn = new Button("Cancel Search");
        cancelBtn.getStyleClass().add("danger-btn");
        cancelBtn.setDisable(true);
        Button openLocBtn = new Button("Open Result Location");
        openLocBtn.getStyleClass().add("toolbar-btn");
        openLocBtn.setOnAction(e -> {
            var sel = table.getSelectionModel().getSelectedItem();
            if (sel != null && onOpenLocation != null) {
                Path p = sel.item().getPath();
                onOpenLocation.accept(sel.item().isDirectory() ? p : p.getParent());
            }
        });

        searchBtn.setOnAction(e -> {
            if (scopeList.getItems().isEmpty()) {
                DialogHelper.showError(stage, ctx.getAppConfig(), "No Search Scope", "Please add at least one folder or drive to search.");
                return;
            }
            activeCancel[0].set(true);
            AtomicBoolean cancelFlag = new AtomicBoolean(false);
            activeCancel[0] = cancelFlag;

            results.clear();
            searchBtn.setDisable(true);
            cancelBtn.setDisable(false);
            statusLabel.setText("Searching...");

            SearchEngineService.SearchCriteria criteria = buildCriteria(scopeList, nameField, regexCheck, extField,
                    typeCombo, minSizeMbField, maxSizeMbField, createdAfter, createdBefore,
                    modifiedAfter, modifiedBefore, pathContainsField, contentQueryField, includeHiddenCheck);

            Thread t = new Thread(() -> {
                List<SearchEngineService.SearchResult> found = searchService.search(
                        criteria,
                        cancelFlag,
                        res -> Platform.runLater(() -> results.add(res)),
                        dir -> Platform.runLater(() -> statusLabel.setText("Scanning: " + dir + " (" + results.size() + " found)"))
                );
                Platform.runLater(() -> {
                    searchBtn.setDisable(false);
                    cancelBtn.setDisable(true);
                    statusLabel.setText((cancelFlag.get() ? "Cancelled. " : "Completed. ") + found.size() + " match(es) found.");
                });
            }, "filepilot-search");
            t.setDaemon(true);
            t.start();
        });

        cancelBtn.setOnAction(e -> activeCancel[0].set(true));

        stage.setOnCloseRequest(e -> activeCancel[0].set(true));

        HBox scopeBtns = new HBox(8, addFolderBtn, drivePicker, addDriveBtn, removeScopeBtn, savedCombo, saveFilterBtn);
        HBox actionBtns = new HBox(8, searchBtn, cancelBtn, openLocBtn, statusLabel);
        actionBtns.setStyle("-fx-alignment: CENTER_LEFT;");

        VBox root = new VBox(10,
                new Label("Search Locations (explicit user selection):"),
                scopeList,
                scopeBtns,
                filterGrid,
                actionBtns,
                table);
        root.setPadding(new Insets(14));
        root.getStyleClass().add("app-root");

        Scene scene = new Scene(root, 980, 680);
        ThemeManager.applyTheme(scene, ctx.getAppConfig());
        stage.setScene(scene);
        stage.show();
    }

    private SearchEngineService.SearchCriteria buildCriteria(ListView<String> scopeList,
                                                             TextField nameField,
                                                             CheckBox regexCheck,
                                                             TextField extField,
                                                             ComboBox<SearchEngineService.FileTypeFilter> typeCombo,
                                                             TextField minSizeMbField,
                                                             TextField maxSizeMbField,
                                                             DatePicker createdAfter,
                                                             DatePicker createdBefore,
                                                             DatePicker modifiedAfter,
                                                             DatePicker modifiedBefore,
                                                             TextField pathContainsField,
                                                             TextField contentQueryField,
                                                             CheckBox includeHiddenCheck) {
        SearchEngineService.SearchCriteria c = new SearchEngineService.SearchCriteria();
        List<Path> roots = new ArrayList<>();
        for (String s : scopeList.getItems()) {
            roots.add(Paths.get(s));
        }
        c.setRoots(roots);
        c.setNameQuery(nameField.getText());
        c.setRegexName(regexCheck.isSelected());
        c.setExtensionsCsv(extField.getText());
        c.setTypeFilter(typeCombo.getValue());
        c.setMinSizeBytes(parseMb(minSizeMbField.getText()));
        c.setMaxSizeBytes(parseMb(maxSizeMbField.getText()));
        c.setCreatedAfter(createdAfter.getValue());
        c.setCreatedBefore(createdBefore.getValue());
        c.setModifiedAfter(modifiedAfter.getValue());
        c.setModifiedBefore(modifiedBefore.getValue());
        c.setPathContains(pathContainsField.getText());
        c.setContentQuery(contentQueryField.getText());
        c.setIncludeHidden(includeHiddenCheck.isSelected());
        return c;
    }

    private Long parseMb(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return Long.parseLong(raw.trim()) * 1024L * 1024L;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
