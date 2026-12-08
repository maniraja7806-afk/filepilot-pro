package com.filepilot.controllers;

import com.filepilot.config.AppContext;
import com.filepilot.config.ThemeManager;
import com.filepilot.models.DriveInfo;
import com.filepilot.models.FileItem;
import com.filepilot.services.storage.StorageAnalyzerService;
import com.filepilot.utilities.FormatUtils;
import com.filepilot.utilities.IconUtils;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableRow;
import javafx.scene.control.TreeTableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.stage.DirectoryChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Interactive disk usage analyzer with Treemap, PieChart, BarChart, Folder Hierarchy,
 * Extension stats, Largest files/folders, Empty folders, and Old/Recent file views.
 */
public class StorageAnalyzerDialog {

    private final AppContext ctx;
    private final Path initialPath;
    private final Consumer<Path> onNavigate;
    private final StorageAnalyzerService analyzer = new StorageAnalyzerService();

    private StorageAnalyzerService.StorageAnalysisReport lastReport;
    private StorageAnalyzerService.FolderNode currentTreemapRoot;

    public StorageAnalyzerDialog(AppContext ctx, Path initialPath, Consumer<Path> onNavigate) {
        this.ctx = ctx;
        this.initialPath = initialPath;
        this.onNavigate = onNavigate;
    }

    public void show(Window owner) {
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.NONE);
        stage.setTitle("FilePilot Pro — Storage Usage Analyzer");

        TextField targetField = new TextField(initialPath != null ? initialPath.toString() : System.getProperty("user.home"));
        HBox.setHgrow(targetField, Priority.ALWAYS);

        Button browseBtn = new Button("Folder...");
        browseBtn.getStyleClass().add("toolbar-btn");
        browseBtn.setOnAction(e -> {
            DirectoryChooser dc = new DirectoryChooser();
            File f = dc.showDialog(stage);
            if (f != null) targetField.setText(f.getAbsolutePath());
        });

        ComboBox<DriveInfo> driveCombo = new ComboBox<>(FXCollections.observableArrayList(ctx.getLocalLocationProvider().listRoots()));
        driveCombo.setPromptText("Or pick drive...");
        driveCombo.valueProperty().addListener((o, a, b) -> {
            if (b != null) targetField.setText(b.rootPath().toString());
        });

        Button analyzeBtn = new Button("Analyze");
        analyzeBtn.getStyleClass().add("primary-btn");
        Button cancelBtn = new Button("Cancel");
        cancelBtn.getStyleClass().add("danger-btn");
        cancelBtn.setDisable(true);

        Label summaryLbl = new Label("Choose a folder or drive and click Analyze.");

        // --- TAB 1: Interactive Treemap ---
        Pane treemapPane = new Pane();
        treemapPane.setMinHeight(380);
        Button treemapUpBtn = new Button("↑ Parent Folder");
        treemapUpBtn.getStyleClass().add("toolbar-btn");
        Label treemapPathLbl = new Label("");
        VBox treemapBox = new VBox(8, new HBox(8, treemapUpBtn, treemapPathLbl), treemapPane);
        VBox.setVgrow(treemapPane, Priority.ALWAYS);
        treemapBox.setPadding(new Insets(10));

        // --- TAB 2: Charts (Pie + Bar) ---
        PieChart pieChart = new PieChart();
        pieChart.setTitle("Storage by File Category (click slice to inspect)");
        CategoryAxis xAxis = new CategoryAxis();
        NumberAxis yAxis = new NumberAxis();
        yAxis.setLabel("Size (MB)");
        BarChart<String, Number> barChart = new BarChart<>(xAxis, yAxis);
        barChart.setTitle("Largest Subfolders (click bar to navigate)");
        barChart.setLegendVisible(false);
        HBox chartsBox = new HBox(12, pieChart, barChart);
        HBox.setHgrow(pieChart, Priority.ALWAYS);
        HBox.setHgrow(barChart, Priority.ALWAYS);
        chartsBox.setPadding(new Insets(10));

