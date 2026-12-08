package com.filepilot.controllers;

import com.filepilot.models.FileItem;
import com.filepilot.services.preview.FilePreviewService;
import com.filepilot.utilities.FormatUtils;
import com.filepilot.utilities.IconUtils;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Interactive right-panel file preview supporting images (zoom/rotate), syntax-styled text,
 * PDF page navigation, and audio/video playback without executing files.
 */
public class FilePreviewPane {

    private final FilePreviewService previewService;
    private final StackPane previewContainer;
    private final HBox controlsBox;
    private final BiConsumer<String, String> metadataCallback;

    private MediaPlayer activeMediaPlayer;
    private double imageZoom = 1.0;
    private double imageRotation = 0.0;
    private int currentPdfPage = 0;

    public FilePreviewPane(FilePreviewService previewService,
                           StackPane previewContainer,
                           HBox controlsBox,
                           BiConsumer<String, String> metadataCallback) {
        this.previewService = previewService;
        this.previewContainer = previewContainer;
        this.controlsBox = controlsBox;
        this.metadataCallback = metadataCallback;
    }

    public void disposeMedia() {
        if (activeMediaPlayer != null) {
            try {
                activeMediaPlayer.stop();
                activeMediaPlayer.dispose();
            } catch (Exception ignored) {
            }
            activeMediaPlayer = null;
        }
    }

    public void showPreview(FileItem item, boolean previewEnabled, int maxPreviewMb) {
        disposeMedia();
        previewContainer.getChildren().clear();
        controlsBox.getChildren().clear();
        imageZoom = 1.0;
        imageRotation = 0.0;
        currentPdfPage = 0;

        if (item == null) {
            previewContainer.getChildren().add(new Label("Select a file to preview"));
            return;
        }
        if (!previewEnabled) {
            previewContainer.getChildren().add(new Label("Preview disabled in Settings"));
            return;
        }
        if (item.isDirectory()) {
            previewContainer.getChildren().add(IconUtils.createIcon(IconUtils.FOLDER, 64, "#F59E0B"));
            return;
        }

        Path path = item.getPath();
        FilePreviewService.PreviewCategory cat = previewService.categorize(path);

        switch (cat) {
            case IMAGE -> showImagePreview(path);
            case TEXT -> showTextPreview(path, maxPreviewMb);
            case PDF -> showPdfPreview(path);
            case AUDIO -> showMediaPreview(path, true);
            case VIDEO -> showMediaPreview(path, false);
            case UNSUPPORTED -> previewContainer.getChildren().add(IconUtils.createFileIcon(false, item.getName(), 64));
        }

        // Load EXIF/media metadata asynchronously
        Thread mdThread = new Thread(() -> {
            Map<String, String> md = previewService.extractMetadata(path);
            if (!md.isEmpty()) {
                Platform.runLater(() -> md.forEach(metadataCallback));
            }
        }, "preview-metadata");
        mdThread.setDaemon(true);
        mdThread.start();
    }

    private void showImagePreview(Path path) {
        Image img = new Image(path.toUri().toString(), 600, 600, true, true, true);
        ImageView iv = new ImageView(img);
        iv.setPreserveRatio(true);
        iv.setFitWidth(260);
        iv.setFitHeight(220);

        ScrollPane sp = new ScrollPane(new StackPane(iv));
        sp.setFitToWidth(true);
        sp.setFitToHeight(true);
        previewContainer.getChildren().add(sp);

        Button zoomIn = new Button("+");
        zoomIn.getStyleClass().add("toolbar-btn");
        zoomIn.setOnAction(e -> {
            imageZoom = Math.min(4.0, imageZoom + 0.25);
            iv.setFitWidth(260 * imageZoom);
            iv.setFitHeight(220 * imageZoom);
        });

        Button zoomOut = new Button("-");
        zoomOut.getStyleClass().add("toolbar-btn");
        zoomOut.setOnAction(e -> {
            imageZoom = Math.max(0.25, imageZoom - 0.25);
            iv.setFitWidth(260 * imageZoom);
            iv.setFitHeight(220 * imageZoom);
        });

        Button rotLeft = new Button("↺ 90°");
        rotLeft.getStyleClass().add("toolbar-btn");
        rotLeft.setOnAction(e -> {
            imageRotation = (imageRotation - 90) % 360;
            iv.setRotate(imageRotation);
        });

        Button rotRight = new Button("↻ 90°");
        rotRight.getStyleClass().add("toolbar-btn");
        rotRight.setOnAction(e -> {
            imageRotation = (imageRotation + 90) % 360;
            iv.setRotate(imageRotation);
        });

        controlsBox.getChildren().addAll(zoomOut, zoomIn, rotLeft, rotRight);

        img.progressProperty().addListener((obs, o, n) -> {
            if (n.doubleValue() >= 1.0 && img.getWidth() > 0) {
                metadataCallback.accept("Dimensions:", (int) img.getWidth() + " × " + (int) img.getHeight() + " px");
            }
        });
    }

