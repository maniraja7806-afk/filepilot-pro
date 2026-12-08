package com.filepilot.services.preview;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.Tag;
import com.filepilot.utilities.FormatUtils;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.image.Image;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Safe file preview backend supporting images, text/code/data, PDF rendering (via PDFBox),
 * media detection, and EXIF/image metadata extraction without executing previewed files.
 */
public class FilePreviewService {

    public enum PreviewCategory {
        IMAGE, TEXT, PDF, AUDIO, VIDEO, UNSUPPORTED
    }

    private static final Set<String> IMAGE_EXTS = Set.of("png", "jpg", "jpeg", "gif", "bmp", "webp");
    private static final Set<String> TEXT_EXTS = Set.of(
            "txt", "md", "json", "xml", "csv", "log", "ini", "cfg", "conf", "yaml", "yml",
            "java", "py", "js", "ts", "html", "htm", "css", "sql", "ps1", "bat", "sh", "fxml"
    );
    private static final Set<String> AUDIO_EXTS = Set.of("mp3", "wav", "aac", "m4a");
    private static final Set<String> VIDEO_EXTS = Set.of("mp4", "m4v", "mov");

    public PreviewCategory categorize(Path file) {
        if (file == null || Files.isDirectory(file)) {
            return PreviewCategory.UNSUPPORTED;
        }
        String ext = FormatUtils.getExtension(file).toLowerCase(Locale.ROOT);
        if (IMAGE_EXTS.contains(ext)) return PreviewCategory.IMAGE;
        if ("pdf".equals(ext)) return PreviewCategory.PDF;
        if (TEXT_EXTS.contains(ext)) return PreviewCategory.TEXT;
        if (AUDIO_EXTS.contains(ext)) return PreviewCategory.AUDIO;
        if (VIDEO_EXTS.contains(ext)) return PreviewCategory.VIDEO;
        return PreviewCategory.UNSUPPORTED;
    }

    public String readTextPreview(Path file, int maxBytes) throws IOException {
        byte[] all = Files.readAllBytes(file);
        int len = Math.min(all.length, maxBytes);
        String text = new String(all, 0, len, StandardCharsets.UTF_8);
        if (all.length > maxBytes) {
            text += "\n\n--- Preview truncated at " + FormatUtils.formatSize(maxBytes) + " ---";
        }
        return text;
    }

    public record PdfRenderResult(int pageCount, Image pageImage) {
    }

    public PdfRenderResult renderPdfPage(Path pdfPath, int pageIndex) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdfPath.toFile())) {
            int total = doc.getNumberOfPages();
            if (total == 0) {
                return new PdfRenderResult(0, null);
            }
            int safeIndex = Math.max(0, Math.min(pageIndex, total - 1));
            PDFRenderer renderer = new PDFRenderer(doc);
            BufferedImage bim = renderer.renderImageWithDPI(safeIndex, 120);
            Image fxImg = SwingFXUtils.toFXImage(bim, null);
            return new PdfRenderResult(total, fxImg);
        }
    }

    public Map<String, String> extractMetadata(Path file) {
        Map<String, String> map = new LinkedHashMap<>();
        try {
            Metadata md = ImageMetadataReader.readMetadata(file.toFile());
            int limit = 25;
            for (Directory dir : md.getDirectories()) {
                for (Tag tag : dir.getTags()) {
                    if (limit-- <= 0) return map;
                    String desc = tag.getDescription();
                    if (desc != null && !desc.isBlank() && desc.length() < 120) {
                        map.put(dir.getName() + " • " + tag.getTagName(), desc);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return map;
    }
}