        // --- TAB 3: Folder Hierarchy ---
        TreeTableView<StorageAnalyzerService.FolderNode> treeTable = new TreeTableView<>();
        TreeTableColumn<StorageAnalyzerService.FolderNode, String> ttName = new TreeTableColumn<>("Folder");
        ttName.setPrefWidth(360);
        ttName.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getValue().getName()));
        TreeTableColumn<StorageAnalyzerService.FolderNode, String> ttSize = new TreeTableColumn<>("Total Size");
        ttSize.setPrefWidth(120);
        ttSize.setCellValueFactory(c -> new SimpleStringProperty(FormatUtils.formatSize(c.getValue().getValue().getTotalBytes())));
        TreeTableColumn<StorageAnalyzerService.FolderNode, String> ttFiles = new TreeTableColumn<>("Files");
        ttFiles.setPrefWidth(90);
        ttFiles.setCellValueFactory(c -> new SimpleStringProperty(Long.toString(c.getValue().getValue().getFileCount())));
        TreeTableColumn<StorageAnalyzerService.FolderNode, String> ttFolders = new TreeTableColumn<>("Subfolders");
        ttFolders.setPrefWidth(90);
        ttFolders.setCellValueFactory(c -> new SimpleStringProperty(Long.toString(c.getValue().getValue().getFolderCount())));
        treeTable.getColumns().addAll(ttName, ttSize, ttFiles, ttFolders);
        treeTable.setRowFactory(tv -> {
            TreeTableRow<StorageAnalyzerService.FolderNode> row = new TreeTableRow<>();
            row.setOnMouseClicked(e -> {
                if (!row.isEmpty() && e.getClickCount() == 2 && onNavigate != null) {
                    onNavigate.accept(row.getItem().getPath());
                }
            });
            return row;
        });

        // --- TAB 4: Largest Files ---
        TableView<FileItem> largestFilesTable = buildFileItemTable();

        // --- TAB 5: Extensions ---
        TableView<StorageAnalyzerService.ExtensionStat> extTable = new TableView<>();
        TableColumn<StorageAnalyzerService.ExtensionStat, String> extNameCol = new TableColumn<>("Extension");
        extNameCol.setPrefWidth(140);
        extNameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().extension()));
        TableColumn<StorageAnalyzerService.ExtensionStat, String> extCountCol = new TableColumn<>("Files");
        extCountCol.setPrefWidth(100);
        extCountCol.setCellValueFactory(c -> new SimpleStringProperty(Long.toString(c.getValue().fileCount())));
        TableColumn<StorageAnalyzerService.ExtensionStat, String> extBytesCol = new TableColumn<>("Total Size");
        extBytesCol.setPrefWidth(140);
        extBytesCol.setCellValueFactory(c -> new SimpleStringProperty(FormatUtils.formatSize(c.getValue().totalBytes())));
        extTable.getColumns().addAll(extNameCol, extCountCol, extBytesCol);

        // --- TAB 6: Empty, Old & Recent ---
        TableView<String> emptyFoldersTable = new TableView<>();
        TableColumn<String, String> empCol = new TableColumn<>("Empty Folder Path (double-click to open)");
        empCol.setPrefWidth(720);
        empCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue()));
        emptyFoldersTable.getColumns().add(empCol);
        emptyFoldersTable.setRowFactory(tv -> {
            TableRow<String> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (!row.isEmpty() && e.getClickCount() == 2 && onNavigate != null) {
                    onNavigate.accept(Paths.get(row.getItem()));
                }
            });
            return row;
        });

        TableView<FileItem> oldFilesTable = buildFileItemTable();
        TableView<FileItem> recentFilesTable = buildFileItemTable();

        TabPane cleanupTabs = new TabPane(
                new Tab("Empty Folders", emptyFoldersTable),
                new Tab("Old Files (>180 days)", oldFilesTable),
                new Tab("Recently Modified (<=7 days)", recentFilesTable)
        );
        cleanupTabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        TabPane mainTabs = new TabPane(
                new Tab("Treemap", treemapBox),
                new Tab("Charts & Distribution", chartsBox),
                new Tab("Folder Hierarchy", treeTable),
                new Tab("Largest Files", largestFilesTable),
                new Tab("Extension Stats", extTable),
                new Tab("Cleanup Insights", cleanupTabs)
        );
        mainTabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox.setVgrow(mainTabs, Priority.ALWAYS);

        Runnable renderTreemap = () -> drawTreemap(treemapPane, currentTreemapRoot, treemapPathLbl, node -> {
            if (node.getChildren().isEmpty()) {
                if (onNavigate != null) onNavigate.accept(node.getPath());
            } else {
                currentTreemapRoot = node;
                drawTreemap(treemapPane, currentTreemapRoot, treemapPathLbl, null);
                if (onNavigate != null) onNavigate.accept(node.getPath());
            }
        });

        treemapPane.widthProperty().addListener((o, a, b) -> {
            if (currentTreemapRoot != null) drawTreemap(treemapPane, currentTreemapRoot, treemapPathLbl, node -> {
                currentTreemapRoot = node;
                if (onNavigate != null) onNavigate.accept(node.getPath());
            });
        });
        treemapPane.heightProperty().addListener((o, a, b) -> {
            if (currentTreemapRoot != null) drawTreemap(treemapPane, currentTreemapRoot, treemapPathLbl, node -> {
                currentTreemapRoot = node;
                if (onNavigate != null) onNavigate.accept(node.getPath());
            });
        });

        treemapUpBtn.setOnAction(e -> {
            if (lastReport != null && currentTreemapRoot != null && currentTreemapRoot.getPath().getParent() != null) {
                Path parent = currentTreemapRoot.getPath().getParent();
                StorageAnalyzerService.FolderNode found = findNode(lastReport.rootNode(), parent);
                if (found != null) {
                    currentTreemapRoot = found;
                    renderTreemap.run();
                }
            }
        });

        final AtomicBoolean[] cancelFlag = {new AtomicBoolean(false)};
        analyzeBtn.setOnAction(e -> {
            if (targetField.getText().isBlank()) return;
            Path root = Paths.get(targetField.getText().trim());
            cancelFlag[0] = new AtomicBoolean(false);
            analyzeBtn.setDisable(true);
            cancelBtn.setDisable(false);
            summaryLbl.setText("Analyzing " + root + "...");

            Thread t = new Thread(() -> {
                try {
                    StorageAnalyzerService.StorageAnalysisReport rep = analyzer.analyze(
                            root, cancelFlag[0],
                            msg -> Platform.runLater(() -> summaryLbl.setText(msg)));
                    Platform.runLater(() -> {
                        lastReport = rep;
                        currentTreemapRoot = rep.rootNode();
                        analyzeBtn.setDisable(false);
                        cancelBtn.setDisable(true);
                        summaryLbl.setText(String.format("Analyzed: %s | Volume Used: %.1f%% | Available: %s",
                                FormatUtils.formatSize(rep.totalAnalyzedBytes()),
                                rep.volumeUsagePercent(),
                                FormatUtils.formatSize(rep.volumeUsableBytes())));

                        // Populate TreeTable
                        treeTable.setRoot(buildTreeItem(rep.rootNode(), 3));

                        // Populate Tables
                        largestFilesTable.setItems(FXCollections.observableArrayList(rep.largestFiles()));
                        extTable.setItems(FXCollections.observableArrayList(rep.extensionStats()));
                        emptyFoldersTable.setItems(FXCollections.observableArrayList(
                                rep.emptyFolders().stream().map(Path::toString).toList()));
                        oldFilesTable.setItems(FXCollections.observableArrayList(rep.oldFiles()));
                        recentFilesTable.setItems(FXCollections.observableArrayList(rep.recentFiles()));

                        // Populate PieChart
                        pieChart.getData().clear();
                        for (Map.Entry<String, Long> entry : rep.categoryDistribution().entrySet()) {
                            if (entry.getValue() <= 0) continue;
                            PieChart.Data slice = new PieChart.Data(
                                    entry.getKey() + " (" + FormatUtils.formatSize(entry.getValue()) + ")",
                                    entry.getValue());
                            pieChart.getData().add(slice);
                            slice.getNode().setOnMouseClicked(ev -> {
                                mainTabs.getSelectionModel().select(4);
                            });
                        }

                        // Populate BarChart
                        barChart.getData().clear();
                        XYChart.Series<String, Number> series = new XYChart.Series<>();
                        rep.largestFolders().stream().limit(12).forEach(fn -> {
                            double mb = fn.getTotalBytes() / (1024.0 * 1024.0);
                            XYChart.Data<String, Number> d = new XYChart.Data<>(fn.getName(), mb);
                            series.getData().add(d);
                        });
                        barChart.getData().add(series);
                        for (int idx = 0; idx < series.getData().size(); idx++) {
                            var data = series.getData().get(idx);
                            var folder = rep.largestFolders().get(idx);
                            if (data.getNode() != null) {
                                data.getNode().setOnMouseClicked(ev -> {
                                    if (onNavigate != null) onNavigate.accept(folder.getPath());
                                });
                                Tooltip.install(data.getNode(), new Tooltip(folder.getPath() + "\n" + FormatUtils.formatSize(folder.getTotalBytes())));
                            }
                        }

                        renderTreemap.run();
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> {
                        analyzeBtn.setDisable(false);
                        cancelBtn.setDisable(true);
                        summaryLbl.setText("Stopped: " + ex.getMessage());
                    });
                }
            }, "storage-analyzer");
            t.setDaemon(true);
            t.start();
        });

        cancelBtn.setOnAction(e -> cancelFlag[0].set(true));
        stage.setOnCloseRequest(e -> cancelFlag[0].set(true));

        VBox root = new VBox(10,
                new HBox(8, targetField, browseBtn, driveCombo, analyzeBtn, cancelBtn),
                summaryLbl,
                mainTabs);
        root.setPadding(new Insets(14));
        root.getStyleClass().add("app-root");

        Scene scene = new Scene(root, 1060, 680);
        ThemeManager.applyTheme(scene, ctx.getAppConfig());
        stage.setScene(scene);
        stage.show();
    }

    private TableView<FileItem> buildFileItemTable() {
        TableView<FileItem> table = new TableView<>();
        TableColumn<FileItem, String> nameCol = new TableColumn<>("Name");
        nameCol.setPrefWidth(210);
        nameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getName()));
        TableColumn<FileItem, String> pathCol = new TableColumn<>("Path");
        pathCol.setPrefWidth(360);
        pathCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getPath().toString()));
        TableColumn<FileItem, String> sizeCol = new TableColumn<>("Size");
        sizeCol.setPrefWidth(100);
        sizeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getFormattedSize()));
        TableColumn<FileItem, String> modCol = new TableColumn<>("Modified");
        modCol.setPrefWidth(135);
        modCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getFormattedModifiedTime()));
        table.getColumns().addAll(nameCol, pathCol, sizeCol, modCol);
        table.setRowFactory(tv -> {
            TableRow<FileItem> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (!row.isEmpty() && e.getClickCount() == 2 && onNavigate != null) {
                    onNavigate.accept(row.getItem().getPath().getParent());
                }
            });
            return row;
        });
        return table;
    }

    private TreeItem<StorageAnalyzerService.FolderNode> buildTreeItem(StorageAnalyzerService.FolderNode node, int maxDepth) {
        TreeItem<StorageAnalyzerService.FolderNode> item = new TreeItem<>(node);
        item.setExpanded(maxDepth >= 3);
        if (maxDepth > 0) {
            for (StorageAnalyzerService.FolderNode child : node.getChildren()) {
                item.getChildren().add(buildTreeItem(child, maxDepth - 1));
            }
        }
        return item;
    }

    private StorageAnalyzerService.FolderNode findNode(StorageAnalyzerService.FolderNode cur, Path target) {
        if (cur.getPath().equals(target)) return cur;
        for (StorageAnalyzerService.FolderNode ch : cur.getChildren()) {
            StorageAnalyzerService.FolderNode found = findNode(ch, target);
            if (found != null) return found;
        }
        return null;
    }

    private void drawTreemap(Pane pane,
                             StorageAnalyzerService.FolderNode root,
                             Label pathLabel,
                             Consumer<StorageAnalyzerService.FolderNode> onBlockClick) {
        pane.getChildren().clear();
        if (root == null) return;
        pathLabel.setText(root.getPath().toString() + "  (" + FormatUtils.formatSize(root.getTotalBytes()) + ")");
        double w = Math.max(400, pane.getWidth());
        double h = Math.max(300, pane.getHeight());
        List<StorageAnalyzerService.FolderNode> children = root.getChildren().stream()
                .filter(c -> c.getTotalBytes() > 0)
                .limit(24)
                .toList();
        if (children.isEmpty()) {
            Label lbl = new Label("No subfolders with measurable size inside " + root.getName());
            lbl.setLayoutX(20);
            lbl.setLayoutY(20);
            pane.getChildren().add(lbl);
            return;
        }
        layoutTreemapSlice(pane, children, 0, 0, w, h, true, 0, onBlockClick);
    }

    private void layoutTreemapSlice(Pane pane,
                                    List<StorageAnalyzerService.FolderNode> nodes,
                                    double x, double y, double w, double h,
                                    boolean horizontal, int colorOffset,
                                    Consumer<StorageAnalyzerService.FolderNode> onBlockClick) {
        long total = nodes.stream().mapToLong(StorageAnalyzerService.FolderNode::getTotalBytes).sum();
        if (total <= 0 || w < 4 || h < 4) return;

        Color[] palette = {
                Color.web("#2563EB"), Color.web("#0D9488"), Color.web("#7C3AED"),
                Color.web("#D97706"), Color.web("#DB2777"), Color.web("#0891B2"),
                Color.web("#4F46E5"), Color.web("#059669")
        };

        double offset = 0;
        for (int i = 0; i < nodes.size(); i++) {
            StorageAnalyzerService.FolderNode node = nodes.get(i);
            double ratio = (double) node.getTotalBytes() / total;
            double rx = horizontal ? x + offset : x;
            double ry = horizontal ? y : y + offset;
            double rw = horizontal ? w * ratio : w;
            double rh = horizontal ? h : h * ratio;
            offset += horizontal ? rw : rh;

            if (rw < 2 || rh < 2) continue;

            Rectangle rect = new Rectangle(Math.max(1, rw - 2), Math.max(1, rh - 2));
            rect.setFill(palette[(i + colorOffset) % palette.length].deriveColor(0, 1, 0.9, 0.85));
            rect.setStroke(Color.web("#0F172A"));
            rect.setArcWidth(6);
            rect.setArcHeight(6);

            StackPane cell = new StackPane(rect);
            cell.setLayoutX(rx + 1);
            cell.setLayoutY(ry + 1);
            cell.setPrefSize(Math.max(1, rw - 2), Math.max(1, rh - 2));

            if (rw > 65 && rh > 28) {
                Label lbl = new Label(node.getName() + "\n" + FormatUtils.formatSize(node.getTotalBytes()));
                lbl.setStyle("-fx-text-fill: white; -fx-font-size: 11px; -fx-font-weight: bold;");
                cell.getChildren().add(lbl);
            }
            Tooltip.install(cell, new Tooltip(node.getPath() + "\nSize: " + FormatUtils.formatSize(node.getTotalBytes()) + "\nClick to navigate"));
            cell.setOnMouseClicked(e -> {
                if (onBlockClick != null) {
                    onBlockClick.accept(node);
                } else if (onNavigate != null) {
                    onNavigate.accept(node.getPath());
                }
            });
            pane.getChildren().add(cell);
        }
    }
}