    private void showTextPreview(Path path, int maxPreviewMb) {
        try {
            int limit = Math.min(maxPreviewMb * 1024 * 1024, 128 * 1024);
            String content = previewService.readTextPreview(path, limit);
            String ext = FormatUtils.getExtension(path).toLowerCase(Locale.ROOT);
            TextFlow flow = buildHighlightedTextFlow(content, ext);
            flow.setPadding(new Insets(6));
            ScrollPane sp = new ScrollPane(flow);
            sp.setFitToWidth(true);
            previewContainer.getChildren().add(sp);
        } catch (Exception e) {
            previewContainer.getChildren().add(new Label("Cannot preview text: " + e.getMessage()));
        }
    }

    private TextFlow buildHighlightedTextFlow(String content, String ext) {
        TextFlow flow = new TextFlow();
        Font mono = Font.font("Consolas", 11.5);
        Pattern tokenPattern = switch (ext) {
            case "json" -> Pattern.compile("(\"[^\"]*\")|\\b(true|false|null)\\b|(-?\\d+(?:\\.\\d+)?)");
            case "xml", "html", "htm", "fxml" -> Pattern.compile("(</?[\\w:-]+|/?>)|([\\w:-]+=)|(\"[^\"]*\")");
            case "md" -> Pattern.compile("(?m)^(#{1,6}\\s.*$)|(`[^`]+`)");
            default -> Pattern.compile("\\b(public|private|protected|class|interface|record|import|package|return|if|else|for|while|def|function|const|let|var|SELECT|FROM|WHERE)\\b|(\"[^\"]*\")");
        };

        Matcher m = tokenPattern.matcher(content);
        int lastIdx = 0;
        // Cap styled tokens so large files render instantaneously
        int tokenCount = 0;
        while (m.find() && tokenCount < 1500) {
            if (m.start() > lastIdx) {
                Text plain = new Text(content.substring(lastIdx, m.start()));
                plain.setFont(mono);
                plain.setFill(Color.web("#CBD5E1"));
                flow.getChildren().add(plain);
            }
            Text tok = new Text(m.group());
            tok.setFont(mono);
            if (m.group().startsWith("\"") || m.group().startsWith("`")) {
                tok.setFill(Color.web("#34D399"));
            } else if (m.group().startsWith("#")) {
                tok.setFill(Color.web("#60A5FA"));
            } else if (m.group().startsWith("<")) {
                tok.setFill(Color.web("#F472B6"));
            } else if (m.group().matches("-?\\d+(?:\\.\\d+)?")) {
                tok.setFill(Color.web("#FBBF24"));
            } else {
                tok.setFill(Color.web("#38BDF8"));
            }
            flow.getChildren().add(tok);
            lastIdx = m.end();
            tokenCount++;
        }
        if (lastIdx < content.length()) {
            Text tail = new Text(content.substring(lastIdx));
            tail.setFont(mono);
            tail.setFill(Color.web("#CBD5E1"));
            flow.getChildren().add(tail);
        }
        return flow;
    }

