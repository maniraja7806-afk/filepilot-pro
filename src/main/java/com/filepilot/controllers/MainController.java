package com.filepilot.controllers;

import com.filepilot.config.AppContext;
import com.filepilot.config.ShortcutManager;
import com.filepilot.config.ThemeManager;
import com.filepilot.models.BookmarkItem;
import com.filepilot.models.DriveInfo;
import com.filepilot.models.FileItem;
import com.filepilot.models.OperationLogEntry;
import com.filepilot.models.RecentLocation;
import com.filepilot.services.filesystem.RecycleBinService;
import com.filepilot.services.preview.FilePreviewService;
import com.filepilot.utilities.FormatUtils;
import com.filepilot.utilities.IconUtils;
import com.filepilot.utilities.PathSecurityUtils;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.ListChangeListener;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Main window controller orchestrating dual-pane browsing, left navigation sidebar,
 * integrated preview/details panel, status bar, shortcuts, and specialized tool windows.
 */
public class MainController implements FilePaneController.PaneListener {

    private static final Logger LOG = LoggerFactory.getLogger(MainController.class);

    @FXML private BorderPane mainRoot;
    @FXML private StackPane logoContainer;
    @FXML private Button topBackBtn;
    @FXML private Button topForwardBtn;
    @FXML private Button topUpBtn;
    @FXML private Button topRefreshBtn;
    @FXML private TextField topAddressField;
    @FXML private Button topSearchBtn;
    @FXML private Button topNewFolderBtn;
    @FXML private Button topCopyBtn;
    @FXML private Button topCutBtn;
    @FXML private Button topPasteBtn;
    @FXML private Button topRenameBtn;
    @FXML private Button topDeleteBtn;
    @FXML private ToggleButton dualPaneToggle;
    @FXML private Button swapPanesBtn;
    @FXML private ToggleButton syncBrowseToggle;
    @FXML private Button topSettingsBtn;

    @FXML private VBox quickAccessBox;
    @FXML private VBox drivesBox;
    @FXML private VBox networkBox;
    @FXML private VBox favoritesBox;
    @FXML private VBox recentBox;
    @FXML private Button recycleBinSideBtn;

    @FXML private SplitPane dualSplitPane;
    @FXML private VBox rightDetailsPanel;
    @FXML private StackPane previewContainer;
    @FXML private HBox previewControlsBox;
    @FXML private GridPane detailsGrid;

    @FXML private Label statusItemsLabel;
    @FXML private Label statusSelectedLabel;
    @FXML private Label statusLocationLabel;
    @FXML private Label statusTaskLabel;
    @FXML private ProgressBar statusProgressBar;
    @FXML private Button cancelTaskBtn;

    private AppContext ctx;
    private FilePaneController leftPane;
    private Node leftPaneNode;
    private FilePaneController rightPane;
    private Node rightPaneNode;
    private FilePaneController activePane;
    private boolean syncBrowsing = false;
    private boolean panesSwapped = false;
    private FilePreviewPane filePreviewPane;
    private int detailRowIndex = 0;

