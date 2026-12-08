package com.filepilot.controllers;

import com.filepilot.config.AppContext;
import com.filepilot.models.ConflictResolution;
import com.filepilot.models.FileItem;
import com.filepilot.models.FileTag;
import com.filepilot.models.TabState;
import com.filepilot.models.ViewMode;
import com.filepilot.repositories.RecentTabRepository;
import com.filepilot.services.filesystem.ClipboardService;
import com.filepilot.utilities.FormatUtils;
import com.filepilot.utilities.IconUtils;
import com.filepilot.utilities.PathSecurityUtils;
import javafx.application.Platform;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * Controller for one independent file browser pane supporting multi-tab navigation,
 * multiple view modes, drag-and-drop, sorting, filtering, and real filesystem operations.
 */
public class FilePaneController {

    private static final Logger LOG = LoggerFactory.getLogger(FilePaneController.class);
    private static final DataFormat TAB_DRAG_FORMAT = new DataFormat("application/x-filepilot-tab-id");

    public interface PaneListener {
        void onPaneFocused(FilePaneController pane);
        void onDirectoryChanged(FilePaneController pane, Path oldPath, Path newPath);
        void onSelectionChanged(FilePaneController pane, List<FileItem> selected, int totalCount);
        void onRequestCopyToOtherPane(FilePaneController sourcePane, List<Path> items);
        void onRequestMoveToOtherPane(FilePaneController sourcePane, List<Path> items);
        void onRequestCopyStructureToOtherPane(FilePaneController sourcePane, Path folder);
        void onRequestOpenArchiveManager(List<Path> paths);
        void onRequestExtractArchive(Path archivePath);
        void onRequestBatchRename(List<Path> paths);
        void onRequestCompareFiles(List<Path> paths);
        void onBookmarksChanged();
    }

    @FXML private VBox rootPane;
    @FXML private TabPane tabPane;
    @FXML private Button newTabBtn;
    @FXML private Button reopenTabBtn;
    @FXML private Button backBtn;
    @FXML private Button forwardBtn;
    @FXML private Button upBtn;
    @FXML private Button refreshBtn;
    @FXML private TextField addressField;
    @FXML private TextField filterField;
    @FXML private ComboBox<ViewMode> viewModeCombo;
    @FXML private ComboBox<TabState.SortField> sortFieldCombo;
    @FXML private ToggleButton sortOrderBtn;
    @FXML private StackPane contentStack;
    @FXML private TableView<FileItem> detailsTable;
    @FXML private TableColumn<FileItem, String> nameCol;
    @FXML private TableColumn<FileItem, String> typeCol;
    @FXML private TableColumn<FileItem, Long> sizeCol;
    @FXML private TableColumn<FileItem, String> modifiedCol;
    @FXML private TableColumn<FileItem, String> createdCol;
    @FXML private TableColumn<FileItem, String> tagsCol;
    @FXML private ListView<FileItem> listView;
    @FXML private ScrollPane gridScrollPane;
    @FXML private FlowPane gridFlowPane;
    @FXML private Label emptyStateLabel;

    private AppContext ctx;
    private String paneSide = "LEFT";
    private PaneListener listener;

    private final ObservableList<FileItem> currentItems = FXCollections.observableArrayList();
    private final Map<Tab, TabState> tabStates = new HashMap<>();
    private final Set<Path> selectedGridPaths = new HashSet<>();
    private boolean updatingControls = false;

    @FXML
    public void initialize() {
        backBtn.setGraphic(IconUtils.createIcon(IconUtils.BACK, 14, "#E2E8F0"));
        forwardBtn.setGraphic(IconUtils.createIcon(IconUtils.FORWARD, 14, "#E2E8F0"));
        upBtn.setGraphic(IconUtils.createIcon(IconUtils.UP, 14, "#E2E8F0"));
        refreshBtn.setGraphic(IconUtils.createIcon(IconUtils.REFRESH, 14, "#E2E8F0"));

        viewModeCombo.setItems(FXCollections.observableArrayList(ViewMode.values()));
        sortFieldCombo.setItems(FXCollections.observableArrayList(TabState.SortField.values()));

        setupDetailsTable();
        setupListView();
        setupDragAndDrop();

        viewModeCombo.valueProperty().addListener((obs, oldV, newV) -> {
            if (!updatingControls && newV != null && getActiveTabState() != null) {
                getActiveTabState().setViewMode(newV);
                applyViewMode();
            }
        });

        sortFieldCombo.valueProperty().addListener((obs, oldV, newV) -> {
            if (!updatingControls && newV != null && getActiveTabState() != null) {
                getActiveTabState().setSortField(newV);
                refreshCurrentDirectory();
            }
        });

        filterField.textProperty().addListener((obs, oldV, newV) -> {
            if (!updatingControls && getActiveTabState() != null) {
                getActiveTabState().setQuickFilter(newV);
                refreshCurrentDirectory();
            }
        });

        tabPane.getSelectionModel().selectedItemProperty().addListener((obs, oldTab, newTab) -> {
            if (newTab != null) {
                TabState st = tabStates.get(newTab);
                if (st != null) {
                    syncControlsFromTabState(st);
                    loadDirectoryAsync(st.getCurrentPath(), false);
                }
            }
        });

        rootPane.setOnMousePressed(e -> notifyFocused());
        detailsTable.focusedProperty().addListener((obs, o, n) -> { if (n) notifyFocused(); });
        listView.focusedProperty().addListener((obs, o, n) -> { if (n) notifyFocused(); });
        addressField.focusedProperty().addListener((obs, o, n) -> { if (n) notifyFocused(); });
    }

    public void init(AppContext ctx, String paneSide, PaneListener listener) {
        this.ctx = ctx;
        this.paneSide = paneSide;
        this.listener = listener;
        restoreOrInitTabs();
    }