    private void showPdfPreview(Path path) {
        ImageView iv = new ImageView();
        iv.setPreserveRatio(true);
        iv.setFitWidth(270);
        iv.setFitHeight(230);
        ScrollPane sp = new ScrollPane(new StackPane(iv));
        sp.setFitToWidth(true);
        sp.setFitToHeight(true);
        previewContainer.getChildren().add(sp);

        Button prevBtn = new Button("◀ Prev");
        prevBtn.getStyleClass().add("toolbar-btn");
        Label pageLbl = new Label("Page 1");
        Button nextBtn = new Button("Next ▶");
        nextBtn.getStyleClass().add("toolbar-btn");
        controlsBox.getChildren().addAll(prevBtn, pageLbl, nextBtn);

        Runnable loadPage = () -> {
            prevBtn.setDisable(true);
            nextBtn.setDisable(true);
            int targetPage = currentPdfPage;
            Thread t = new Thread(() -> {
                try {
                    FilePreviewService.PdfRenderResult res = previewService.renderPdfPage(path, targetPage);
                    Platform.runLater(() -> {
                        if (res.pageImage() != null) {
                            iv.setImage(res.pageImage());
                        }
                        pageLbl.setText("Page " + (targetPage + 1) + " / " + res.pageCount());
                        prevBtn.setDisable(targetPage <= 0);
                        nextBtn.setDisable(targetPage >= res.pageCount() - 1);
                        metadataCallback.accept("PDF Pages:", Integer.toString(res.pageCount()));
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> pageLbl.setText("PDF error"));
                }
            }, "pdf-preview");
            t.setDaemon(true);
            t.start();
        };

        prevBtn.setOnAction(e -> {
            if (currentPdfPage > 0) {
                currentPdfPage--;
                loadPage.run();
            }
        });
        nextBtn.setOnAction(e -> {
            currentPdfPage++;
            loadPage.run();
        });
        loadPage.run();
    }

    private void showMediaPreview(Path path, boolean audioOnly) {
        try {
            Media media = new Media(path.toUri().toString());
            MediaPlayer player = new MediaPlayer(media);
            this.activeMediaPlayer = player;

            if (audioOnly) {
                previewContainer.getChildren().add(IconUtils.createIcon(IconUtils.AUDIO, 64, "#EC4899"));
            } else {
                MediaView mv = new MediaView(player);
                mv.setFitWidth(270);
                mv.setFitHeight(220);
                mv.setPreserveRatio(true);
                previewContainer.getChildren().add(mv);
            }

            Button playBtn = new Button("▶ Play");
            playBtn.getStyleClass().add("primary-btn");
            Button stopBtn = new Button("■ Stop");
            stopBtn.getStyleClass().add("toolbar-btn");
            Slider slider = new Slider(0, 100, 0);
            slider.setPrefWidth(110);
            Label durLbl = new Label("00:00");
            durLbl.getStyleClass().add("muted-label");

            controlsBox.setAlignment(Pos.CENTER_LEFT);
            controlsBox.getChildren().addAll(playBtn, stopBtn, slider, durLbl);

            player.setOnReady(() -> {
                long ms = (long) media.getDuration().toMillis();
                durLbl.setText(FormatUtils.formatDurationMillis(ms));
                slider.setMax(Math.max(1.0, media.getDuration().toSeconds()));
                metadataCallback.accept("Duration:", FormatUtils.formatDurationMillis(ms));
            });

            player.currentTimeProperty().addListener((obs, o, n) -> {
                if (!slider.isValueChanging()) {
                    slider.setValue(n.toSeconds());
                }
            });
            slider.setOnMouseReleased(e -> player.seek(javafx.util.Duration.seconds(slider.getValue())));

            playBtn.setOnAction(e -> {
                if (player.getStatus() == MediaPlayer.Status.PLAYING) {
                    player.pause();
                    playBtn.setText("▶ Play");
                } else {
                    player.play();
                    playBtn.setText("❚❚ Pause");
                }
            });
            stopBtn.setOnAction(e -> {
                player.stop();
                playBtn.setText("▶ Play");
            });

            player.setOnError(() -> Platform.runLater(() -> {
                previewContainer.getChildren().setAll(new Label("Codec unsupported in built-in player"));
                controlsBox.getChildren().clear();
            }));
        } catch (Exception e) {
            previewContainer.getChildren().add(new Label("Cannot initialize media preview"));
        }
    }
}