    @FXML
    public void initialize() {
        logoContainer.getChildren().add(IconUtils.createIcon(IconUtils.LOGO, 22, "#3B82F6"));
        topBackBtn.setGraphic(IconUtils.createIcon(IconUtils.BACK, 15, "#E2E8F0"));
        topForwardBtn.setGraphic(IconUtils.createIcon(IconUtils.FORWARD, 15, "#E2E8F0"));
        topUpBtn.setGraphic(IconUtils.createIcon(IconUtils.UP, 15, "#E2E8F0"));
        topRefreshBtn.setGraphic(IconUtils.createIcon(IconUtils.REFRESH, 15, "#E2E8F0"));
        topSearchBtn.setGraphic(IconUtils.createIcon(IconUtils.SEARCH, 15, "#E2E8F0"));
        topNewFolderBtn.setGraphic(IconUtils.createIcon(IconUtils.NEW_FOLDER, 15, "#E2E8F0"));
        topCopyBtn.setGraphic(IconUtils.createIcon(IconUtils.COPY, 15, "#E2E8F0"));
        topCutBtn.setGraphic(IconUtils.createIcon(IconUtils.CUT, 15, "#E2E8F0"));
        topPasteBtn.setGraphic(IconUtils.createIcon(IconUtils.PASTE, 15, "#E2E8F0"));
        topRenameBtn.setGraphic(IconUtils.createIcon(IconUtils.RENAME, 15, "#E2E8F0"));
        topDeleteBtn.setGraphic(IconUtils.createIcon(IconUtils.DELETE, 15, "#EF4444"));
        dualPaneToggle.setGraphic(IconUtils.createIcon(IconUtils.SPLIT, 15, "#E2E8F0"));
        swapPanesBtn.setGraphic(IconUtils.createIcon(IconUtils.SWAP, 15, "#E2E8F0"));
        syncBrowseToggle.setGraphic(IconUtils.createIcon(IconUtils.SYNC, 15, "#E2E8F0"));
        topSettingsBtn.setGraphic(IconUtils.createIcon(IconUtils.SETTINGS, 16, "#E2E8F0"));
        recycleBinSideBtn.setGraphic(IconUtils.createIcon(IconUtils.DELETE, 14, "#94A3B8"));
    }

    public void init(AppContext ctx) {
        this.ctx = ctx;
        this.filePreviewPane = new FilePreviewPane(
                new FilePreviewService(),
                previewContainer,
                previewControlsBox,
                (key, val) -> addDetailRow(detailRowIndex++, key, val)
        );
        loadFilePanes();
        refreshSidebar();
        bindStatusBar();
        setupGlobalShortcuts();

        boolean showDual = ctx.getAppConfig().isDualPaneVisible();
        dualPaneToggle.setSelected(showDual);
        applyDualPaneVisibility(showDual);
    }

    private void loadFilePanes() {
        try {
            FXMLLoader leftLoader = new FXMLLoader(getClass().getResource("/fxml/FilePane.fxml"));
            leftPaneNode = leftLoader.load();
            leftPane = leftLoader.getController();
            leftPane.init(ctx, "LEFT", this);

            FXMLLoader rightLoader = new FXMLLoader(getClass().getResource("/fxml/FilePane.fxml"));
            rightPaneNode = rightLoader.load();
            rightPane = rightLoader.getController();
            rightPane.init(ctx, "RIGHT", this);

            dualSplitPane.getItems().setAll(leftPaneNode, rightPaneNode);
            setActivePane(leftPane);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load FilePane.fxml", e);
        }
    }

    private void setActivePane(FilePaneController pane) {
        this.activePane = pane;
        if (leftPane != null) leftPane.setActiveVisual(pane == leftPane);
        if (rightPane != null) rightPane.setActiveVisual(pane == rightPane);
        if (pane != null && pane.getCurrentPath() != null) {
            topAddressField.setText(pane.getCurrentPath().toString());
            statusLocationLabel.setText(pane.getCurrentPath().toString());
        }
    }

    private FilePaneController getOtherPane(FilePaneController pane) {
        return pane == leftPane ? rightPane : leftPane;
    }

    private void bindStatusBar() {
        statusTaskLabel.textProperty().bind(ctx.getTaskManager().currentStatusTextProperty());
        statusProgressBar.progressProperty().bind(ctx.getTaskManager().currentProgressProperty());
        ctx.getTaskManager().getActiveTasks().addListener((ListChangeListener<com.filepilot.workers.TaskManager.RunningTaskHandle>) c ->
                cancelTaskBtn.setVisible(!ctx.getTaskManager().getActiveTasks().isEmpty()));
    }