    public void setActiveVisual(boolean active) {
        if (active) {
            if (!rootPane.getStyleClass().contains("file-pane-active")) {
                rootPane.getStyleClass().add("file-pane-active");
            }
        } else {
            rootPane.getStyleClass().remove("file-pane-active");
        }
    }

    public String getPaneSide() {
        return paneSide;
    }

    public void setPaneSide(String paneSide) {
        this.paneSide = paneSide;
        for (TabState st : tabStates.values()) {
            st.setPaneSide(paneSide);
        }
    }

    private void notifyFocused() {
        if (listener != null) {
            listener.onPaneFocused(this);
        }
    }

    private void setupDetailsTable() {
        detailsTable.setItems(currentItems);
        detailsTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        nameCol.setCellValueFactory(cell -> new SimpleStringProperty(formatDisplayName(cell.getValue())));
        nameCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || getTableRow() == null || getTableRow().getItem() == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    FileItem fi = getTableRow().getItem();
                    setText(item);
                    setGraphic(IconUtils.createFileIcon(fi.isDirectory(), fi.getName(), 16));
                    setOpacity(fi.isHidden() ? 0.65 : 1.0);
                }
            }
        });

        typeCol.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().getTypeDescription()));
        sizeCol.setCellValueFactory(cell -> new SimpleObjectProperty<>(cell.getValue().getSizeBytes()));
        sizeCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Long size, boolean empty) {
                super.updateItem(size, empty);
                if (empty || size == null || getTableRow() == null || getTableRow().getItem() == null) {
                    setText(null);
                } else {
                    setText(getTableRow().getItem().getFormattedSize());
                    setAlignment(Pos.CENTER_RIGHT);
                }
            }
        });
        modifiedCol.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().getFormattedModifiedTime()));
        createdCol.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().getFormattedCreatedTime()));
        tagsCol.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().getTagsSummary()));

        detailsTable.setRowFactory(tv -> {
            TableRow<FileItem> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (row.isEmpty()) {
                    return;
                }
                if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) {
                    openItem(row.getItem());
                }
            });
            return row;
        });

        detailsTable.setContextMenu(buildContextMenu());
        detailsTable.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> emitSelectionChanged());
        detailsTable.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                FileItem sel = detailsTable.getSelectionModel().getSelectedItem();
                if (sel != null) {
                    openItem(sel);
                    e.consume();
                }
            } else if (e.getCode() == KeyCode.BACK_SPACE) {
                onUp();
                e.consume();
            }
        });
    }

    private void setupListView() {
        listView.setItems(currentItems);
        listView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        listView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(FileItem item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    setText(formatDisplayName(item) + (item.isDirectory() ? "" : "  (" + item.getFormattedSize() + ")"));
                    setGraphic(IconUtils.createFileIcon(item.isDirectory(), item.getName(), 18));
                    setOpacity(item.isHidden() ? 0.65 : 1.0);
                }
            }
        });
        listView.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) {
                FileItem sel = listView.getSelectionModel().getSelectedItem();
                if (sel != null) {
                    openItem(sel);
                }
            }
        });
        listView.setContextMenu(buildContextMenu());
        listView.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> emitSelectionChanged());
    }

    private void setupDragAndDrop() {
        detailsTable.setOnDragDetected(e -> startDragFromSelection(detailsTable));
        listView.setOnDragDetected(e -> startDragFromSelection(listView));

        Node[] targets = {detailsTable, listView, gridScrollPane};
        for (Node target : targets) {
            target.setOnDragOver(e -> {
                if (e.getGestureSource() != target && e.getDragboard().hasFiles()) {
                    e.acceptTransferModes(TransferMode.COPY_OR_MOVE);
                }
                e.consume();
            });
            target.setOnDragDropped(e -> {
                Dragboard db = e.getDragboard();
                boolean success = false;
                if (db.hasFiles() && getCurrentPath() != null) {
                    List<Path> dropped = db.getFiles().stream().map(File::toPath).toList();
                    boolean isMove = e.getTransferMode() == TransferMode.MOVE;
                    executeTransfer(dropped, getCurrentPath(), isMove);
                    success = true;
                }
                e.setDropCompleted(success);
                e.consume();
            });
        }
    }

    private void startDragFromSelection(Node sourceNode) {
        List<FileItem> selected = getSelectedItems();
        if (selected.isEmpty()) {
            return;
        }
        Dragboard db = sourceNode.startDragAndDrop(TransferMode.COPY_OR_MOVE);
        ClipboardContent content = new ClipboardContent();
        content.putFiles(selected.stream().map(i -> i.getPath().toFile()).toList());
        db.setContent(content);
    }

    private String formatDisplayName(FileItem item) {
        if (ctx != null && !ctx.getAppConfig().isShowFileExtensions() && !item.isDirectory()) {
            return FormatUtils.getBaseName(item.getName());
        }
        return item.getName();
    }

    private void restoreOrInitTabs() {
        List<RecentTabRepository.SavedTabRecord> saved = List.of();
        if (ctx.getAppConfig().getStartupBehavior() == com.filepilot.config.AppConfig.StartupBehavior.RESTORE_TABS) {
            saved = ctx.getRecentTabRepository().getOpenTabs(paneSide);
        }
        if (saved.isEmpty()) {
            Path initial = "LEFT".equals(paneSide)
                    ? Paths.get(System.getProperty("user.home"))
                    : Paths.get(ctx.getAppConfig().getDefaultDownloadLocation());
            if (!Files.isDirectory(initial)) {
                initial = Paths.get(System.getProperty("user.home"));
            }
            addTab(initial, null, true);
        } else {
            Tab activeTab = null;
            for (RecentTabRepository.SavedTabRecord rec : saved) {
                Path p = PathSecurityUtils.parsePathSafe(rec.path());
                if (p == null || !Files.isDirectory(p)) {
                    p = Paths.get(System.getProperty("user.home"));
                }
                Tab t = addTab(p, rec.title(), false);
                if (rec.active()) {
                    activeTab = t;
                }
            }
            if (activeTab != null) {
                tabPane.getSelectionModel().select(activeTab);
            } else if (!tabPane.getTabs().isEmpty()) {
                tabPane.getSelectionModel().select(0);
            }
        }
    }

    public void persistTabs() {
        if (ctx == null) {
            return;
        }
        Tab selected = tabPane.getSelectionModel().getSelectedItem();
        List<RecentTabRepository.SavedTabRecord> list = new ArrayList<>();
        int idx = 0;
        for (Tab t : tabPane.getTabs()) {
            TabState st = tabStates.get(t);
            if (st != null && st.getCurrentPath() != null) {
                list.add(new RecentTabRepository.SavedTabRecord(
                        0, paneSide, st.getEffectiveTitle(), st.getCurrentPath().toString(), idx++, t == selected, null));
            }
        }
        ctx.getRecentTabRepository().replaceOpenTabs(paneSide, list);
    }

    public Tab addTab(Path initialPath, String customTitle, boolean select) {
        TabState st = new TabState(paneSide, initialPath.toAbsolutePath().normalize());
        if (ctx != null) {
            st.setViewMode(ctx.getAppConfig().getDefaultView());
            st.setSortField(ctx.getAppConfig().getDefaultSortField());
            st.setSortAscending(ctx.getAppConfig().isDefaultSortAscending());
        }
        if (customTitle != null && !customTitle.isBlank()) {
            st.setCustomTitle(customTitle);
        }

        Tab tab = new Tab();
        Label tabLabel = new Label(st.getEffectiveTitle());
        tab.setGraphic(tabLabel);
        tab.setClosable(true);

        // Drag tabs to reorder
        tabLabel.setOnDragDetected(e -> {
            Dragboard db = tabLabel.startDragAndDrop(TransferMode.MOVE);
            ClipboardContent cc = new ClipboardContent();
            cc.put(TAB_DRAG_FORMAT, st.getId());
            db.setContent(cc);
            e.consume();
        });
        tabLabel.setOnDragOver(e -> {
            if (e.getDragboard().hasContent(TAB_DRAG_FORMAT)) {
                e.acceptTransferModes(TransferMode.MOVE);
            }
            e.consume();
        });
        tabLabel.setOnDragDropped(e -> {
            Object content = e.getDragboard().getContent(TAB_DRAG_FORMAT);
            if (content instanceof String draggedId) {
                Tab draggedTab = tabStates.entrySet().stream()
                        .filter(entry -> entry.getValue().getId().equals(draggedId))
                        .map(Map.Entry::getKey)
                        .findFirst().orElse(null);
                if (draggedTab != null && draggedTab != tab) {
                    int targetIdx = tabPane.getTabs().indexOf(tab);
                    tabPane.getTabs().remove(draggedTab);
                    tabPane.getTabs().add(targetIdx, draggedTab);
                    tabPane.getSelectionModel().select(draggedTab);
                    persistTabs();
                    e.setDropCompleted(true);
                }
            }
            e.consume();
        });

        ContextMenu tabMenu = new ContextMenu();
        MenuItem miDup = new MenuItem("Duplicate Tab");
        miDup.setOnAction(e -> duplicateTab(tab));
        MenuItem miRename = new MenuItem("Rename Tab...");
        miRename.setOnAction(e -> renameTab(tab));
        MenuItem miClose = new MenuItem("Close Tab");
        miClose.setOnAction(e -> closeTab(tab));
        tabMenu.getItems().addAll(miDup, miRename, new SeparatorMenuItem(), miClose);
        tab.setContextMenu(tabMenu);

        tab.setOnCloseRequest(e -> {
            e.consume();
            closeTab(tab);
        });

        tabStates.put(tab, st);
        tabPane.getTabs().add(tab);
        if (select) {
            tabPane.getSelectionModel().select(tab);
            syncControlsFromTabState(st);
            loadDirectoryAsync(st.getCurrentPath(), false);
        }
        persistTabs();
        return tab;
    }

    private void updateTabTitle(Tab tab, TabState st) {
        if (tab != null && tab.getGraphic() instanceof Label lbl) {
            lbl.setText(st.getEffectiveTitle());
        }
    }

    @FXML
    public void onNewTab() {
        Path path = getCurrentPath() != null ? getCurrentPath() : Paths.get(System.getProperty("user.home"));
        addTab(path, null, true);
    }

    public void closeCurrentTab() {
        Tab active = tabPane.getSelectionModel().getSelectedItem();
        if (active != null) {
            closeTab(active);
        }
    }

    public void closeTab(Tab tab) {
        if (tabPane.getTabs().size() <= 1) {
            return; // Keep at least one tab open per pane
        }
        TabState st = tabStates.remove(tab);
        if (st != null && ctx != null && st.getCurrentPath() != null) {
            ctx.getRecentTabRepository().recordClosedTab(paneSide, st.getEffectiveTitle(), st.getCurrentPath().toString());
        }
        tabPane.getTabs().remove(tab);
        persistTabs();
    }

    public void duplicateTab(Tab tab) {
        TabState st = tabStates.get(tab);
        if (st == null) return;
        addTab(st.getCurrentPath(), st.getCustomTitle(), true);
    }

    public void renameTab(Tab tab) {
        TabState st = tabStates.get(tab);
        if (st == null) return;
        DialogHelper.promptText(getWindow(), ctx.getAppConfig(), "Rename Tab", "Tab title (leave blank for folder name):", st.getEffectiveTitle())
                .ifPresent(name -> {
                    st.setCustomTitle(name);
                    updateTabTitle(tab, st);
                    persistTabs();
                });
    }

    @FXML
    public void onReopenClosedTab() {
        if (ctx == null) return;
        RecentTabRepository.SavedTabRecord rec = ctx.getRecentTabRepository().popMostRecentlyClosedTab(paneSide);
        if (rec != null) {
            Path p = PathSecurityUtils.parsePathSafe(rec.path());
            if (p != null && Files.isDirectory(p)) {
                addTab(p, rec.title(), true);
            }
        }
    }

    public TabState getActiveTabState() {
        Tab t = tabPane.getSelectionModel().getSelectedItem();
        return t != null ? tabStates.get(t) : null;
    }

    public Path getCurrentPath() {
        TabState st = getActiveTabState();
        return st != null ? st.getCurrentPath() : null;
    }

    public void navigateTo(Path target) {
        if (target == null) return;
        Path normalized = target.toAbsolutePath().normalize();
        if (!Files.exists(normalized) || !Files.isDirectory(normalized)) {
            DialogHelper.showError(getWindow(), ctx.getAppConfig(), "Folder Not Found", "Cannot access folder:\n" + normalized);
            return;
        }
        TabState st = getActiveTabState();
        if (st == null) {
            addTab(normalized, null, true);
            return;
        }
        Path oldPath = st.getCurrentPath();
        st.navigateTo(normalized);
        updateTabTitle(tabPane.getSelectionModel().getSelectedItem(), st);
        syncControlsFromTabState(st);
        loadDirectoryAsync(normalized, true);
        persistTabs();
        if (listener != null) {
            listener.onDirectoryChanged(this, oldPath, normalized);
        }
    }

    /**
     * Used by synchronized browsing without pushing redundant sync loops.
     */
    public void navigateFromSync(Path target) {
        if (target == null || !Files.isDirectory(target)) {
            return;
        }
        TabState st = getActiveTabState();
        if (st == null || target.equals(st.getCurrentPath())) {
            return;
        }
        st.navigateTo(target);
        updateTabTitle(tabPane.getSelectionModel().getSelectedItem(), st);
        syncControlsFromTabState(st);
        loadDirectoryAsync(target, false);
        persistTabs();
    }

    @FXML
    public void onBack() {
        TabState st = getActiveTabState();
        if (st != null && st.canGoBack()) {
            Path old = st.getCurrentPath();
            Path prev = st.goBack();
            updateTabTitle(tabPane.getSelectionModel().getSelectedItem(), st);
            syncControlsFromTabState(st);
            loadDirectoryAsync(prev, false);
            persistTabs();
            if (listener != null) listener.onDirectoryChanged(this, old, prev);
        }
    }

    @FXML
    public void onForward() {
        TabState st = getActiveTabState();
        if (st != null && st.canGoForward()) {
            Path old = st.getCurrentPath();
            Path next = st.goForward();
            updateTabTitle(tabPane.getSelectionModel().getSelectedItem(), st);
            syncControlsFromTabState(st);
            loadDirectoryAsync(next, false);
            persistTabs();
            if (listener != null) listener.onDirectoryChanged(this, old, next);
        }
    }

    @FXML
    public void onUp() {
        Path current = getCurrentPath();
        if (current != null && current.getParent() != null) {
            navigateTo(current.getParent());
        }
    }

    @FXML
    public void onRefresh() {
        refreshCurrentDirectory();
    }

    @FXML
    private void onAddressEntered() {
        Path p = PathSecurityUtils.parsePathSafe(addressField.getText());
        if (p != null) {
            navigateTo(p);
        }
    }

    @FXML
    private void onToggleSortOrder() {
        TabState st = getActiveTabState();
        if (st != null) {
            st.setSortAscending(!st.isSortAscending());
            sortOrderBtn.setText(st.isSortAscending() ? "↑" : "↓");
            refreshCurrentDirectory();
        }
    }

    public void refreshCurrentDirectory() {
        Path p = getCurrentPath();
        if (p != null) {
            loadDirectoryAsync(p, false);
        }
    }

    private void syncControlsFromTabState(TabState st) {
        updatingControls = true;
        try {
            addressField.setText(st.getCurrentPath() != null ? st.getCurrentPath().toString() : "");
            filterField.setText(st.getQuickFilter());
            viewModeCombo.setValue(st.getViewMode());
            sortFieldCombo.setValue(st.getSortField());
            sortOrderBtn.setText(st.isSortAscending() ? "↑" : "↓");
            backBtn.setDisable(!st.canGoBack());
            forwardBtn.setDisable(!st.canGoForward());
            upBtn.setDisable(st.getCurrentPath() == null || st.getCurrentPath().getParent() == null);
            applyViewMode();
        } finally {
            updatingControls = false;
        }
    }

    private void applyViewMode() {
        TabState st = getActiveTabState();
        ViewMode mode = st != null ? st.getViewMode() : ViewMode.DETAILS;
        detailsTable.setVisible(mode == ViewMode.DETAILS);
        listView.setVisible(mode == ViewMode.LIST);
        boolean isGrid = mode == ViewMode.SMALL_ICONS || mode == ViewMode.LARGE_ICONS || mode == ViewMode.THUMBNAILS;
        gridScrollPane.setVisible(isGrid);
        if (isGrid) {
            rebuildGridView(mode);
        }
    }

    private void loadDirectoryAsync(Path dir, boolean recordRecent) {
        if (ctx == null || dir == null) {
            return;
        }
        TabState st = getActiveTabState();
        if (st == null) return;

        boolean showHidden = ctx.getAppConfig().isShowHiddenFiles();
        String filter = st.getQuickFilter();
        TabState.SortField sortField = st.getSortField();
        boolean asc = st.isSortAscending();

        Task<List<FileItem>> task = new Task<>() {
            @Override
            protected List<FileItem> call() {
                List<FileItem> items = ctx.getFileOperationsService().listDirectory(dir, showHidden, filter, sortField, asc);
                for (FileItem fi : items) {
                    List<FileTag> tags = ctx.getFileTagRepository().findByFile(fi.getPath().toString());
                    if (!tags.isEmpty()) {
                        fi.setTagsSummary(tags.stream().map(FileTag::tag).collect(Collectors.joining(", ")));
                    }
                }
                if (recordRecent) {
                    ctx.getRecentLocationRepository().recordVisit(dir.toString());
                }
                return items;
            }
        };

        task.setOnSucceeded(e -> {
            List<FileItem> loaded = task.getValue();
            currentItems.setAll(loaded);
            selectedGridPaths.clear();
            emptyStateLabel.setVisible(loaded.isEmpty());
            TabState active = getActiveTabState();
            if (active != null && (active.getViewMode() == ViewMode.SMALL_ICONS
                    || active.getViewMode() == ViewMode.LARGE_ICONS
                    || active.getViewMode() == ViewMode.THUMBNAILS)) {
                rebuildGridView(active.getViewMode());
            }
            emitSelectionChanged();
        });

        task.setOnFailed(e -> {
            Throwable ex = task.getException();
            LOG.warn("Failed to list directory {}", dir, ex);
            DialogHelper.showError(getWindow(), ctx.getAppConfig(), "Cannot Open Folder",
                    ex != null ? ex.getMessage() : "Access denied or folder unavailable.");
        });

        ctx.getTaskManager().submit("Loading " + dir.getFileName(), task);
    }

    private void rebuildGridView(ViewMode mode) {
        gridFlowPane.getChildren().clear();
        double iconSize = switch (mode) {
            case SMALL_ICONS -> 28;
            case LARGE_ICONS -> Math.max(48, ctx != null ? ctx.getAppConfig().getIconSize() : 48);
            case THUMBNAILS -> 96;
            default -> 48;
        };
        double tileWidth = switch (mode) {
            case SMALL_ICONS -> 150;
            case LARGE_ICONS -> 110;
            case THUMBNAILS -> 130;
            default -> 110;
        };

        for (FileItem item : currentItems) {
            VBox tile = new VBox(6);
            tile.setAlignment(Pos.CENTER);
            tile.setPrefWidth(tileWidth);
            tile.getStyleClass().add("grid-tile");
            if (selectedGridPaths.contains(item.getPath())) {
                tile.getStyleClass().add("grid-tile-selected");
            }

            Node graphic;
            if (mode == ViewMode.THUMBNAILS && !item.isDirectory() && isImageExt(item.getExtension())) {
                Image img = new Image(item.getPath().toUri().toString(), iconSize, iconSize, true, true, true);
                ImageView iv = new ImageView(img);
                iv.setFitWidth(iconSize);
                iv.setFitHeight(iconSize);
                iv.setPreserveRatio(true);
                graphic = iv;
            } else {
                graphic = IconUtils.createFileIcon(item.isDirectory(), item.getName(), iconSize);
            }

            Label nameLbl = new Label(formatDisplayName(item));
            nameLbl.setWrapText(true);
            nameLbl.setMaxWidth(tileWidth - 12);
            nameLbl.setAlignment(Pos.CENTER);
            tile.getChildren().addAll(graphic, nameLbl);

            tile.setOnMouseClicked(e -> {
                notifyFocused();
                if (!e.isControlDown()) {
                    selectedGridPaths.clear();
                }
                selectedGridPaths.add(item.getPath());
                rebuildGridSelectionStyles();
                emitSelectionChanged();
                if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) {
                    openItem(item);
                } else if (e.getButton() == MouseButton.SECONDARY) {
                    buildContextMenu().show(tile, e.getScreenX(), e.getScreenY());
                }
            });
            gridFlowPane.getChildren().add(tile);
        }
    }

    private void rebuildGridSelectionStyles() {
        for (int i = 0; i < gridFlowPane.getChildren().size() && i < currentItems.size(); i++) {
            Node tile = gridFlowPane.getChildren().get(i);
            FileItem item = currentItems.get(i);
            if (selectedGridPaths.contains(item.getPath())) {
                if (!tile.getStyleClass().contains("grid-tile-selected")) {
                    tile.getStyleClass().add("grid-tile-selected");
                }
            } else {
                tile.getStyleClass().remove("grid-tile-selected");
            }
        }
    }

    private boolean isImageExt(String ext) {
        return switch (ext.toLowerCase(Locale.ROOT)) {
            case "png", "jpg", "jpeg", "gif", "bmp", "webp" -> true;
            default -> false;
        };
    }

    public List<FileItem> getSelectedItems() {
        TabState st = getActiveTabState();
        ViewMode mode = st != null ? st.getViewMode() : ViewMode.DETAILS;
        if (mode == ViewMode.DETAILS) {
            return new ArrayList<>(detailsTable.getSelectionModel().getSelectedItems());
        }
        if (mode == ViewMode.LIST) {
            return new ArrayList<>(listView.getSelectionModel().getSelectedItems());
        }
        return currentItems.stream().filter(i -> selectedGridPaths.contains(i.getPath())).toList();
    }

    public List<Path> getSelectedPaths() {
        return getSelectedItems().stream().map(FileItem::getPath).toList();
    }

    public int getTotalItemCount() {
        return currentItems.size();
    }

    private void emitSelectionChanged() {
        if (listener != null) {
            listener.onSelectionChanged(this, getSelectedItems(), currentItems.size());
        }
    }

    public void openItem(FileItem item) {
        if (item.isDirectory()) {
            navigateTo(item.getPath());
        } else {
            try {
                ctx.getFileOperationsService().openWithDefaultApp(item.getPath());
            } catch (Exception e) {
                DialogHelper.showError(getWindow(), ctx.getAppConfig(), "Cannot Open File", e.getMessage());
            }
        }
    }

    public void selectAll() {
        TabState st = getActiveTabState();
        ViewMode mode = st != null ? st.getViewMode() : ViewMode.DETAILS;
        if (mode == ViewMode.DETAILS) {
            detailsTable.getSelectionModel().selectAll();
        } else if (mode == ViewMode.LIST) {
            listView.getSelectionModel().selectAll();
        } else {
            selectedGridPaths.clear();
            currentItems.forEach(i -> selectedGridPaths.add(i.getPath()));
            rebuildGridSelectionStyles();
            emitSelectionChanged();
        }
    }

    public void invertSelection() {
        TabState st = getActiveTabState();
        ViewMode mode = st != null ? st.getViewMode() : ViewMode.DETAILS;
        if (mode == ViewMode.DETAILS) {
            List<Integer> selectedIndices = new ArrayList<>(detailsTable.getSelectionModel().getSelectedIndices());
            detailsTable.getSelectionModel().clearSelection();
            for (int i = 0; i < currentItems.size(); i++) {
                if (!selectedIndices.contains(i)) {
                    detailsTable.getSelectionModel().select(i);
                }
            }
        } else if (mode == ViewMode.LIST) {
            List<Integer> selectedIndices = new ArrayList<>(listView.getSelectionModel().getSelectedIndices());
            listView.getSelectionModel().clearSelection();
            for (int i = 0; i < currentItems.size(); i++) {
                if (!selectedIndices.contains(i)) {
                    listView.getSelectionModel().select(i);
                }
            }
        } else {
            Set<Path> next = new HashSet<>();
            for (FileItem item : currentItems) {
                if (!selectedGridPaths.contains(item.getPath())) {
                    next.add(item.getPath());
                }
            }
            selectedGridPaths.clear();
            selectedGridPaths.addAll(next);
            rebuildGridSelectionStyles();
            emitSelectionChanged();
        }
    }

    public void copySelectedToClipboard() {
        List<Path> paths = getSelectedPaths();
        if (!paths.isEmpty()) {
            ctx.getClipboardService().copyFiles(paths);
        }
    }

    public void cutSelectedToClipboard() {
        List<Path> paths = getSelectedPaths();
        if (!paths.isEmpty()) {
            ctx.getClipboardService().cutFiles(paths);
        }
    }

    public void pasteFromClipboard() {
        Path dest = getCurrentPath();
        if (dest == null) return;
        List<Path> files = ctx.getClipboardService().getFilesToPaste();
        if (files.isEmpty()) return;
        boolean isMove = ctx.getClipboardService().getMode() == ClipboardService.Mode.CUT;
        executeTransfer(files, dest, isMove);
        if (isMove) {
            ctx.getClipboardService().clearCutState();
        }
    }

    public void executeTransfer(List<Path> sources, Path targetDir, boolean isMove) {
        if (sources.isEmpty() || targetDir == null) return;
        AtomicBoolean cancelled = new AtomicBoolean(false);
        String verb = isMove ? "Moving " : "Copying ";
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() {
                updateMessage(verb + sources.size() + " item(s)...");
                if (isMove) {
                    ctx.getFileOperationsService().moveItems(sources, targetDir,
                            (s, t) -> resolveConflictWithConfig(s, t),
                            (done, total) -> updateProgress(done, Math.max(1, total)),
                            cancelled);
                } else {
                    ctx.getFileOperationsService().copyItems(sources, targetDir,
                            (s, t) -> resolveConflictWithConfig(s, t),
                            (done, total) -> updateProgress(done, Math.max(1, total)),
                            cancelled);
                }
                return null;
            }
        };
        task.setOnCancelled(e -> cancelled.set(true));
        task.setOnSucceeded(e -> refreshCurrentDirectory());
        task.setOnFailed(e -> {
            Throwable ex = task.getException();
            if (!(ex instanceof com.filepilot.exceptions.OperationCancelledException)) {
                DialogHelper.showError(getWindow(), ctx.getAppConfig(), verb + "Failed",
                        ex != null ? ex.getMessage() : "Unknown error");
            }
            refreshCurrentDirectory();
        });
        ctx.getTaskManager().submit(verb + sources.size() + " item(s)", task);
    }

    private ConflictResolution resolveConflictWithConfig(Path src, Path dst) {
        if (!ctx.getAppConfig().isConfirmOverwrite()) {
            return new ConflictResolution(com.filepilot.models.ConflictAction.REPLACE, true);
        }
        return DialogHelper.askConflictResolution(getWindow(), ctx.getAppConfig(), src, dst);
    }

    public void createNewFolder() {
        Path dir = getCurrentPath();
        if (dir == null) return;
        DialogHelper.promptText(getWindow(), ctx.getAppConfig(), "New Folder", "Folder name:", "New Folder")
                .ifPresent(name -> {
                    try {
                        ctx.getFileOperationsService().createFolder(dir, name);
                        refreshCurrentDirectory();
                    } catch (Exception e) {
                        DialogHelper.showError(getWindow(), ctx.getAppConfig(), "Create Folder Failed", e.getMessage());
                    }
                });
    }

    public void createNewFile() {
        Path dir = getCurrentPath();
        if (dir == null) return;
        DialogHelper.promptText(getWindow(), ctx.getAppConfig(), "New File", "File name:", "untitled.txt")
                .ifPresent(name -> {
                    try {
                        ctx.getFileOperationsService().createFile(dir, name);
                        refreshCurrentDirectory();
                    } catch (Exception e) {
                        DialogHelper.showError(getWindow(), ctx.getAppConfig(), "Create File Failed", e.getMessage());
                    }
                });
    }

    public void renameSelected() {
        List<FileItem> selected = getSelectedItems();
        if (selected.isEmpty()) return;
        if (selected.size() > 1 && listener != null) {
            listener.onRequestBatchRename(getSelectedPaths());
            return;
        }
        FileItem item = selected.get(0);
        DialogHelper.promptText(getWindow(), ctx.getAppConfig(), "Rename", "New name:", item.getName())
                .ifPresent(newName -> {
                    try {
                        ctx.getFileOperationsService().rename(item.getPath(), newName);
                        refreshCurrentDirectory();
                    } catch (Exception e) {
                        DialogHelper.showError(getWindow(), ctx.getAppConfig(), "Rename Failed", e.getMessage());
                    }
                });
    }

    public void duplicateSelected() {
        List<Path> paths = getSelectedPaths();
        if (paths.isEmpty()) return;
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() {
                for (int i = 0; i < paths.size(); i++) {
                    updateProgress(i, paths.size());
                    ctx.getFileOperationsService().duplicate(paths.get(i));
                }
                updateProgress(paths.size(), paths.size());
                return null;
            }
        };
        task.setOnSucceeded(e -> refreshCurrentDirectory());
        task.setOnFailed(e -> DialogHelper.showError(getWindow(), ctx.getAppConfig(), "Duplicate Failed",
                task.getException() != null ? task.getException().getMessage() : "Error"));
        ctx.getTaskManager().submit("Duplicating " + paths.size() + " item(s)", task);
    }

    public void deleteSelected(boolean permanent) {
        List<Path> paths = getSelectedPaths();
        if (paths.isEmpty()) return;

        if (permanent) {
            boolean ok = DialogHelper.confirm(getWindow(), ctx.getAppConfig(),
                    "Permanent Delete",
                    "Permanently delete " + paths.size() + " item(s)?",
                    "This bypasses the Recycle Bin and cannot be undone.");
            if (!ok) return;
        } else if (ctx.getAppConfig().isConfirmDeletion()) {
            boolean ok = DialogHelper.confirm(getWindow(), ctx.getAppConfig(),
                    "Move to Recycle Bin",
                    "Move " + paths.size() + " item(s) to the Recycle Bin?",
                    paths.size() == 1 ? paths.get(0).toString() : paths.size() + " selected items");
            if (!ok) return;
        }

        AtomicBoolean cancelled = new AtomicBoolean(false);
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() {
                if (permanent) {
                    ctx.getFileOperationsService().deletePermanently(paths, cancelled);
                } else {
                    ctx.getFileOperationsService().moveToRecycleBin(paths);
                }
                return null;
            }
        };
        task.setOnSucceeded(e -> refreshCurrentDirectory());
        task.setOnFailed(e -> {
            DialogHelper.showError(getWindow(), ctx.getAppConfig(), "Delete Failed",
                    task.getException() != null ? task.getException().getMessage() : "Unknown error");
            refreshCurrentDirectory();
        });
        ctx.getTaskManager().submit(permanent ? "Deleting permanently" : "Moving to Recycle Bin", task);
    }

    private ContextMenu buildContextMenu() {
        ContextMenu menu = new ContextMenu();

        MenuItem miOpen = new MenuItem("Open");
        miOpen.setOnAction(e -> {
            List<FileItem> sel = getSelectedItems();
            if (!sel.isEmpty()) openItem(sel.get(0));
        });

        MenuItem miOpenWith = new MenuItem("Open With...");
        miOpenWith.setOnAction(e -> {
            List<FileItem> sel = getSelectedItems();
            if (!sel.isEmpty() && !sel.get(0).isDirectory()) {
                ctx.getFileOperationsService().openWithDialog(sel.get(0).getPath());
            }
        });

        MenuItem miOpenNewTab = new MenuItem("Open Folder in New Tab");
        miOpenNewTab.setOnAction(e -> {
            List<FileItem> sel = getSelectedItems();
            if (!sel.isEmpty() && sel.get(0).isDirectory()) {
                addTab(sel.get(0).getPath(), null, true);
            }
        });

        MenuItem miCopy = new MenuItem("Copy (Ctrl+C)");
        miCopy.setOnAction(e -> copySelectedToClipboard());

        MenuItem miCut = new MenuItem("Cut (Ctrl+X)");
        miCut.setOnAction(e -> cutSelectedToClipboard());

        MenuItem miPaste = new MenuItem("Paste (Ctrl+V)");
        miPaste.setOnAction(e -> pasteFromClipboard());

        MenuItem miCopyOther = new MenuItem("Copy to Other Pane");
        miCopyOther.setOnAction(e -> {
            if (listener != null && !getSelectedPaths().isEmpty()) {
                listener.onRequestCopyToOtherPane(this, getSelectedPaths());
            }
        });

        MenuItem miMoveOther = new MenuItem("Move to Other Pane");
        miMoveOther.setOnAction(e -> {
            if (listener != null && !getSelectedPaths().isEmpty()) {
                listener.onRequestMoveToOtherPane(this, getSelectedPaths());
            }
        });

        MenuItem miCopyStruct = new MenuItem("Copy Folder Structure to Other Pane");
        miCopyStruct.setOnAction(e -> {
            List<FileItem> sel = getSelectedItems();
            if (listener != null && !sel.isEmpty() && sel.get(0).isDirectory()) {
                listener.onRequestCopyStructureToOtherPane(this, sel.get(0).getPath());
            }
        });

        MenuItem miDuplicate = new MenuItem("Duplicate (Ctrl+D)");
        miDuplicate.setOnAction(e -> duplicateSelected());

        MenuItem miRename = new MenuItem("Rename (F2)");
        miRename.setOnAction(e -> renameSelected());

        MenuItem miBatchRename = new MenuItem("Batch Rename...");
        miBatchRename.setOnAction(e -> {
            if (listener != null && !getSelectedPaths().isEmpty()) {
                listener.onRequestBatchRename(getSelectedPaths());
            }
        });

        MenuItem miArchive = new MenuItem("Compress / Manage Archive...");
        miArchive.setOnAction(e -> {
            if (listener != null && !getSelectedPaths().isEmpty()) {
                listener.onRequestOpenArchiveManager(getSelectedPaths());
            }
        });

        MenuItem miExtract = new MenuItem("Extract Archive...");
        miExtract.setOnAction(e -> {
            List<Path> sel = getSelectedPaths();
            if (listener != null && !sel.isEmpty()) {
                listener.onRequestExtractArchive(sel.get(0));
            }
        });

        MenuItem miCompare = new MenuItem("Compare Selected");
        miCompare.setOnAction(e -> {
            if (listener != null && getSelectedPaths().size() == 2) {
                listener.onRequestCompareFiles(getSelectedPaths());
            }
        });

        MenuItem miNewFolder = new MenuItem("New Folder (Ctrl+Shift+N)");
        miNewFolder.setOnAction(e -> createNewFolder());

        MenuItem miNewFile = new MenuItem("New File...");
        miNewFile.setOnAction(e -> createNewFile());

        MenuItem miCopyPath = new MenuItem("Copy File Path(s)");
        miCopyPath.setOnAction(e -> ctx.getClipboardService().copyFilePaths(getSelectedPaths()));

        MenuItem miCopyNames = new MenuItem("Copy Filename(s)");
        miCopyNames.setOnAction(e -> ctx.getClipboardService().copyFileNames(getSelectedPaths()));

        MenuItem miCopyFolder = new MenuItem("Copy Folder Path");
        miCopyFolder.setOnAction(e -> {
            List<Path> sel = getSelectedPaths();
            if (sel.isEmpty() && getCurrentPath() != null) {
                ctx.getClipboardService().copyText(getCurrentPath().toString());
            } else {
                ctx.getClipboardService().copyFolderPaths(sel);
            }
        });

        MenuItem miSelectAll = new MenuItem("Select All (Ctrl+A)");
        miSelectAll.setOnAction(e -> selectAll());

        MenuItem miInvert = new MenuItem("Invert Selection");
        miInvert.setOnAction(e -> invertSelection());

        MenuItem miPinFavorite = new MenuItem("Pin to Favorites");
        miPinFavorite.setOnAction(e -> {
            List<FileItem> sel = getSelectedItems();
            Path target = (!sel.isEmpty() && sel.get(0).isDirectory()) ? sel.get(0).getPath() : getCurrentPath();
            if (target != null) {
                String title = target.getFileName() != null ? target.getFileName().toString() : target.toString();
                ctx.getBookmarkRepository().addOrUpdate(title, target.toString(), "Favorites");
                if (listener != null) listener.onBookmarksChanged();
            }
        });

        MenuItem miRecycle = new MenuItem("Move to Recycle Bin (Del)");
        miRecycle.setOnAction(e -> deleteSelected(false));

        MenuItem miDeletePerm = new MenuItem("Delete Permanently (Shift+Del)");
        miDeletePerm.setOnAction(e -> deleteSelected(true));

        MenuItem miProps = new MenuItem("Properties");
        miProps.setOnAction(e -> {
            List<FileItem> sel = getSelectedItems();
            if (!sel.isEmpty()) {
                DialogHelper.showPropertiesDialog(getWindow(), ctx, sel.get(0));
            }
        });

        menu.getItems().addAll(
                miOpen, miOpenWith, miOpenNewTab, new SeparatorMenuItem(),
                miCopy, miCut, miPaste, miDuplicate, new SeparatorMenuItem(),
                miCopyOther, miMoveOther, miCopyStruct, new SeparatorMenuItem(),
                miRename, miBatchRename, new SeparatorMenuItem(),
                miArchive, miExtract, miCompare, new SeparatorMenuItem(),
                miNewFolder, miNewFile, new SeparatorMenuItem(),
                miCopyPath, miCopyNames, miCopyFolder, new SeparatorMenuItem(),
                miSelectAll, miInvert, miPinFavorite, new SeparatorMenuItem(),
                miRecycle, miDeletePerm, new SeparatorMenuItem(),
                miProps
        );

        menu.setOnShowing(e -> {
            List<FileItem> sel = getSelectedItems();
            boolean hasSel = !sel.isEmpty();
            miOpen.setDisable(!hasSel);
            miOpenWith.setDisable(sel.size() != 1 || sel.get(0).isDirectory());
            miOpenNewTab.setDisable(sel.size() != 1 || !sel.get(0).isDirectory());
            miCopy.setDisable(!hasSel);
            miCut.setDisable(!hasSel);
            miDuplicate.setDisable(!hasSel);
            miCopyOther.setDisable(!hasSel);
            miMoveOther.setDisable(!hasSel);
            miCopyStruct.setDisable(sel.size() != 1 || !sel.get(0).isDirectory());
            miRename.setDisable(!hasSel);
            miBatchRename.setDisable(!hasSel);
            miArchive.setDisable(!hasSel);
            miExtract.setDisable(sel.size() != 1 || sel.get(0).isDirectory());
            miCompare.setDisable(sel.size() != 2);
            miCopyPath.setDisable(!hasSel);
            miCopyNames.setDisable(!hasSel);
            miRecycle.setDisable(!hasSel);
            miDeletePerm.setDisable(!hasSel);
            miProps.setDisable(sel.size() != 1);
            miPaste.setDisable(ctx.getClipboardService().getFilesToPaste().isEmpty());
        });

        return menu;
    }

    private Window getWindow() {
        return rootPane.getScene() != null ? rootPane.getScene().getWindow() : null;
    }
}