    private void setupGlobalShortcuts() {
        mainRoot.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                newScene.addEventFilter(KeyEvent.KEY_PRESSED, this::handleGlobalKeyEvent);
            }
        });
    }

    private void handleGlobalKeyEvent(KeyEvent event) {
        if (ctx == null || activePane == null) return;
        // Do not hijack typing inside address/filter text fields except for explicit Ctrl shortcuts
        boolean inTextInput = event.getTarget() instanceof javafx.scene.control.TextInputControl;
        ShortcutManager sm = ctx.getShortcutManager();

        if (sm.matches(ShortcutManager.Action.NEW_TAB, event)) {
            activePane.onNewTab();
            event.consume();
        } else if (sm.matches(ShortcutManager.Action.CLOSE_TAB, event)) {
            activePane.closeCurrentTab();
            event.consume();
        } else if (sm.matches(ShortcutManager.Action.REOPEN_CLOSED_TAB, event)) {
            activePane.onReopenClosedTab();
            event.consume();
        } else if (sm.matches(ShortcutManager.Action.SEARCH, event)) {
            onOpenSearch();
            event.consume();
        } else if (sm.matches(ShortcutManager.Action.REFRESH, event)) {
            activePane.onRefresh();
            event.consume();
        } else if (sm.matches(ShortcutManager.Action.BACK, event)) {
            activePane.onBack();
            event.consume();
        } else if (sm.matches(ShortcutManager.Action.FORWARD, event)) {
            activePane.onForward();
            event.consume();
        } else if (sm.matches(ShortcutManager.Action.NEW_FOLDER, event)) {
            activePane.createNewFolder();
            event.consume();
        } else if (!inTextInput) {
            if (sm.matches(ShortcutManager.Action.COPY, event)) {
                activePane.copySelectedToClipboard();
                event.consume();
            } else if (sm.matches(ShortcutManager.Action.CUT, event)) {
                activePane.cutSelectedToClipboard();
                event.consume();
            } else if (sm.matches(ShortcutManager.Action.PASTE, event)) {
                activePane.pasteFromClipboard();
                event.consume();
            } else if (sm.matches(ShortcutManager.Action.SELECT_ALL, event)) {
                activePane.selectAll();
                event.consume();
            } else if (sm.matches(ShortcutManager.Action.RENAME, event)) {
                activePane.renameSelected();
                event.consume();
            } else if (sm.matches(ShortcutManager.Action.DUPLICATE, event)) {
                activePane.duplicateSelected();
                event.consume();
            } else if (sm.matches(ShortcutManager.Action.DELETE_PERMANENT, event)) {
                activePane.deleteSelected(true);
                event.consume();
            } else if (sm.matches(ShortcutManager.Action.DELETE_RECYCLE, event)) {
                activePane.deleteSelected(false);
                event.consume();
            } else if (sm.matches(ShortcutManager.Action.SWITCH_PANE, event) && dualPaneToggle.isSelected()) {
                setActivePane(getOtherPane(activePane));
                event.consume();
            }
        }
    }

    public void refreshSidebar() {
        quickAccessBox.getChildren().clear();
        for (Map.Entry<String, Path> entry : ctx.getLocalLocationProvider().getKnownFolders().entrySet()) {
            Button btn = createSidebarButton(entry.getKey(), IconUtils.createIcon(
                    "Home".equals(entry.getKey()) ? IconUtils.HOME : IconUtils.FOLDER, 14, "#F59E0B"),
                    () -> navigateActivePane(entry.getValue()));
            quickAccessBox.getChildren().add(btn);
        }

        drivesBox.getChildren().clear();
        networkBox.getChildren().clear();
        List<DriveInfo> drives = ctx.getLocalLocationProvider().listRoots();
        for (DriveInfo d : drives) {
            String color = d.category() == DriveInfo.DriveCategory.EXTERNAL_DRIVE ? "#10B981" : "#38BDF8";
            Button btn = createSidebarButton(d.summaryText(), IconUtils.createIcon(
                    d.category() == DriveInfo.DriveCategory.NETWORK_DRIVE ? IconUtils.NETWORK : IconUtils.DRIVE, 14, color),
                    () -> navigateActivePane(d.rootPath()));
            if (d.category() == DriveInfo.DriveCategory.NETWORK_DRIVE) {
                networkBox.getChildren().add(btn);
            } else {
                drivesBox.getChildren().add(btn);
            }
        }

        for (String unc : ctx.getAppConfig().getPinnedNetworkLocations()) {
            Button btn = createSidebarButton(unc, IconUtils.createIcon(IconUtils.NETWORK, 14, "#A855F7"),
                    () -> navigateActivePane(Paths.get(unc)));
            networkBox.getChildren().add(btn);
        }

        favoritesBox.getChildren().clear();
        for (BookmarkItem bm : ctx.getBookmarkRepository().findAll()) {
            Button btn = createSidebarButton(bm.name(), IconUtils.createIcon(IconUtils.STAR, 14, "#FBBF24"),
                    () -> navigateActivePane(Paths.get(bm.path())));
            favoritesBox.getChildren().add(btn);
        }

        recentBox.getChildren().clear();
        for (RecentLocation rl : ctx.getRecentLocationRepository().findRecent(8)) {
            Path p = PathSecurityUtils.parsePathSafe(rl.path());
            if (p != null) {
                String label = p.getFileName() != null ? p.getFileName().toString() : p.toString();
                Button btn = createSidebarButton(label, IconUtils.createIcon(IconUtils.FOLDER, 14, "#94A3B8"),
                        () -> navigateActivePane(p));
                recentBox.getChildren().add(btn);
            }
        }
    }

    private Button createSidebarButton(String text, Node icon, Runnable action) {
        Button btn = new Button(text);
        btn.setGraphic(icon);
        btn.getStyleClass().add("sidebar-item");
        btn.setMaxWidth(Double.MAX_VALUE);
        btn.setOnAction(e -> action.run());
        return btn;
    }

    private void navigateActivePane(Path path) {
        if (activePane != null) {
            activePane.navigateTo(path);
        }
    }

    // --- PaneListener Implementation ---

    @Override
    public void onPaneFocused(FilePaneController pane) {
        setActivePane(pane);
        onSelectionChanged(pane, pane.getSelectedItems(), pane.getTotalItemCount());
    }

    @Override
    public void onDirectoryChanged(FilePaneController pane, Path oldPath, Path newPath) {
        if (pane == activePane && newPath != null) {
            topAddressField.setText(newPath.toString());
            statusLocationLabel.setText(newPath.toString());
        }
        refreshSidebar();

        if (syncBrowsing && oldPath != null && newPath != null) {
            FilePaneController other = getOtherPane(pane);
            if (other != null && other.getCurrentPath() != null) {
                Path otherCurrent = other.getCurrentPath();
                if (newPath.getParent() != null && newPath.getParent().equals(oldPath)) {
                    Path child = otherCurrent.resolve(newPath.getFileName());
                    if (Files.isDirectory(child)) {
                        other.navigateFromSync(child);
                    }
                } else if (oldPath.getParent() != null && oldPath.getParent().equals(newPath) && otherCurrent.getParent() != null) {
                    other.navigateFromSync(otherCurrent.getParent());
                }
            }
        }
    }

    @Override
    public void onSelectionChanged(FilePaneController pane, List<FileItem> selected, int totalCount) {
        if (pane != activePane) return;
        statusItemsLabel.setText(totalCount + " item" + (totalCount == 1 ? "" : "s"));

        long totalBytes = selected.stream().filter(i -> !i.isDirectory()).mapToLong(FileItem::getSizeBytes).sum();
        statusSelectedLabel.setText(selected.size() + " selected"
                + (totalBytes > 0 ? " (" + FormatUtils.formatSize(totalBytes) + ")" : ""));

        if (selected.isEmpty()) {
            updateDetailsPanel(null);
        } else {
            updateDetailsPanel(selected.get(0));
        }
    }

    @Override
    public void onRequestCopyToOtherPane(FilePaneController sourcePane, List<Path> items) {
        FilePaneController target = getOtherPane(sourcePane);
        if (target != null && target.getCurrentPath() != null) {
            target.executeTransfer(items, target.getCurrentPath(), false);
        }
    }

    @Override
    public void onRequestMoveToOtherPane(FilePaneController sourcePane, List<Path> items) {
        FilePaneController target = getOtherPane(sourcePane);
        if (target != null && target.getCurrentPath() != null) {
            target.executeTransfer(items, target.getCurrentPath(), true);
        }
    }

    @Override
    public void onRequestCopyStructureToOtherPane(FilePaneController sourcePane, Path folder) {
        FilePaneController target = getOtherPane(sourcePane);
        if (target != null && target.getCurrentPath() != null) {
            try {
                int created = ctx.getFileOperationsService().copyFolderStructure(folder, target.getCurrentPath());
                target.refreshCurrentDirectory();
                DialogHelper.showInfo(getWindow(), ctx.getAppConfig(), "Folder Structure Copied",
                        "Created " + created + " folder(s) in " + target.getCurrentPath());
            } catch (Exception e) {
                DialogHelper.showError(getWindow(), ctx.getAppConfig(), "Error", e.getMessage());
            }
        }
    }

    @Override
    public void onBookmarksChanged() {
        refreshSidebar();
    }

    @Override
    public void onRequestOpenArchiveManager(List<Path> paths) {
        Path cur = activePane != null ? activePane.getCurrentPath() : null;
        new ArchiveDialog(ctx, paths, cur, () -> {
            if (leftPane != null) leftPane.refreshCurrentDirectory();
            if (rightPane != null) rightPane.refreshCurrentDirectory();
        }).show(getWindow());
    }

    @Override
    public void onRequestExtractArchive(Path archivePath) {
        Path cur = activePane != null ? activePane.getCurrentPath() : null;
        new ArchiveDialog(ctx, List.of(archivePath), cur, () -> {
            if (leftPane != null) leftPane.refreshCurrentDirectory();
            if (rightPane != null) rightPane.refreshCurrentDirectory();
        }).show(getWindow());
    }

    @Override
    public void onRequestBatchRename(List<Path> paths) {
        new BatchRenameDialog(ctx, paths, () -> {
            if (activePane != null) activePane.refreshCurrentDirectory();
        }).show(getWindow());
    }

    @Override
    public void onRequestCompareFiles(List<Path> paths) {
        Path left = paths.size() > 0 ? paths.get(0) : null;
        Path right = paths.size() > 1 ? paths.get(1) : null;
        new ComparisonDialog(ctx, left, right).show(getWindow());
    }

    private void updateDetailsPanel(FileItem item) {
        detailsGrid.getChildren().clear();
        detailRowIndex = 0;

        if (item == null) {
            if (filePreviewPane != null) {
                filePreviewPane.showPreview(null, false, 16);
            }
            return;
        }

        addDetailRow(detailRowIndex++, "Name:", item.getName());
        addDetailRow(detailRowIndex++, "Type:", item.getTypeDescription());
        addDetailRow(detailRowIndex++, "Size:", item.isDirectory() ? "Folder" : FormatUtils.formatSize(item.getSizeBytes()));
        addDetailRow(detailRowIndex++, "Location:", item.getPath().getParent() != null ? item.getPath().getParent().toString() : "");
        addDetailRow(detailRowIndex++, "Modified:", item.getFormattedModifiedTime());
        addDetailRow(detailRowIndex++, "Created:", item.getFormattedCreatedTime());

        if (filePreviewPane != null) {
            filePreviewPane.showPreview(
                    item,
                    ctx.getAppConfig().isPreviewEnabled(),
                    ctx.getAppConfig().getMaxPreviewSizeMb()
            );
        }
    }

    private void addDetailRow(int row, String key, String val) {
        Label k = new Label(key);
        k.getStyleClass().add("muted-label");
        Label v = new Label(val == null ? "" : val);
        v.setWrapText(true);
        detailsGrid.add(k, 0, row);
        detailsGrid.add(v, 1, row);
    }

    // --- Toolbar Actions ---

    @FXML private void onTopBack() { if (activePane != null) activePane.onBack(); }
    @FXML private void onTopForward() { if (activePane != null) activePane.onForward(); }
    @FXML private void onTopUp() { if (activePane != null) activePane.onUp(); }
    @FXML private void onTopRefresh() { if (activePane != null) activePane.onRefresh(); }
    @FXML private void onTopAddressEnter() {
        Path p = PathSecurityUtils.parsePathSafe(topAddressField.getText());
        if (p != null && activePane != null) activePane.navigateTo(p);
    }
    @FXML private void onTopNewFolder() { if (activePane != null) activePane.createNewFolder(); }
    @FXML private void onTopCopy() { if (activePane != null) activePane.copySelectedToClipboard(); }
    @FXML private void onTopCut() { if (activePane != null) activePane.cutSelectedToClipboard(); }
    @FXML private void onTopPaste() { if (activePane != null) activePane.pasteFromClipboard(); }
    @FXML private void onTopRename() { if (activePane != null) activePane.renameSelected(); }
    @FXML private void onTopDelete() { if (activePane != null) activePane.deleteSelected(false); }

    @FXML
    private void onToggleDualPane() {
        boolean show = dualPaneToggle.isSelected();
        ctx.getAppConfig().setDualPaneVisible(show);
        applyDualPaneVisibility(show);
    }

    private void applyDualPaneVisibility(boolean showDual) {
        if (showDual) {
            if (panesSwapped) {
                dualSplitPane.getItems().setAll(rightPaneNode, leftPaneNode);
            } else {
                dualSplitPane.getItems().setAll(leftPaneNode, rightPaneNode);
            }
            dualSplitPane.setDividerPositions(0.5);
        } else {
            dualSplitPane.getItems().setAll(leftPaneNode);
            setActivePane(leftPane);
        }
    }

    @FXML
    private void onSwapPanes() {
        if (!dualPaneToggle.isSelected()) return;
        panesSwapped = !panesSwapped;
        if (panesSwapped) {
            dualSplitPane.getItems().setAll(rightPaneNode, leftPaneNode);
        } else {
            dualSplitPane.getItems().setAll(leftPaneNode, rightPaneNode);
        }
        dualSplitPane.setDividerPositions(0.5);
    }

    @FXML
    private void onToggleSyncBrowsing() {
        syncBrowsing = syncBrowseToggle.isSelected();
    }

    @FXML
    private void onCopyToOtherPane() {
        if (activePane != null && !activePane.getSelectedPaths().isEmpty()) {
            onRequestCopyToOtherPane(activePane, activePane.getSelectedPaths());
        }
    }

    @FXML
    private void onMoveToOtherPane() {
        if (activePane != null && !activePane.getSelectedPaths().isEmpty()) {
            onRequestMoveToOtherPane(activePane, activePane.getSelectedPaths());
        }
    }

    @FXML
    private void onToggleDetailsPanel() {
        boolean visible = !rightDetailsPanel.isVisible();
        rightDetailsPanel.setVisible(visible);
        rightDetailsPanel.setManaged(visible);
    }

    @FXML
    private void onCancelActiveTask() {
        ctx.getTaskManager().cancelLatest();
    }

    @FXML
    private void onAddNetworkShare() {
        DialogHelper.promptText(getWindow(), ctx.getAppConfig(), "Add Network Location",
                "Enter UNC path or mapped network path (e.g. \\\\server\\share):", "\\\\")
                .ifPresent(unc -> {
                    ctx.getAppConfig().addNetworkLocation(unc);
                    refreshSidebar();
                    Path p = PathSecurityUtils.parsePathSafe(unc);
                    if (p != null && Files.isDirectory(p)) {
                        navigateActivePane(p);
                    }
                });
    }

    @FXML
    private void onOpenSettings() {
        new SettingsDialog(ctx, () -> {
            ThemeManager.applyTheme(mainRoot.getScene(), ctx.getAppConfig());
            if (leftPane != null) leftPane.refreshCurrentDirectory();
            if (rightPane != null) rightPane.refreshCurrentDirectory();
            refreshSidebar();
        }).show(getWindow());
    }

    @FXML
    private void onShowOperationLogs() {
        Stage stage = new Stage();
        stage.initOwner(getWindow());
        stage.initModality(Modality.APPLICATION_MODAL);
        stage.setTitle("Operation Activity Log");

        TableView<OperationLogEntry> table = new TableView<>();
        TableColumn<OperationLogEntry, String> timeCol = new TableColumn<>("Time");
        timeCol.setPrefWidth(150);
        timeCol.setCellValueFactory(c -> new SimpleStringProperty(FormatUtils.formatTimestampWithSeconds(c.getValue().createdAt())));

        TableColumn<OperationLogEntry, String> typeCol = new TableColumn<>("Operation");
        typeCol.setPrefWidth(120);
        typeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().operationType()));

        TableColumn<OperationLogEntry, String> srcCol = new TableColumn<>("Source");
        srcCol.setPrefWidth(220);
        srcCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().sourcePath() != null ? c.getValue().sourcePath() : ""));

        TableColumn<OperationLogEntry, String> dstCol = new TableColumn<>("Target");
        dstCol.setPrefWidth(220);
        dstCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().targetPath() != null ? c.getValue().targetPath() : ""));

        TableColumn<OperationLogEntry, String> statusCol = new TableColumn<>("Status");
        statusCol.setPrefWidth(90);
        statusCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status()));

        table.getColumns().addAll(timeCol, typeCol, srcCol, dstCol, statusCol);
        table.getItems().setAll(ctx.getOperationHistoryRepository().findRecent(200));

        VBox box = new VBox(10, table);
        box.setPadding(new Insets(12));
        box.getStyleClass().add("app-root");
        VBox.setVgrow(table, Priority.ALWAYS);

        Scene scene = new Scene(box, 860, 480);
        ThemeManager.applyTheme(scene, ctx.getAppConfig());
        stage.setScene(scene);
        stage.show();
    }

    @FXML
    public void onOpenRecycleBin() {
        Stage stage = new Stage();
        stage.initOwner(getWindow());
        stage.initModality(Modality.APPLICATION_MODAL);
        stage.setTitle("Windows Recycle Bin Manager");

        TableView<RecycleBinService.RecycleBinItem> table = new TableView<>();
        TableColumn<RecycleBinService.RecycleBinItem, String> nameCol = new TableColumn<>("Name");
        nameCol.setPrefWidth(200);
        nameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().name()));
        TableColumn<RecycleBinService.RecycleBinItem, String> origCol = new TableColumn<>("Original Location");
        origCol.setPrefWidth(250);
        origCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().originalLocation()));
        TableColumn<RecycleBinService.RecycleBinItem, String> delCol = new TableColumn<>("Deleted Date");
        delCol.setPrefWidth(140);
        delCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().deletedDate()));
        TableColumn<RecycleBinService.RecycleBinItem, String> sizeCol = new TableColumn<>("Size");
        sizeCol.setPrefWidth(90);
        sizeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().sizeText()));
        table.getColumns().addAll(nameCol, origCol, delCol, sizeCol);

        Runnable reload = () -> {
            List<RecycleBinService.RecycleBinItem> items = ctx.getRecycleBinService().listRecycleBinItems();
            table.getItems().setAll(items);
        };
        reload.run();

        Button restoreBtn = new Button("Restore Selected");
        restoreBtn.getStyleClass().add("primary-btn");
        restoreBtn.setOnAction(e -> {
            var sel = table.getSelectionModel().getSelectedItem();
            if (sel != null) {
                boolean ok = ctx.getRecycleBinService().restoreItem(sel.fullPath());
                if (!ok) {
                    DialogHelper.showInfo(stage, ctx.getAppConfig(), "Restore", "Could not restore automatically; you can restore from Windows Recycle Bin.");
                }
                reload.run();
                if (activePane != null) activePane.refreshCurrentDirectory();
            }
        });

        Button openSysBtn = new Button("Open in Windows Explorer");
        openSysBtn.getStyleClass().add("toolbar-btn");
        openSysBtn.setOnAction(e -> ctx.getRecycleBinService().openWindowsRecycleBin());

        Button emptyBtn = new Button("Empty Recycle Bin");
        emptyBtn.getStyleClass().add("danger-btn");
        emptyBtn.setOnAction(e -> {
            if (DialogHelper.confirm(stage, ctx.getAppConfig(), "Empty Recycle Bin",
                    "Permanently delete all items in the Windows Recycle Bin?",
                    "This action cannot be undone.")) {
                ctx.getRecycleBinService().emptyRecycleBin();
                reload.run();
            }
        });

        Button refreshBtn = new Button("Refresh");
        refreshBtn.getStyleClass().add("toolbar-btn");
        refreshBtn.setOnAction(e -> reload.run());

        VBox root = new VBox(10, new HBox(8, refreshBtn, restoreBtn, openSysBtn, emptyBtn), table);
        root.setPadding(new Insets(12));
        root.getStyleClass().add("app-root");
        VBox.setVgrow(table, Priority.ALWAYS);

        Scene scene = new Scene(root, 760, 480);
        ThemeManager.applyTheme(scene, ctx.getAppConfig());
        stage.setScene(scene);
        stage.show();
    }

    // --- Phase 2-4 Tool Entry Points ---
    @FXML
    public void onOpenSearch() {
        Path cur = activePane != null ? activePane.getCurrentPath() : null;
        new SearchDialog(ctx, cur, dir -> {
            if (activePane != null && dir != null) activePane.navigateTo(dir);
        }).show(getWindow());
    }

    @FXML
    public void onOpenBatchRename() {
        List<Path> sel = activePane != null ? activePane.getSelectedPaths() : List.of();
        if (sel.isEmpty()) {
            DialogHelper.showInfo(getWindow(), ctx.getAppConfig(), "Batch File Renaming",
                    "Select one or more files in the active pane first.");
            return;
        }
        onRequestBatchRename(sel);
    }

    @FXML
    public void onOpenDuplicateFinder() {
        Path cur = activePane != null ? activePane.getCurrentPath() : null;
        new DuplicateFinderDialog(ctx, cur, dir -> {
            if (activePane != null && dir != null) activePane.navigateTo(dir);
        }).show(getWindow());
    }

    @FXML
    public void onOpenStorageAnalyzer() {
        Path cur = activePane != null ? activePane.getCurrentPath() : null;
        new StorageAnalyzerDialog(ctx, cur, dir -> {
            if (activePane != null && dir != null) activePane.navigateTo(dir);
        }).show(getWindow());
    }

    @FXML
    public void onOpenArchiveManager() {
        List<Path> sel = activePane != null ? activePane.getSelectedPaths() : List.of();
        onRequestOpenArchiveManager(sel);
    }

    @FXML
    public void onOpenComparisonTool() {
        List<Path> sel = activePane != null ? activePane.getSelectedPaths() : List.of();
        if (sel.size() == 2) {
            new ComparisonDialog(ctx, sel.get(0), sel.get(1)).show(getWindow());
        } else {
            Path left = leftPane != null ? leftPane.getCurrentPath() : null;
            Path right = rightPane != null ? rightPane.getCurrentPath() : null;
            new ComparisonDialog(ctx, left, right).show(getWindow());
        }
    }

    @FXML
    public void onComparePanes() {
        Path left = leftPane != null ? leftPane.getCurrentPath() : null;
        Path right = rightPane != null ? rightPane.getCurrentPath() : null;
        new ComparisonDialog(ctx, left, right).show(getWindow());
    }

    @FXML
    public void onOpenAutomationManager() {
        new AutomationDialog(ctx, ctx.getAutomationEngineService(), () -> {
            if (leftPane != null) leftPane.refreshCurrentDirectory();
            if (rightPane != null) rightPane.refreshCurrentDirectory();
        }).show(getWindow());
    }
    @FXML
    public void onOpenSecurityVault() {
        List<Path> sel = activePane != null ? activePane.getSelectedPaths() : List.of();
        new VaultDialog(ctx, sel, () -> {
            if (activePane != null) activePane.refreshCurrentDirectory();
        }).show(getWindow());
    }

    @FXML
    public void onOpenNetworkCloudDialog() {
        new NetworkCloudDialog(ctx, dir -> {
            if (activePane != null && dir != null) activePane.navigateTo(dir);
        }, this::refreshSidebar).show(getWindow());
    }

    @FXML
    public void onOpenUtilitiesSuite() {
        List<Path> sel = activePane != null ? activePane.getSelectedPaths() : List.of();
        Path initial = !sel.isEmpty() ? sel.get(0) : null;
        new UtilitiesDialog(ctx, initial, () -> {
            if (activePane != null) activePane.refreshCurrentDirectory();
        }).show(getWindow());
    }

    public void shutdown() {
        if (filePreviewPane != null) filePreviewPane.disposeMedia();
        if (leftPane != null) leftPane.persistTabs();
        if (rightPane != null) rightPane.persistTabs();
    }

    private Window getWindow() {
        return mainRoot.getScene() != null ? mainRoot.getScene().getWindow() : null;
    }
}
