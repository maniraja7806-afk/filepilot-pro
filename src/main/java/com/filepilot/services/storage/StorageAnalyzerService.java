package com.filepilot.services.storage;

import com.filepilot.exceptions.OperationCancelledException;
import com.filepilot.models.FileItem;
import com.filepilot.utilities.FormatUtils;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Computes disk usage trees, largest files/folders, extension/type distributions,
 * empty folders, old files, and recently modified files with progress and cancellation.
 */
public class StorageAnalyzerService {

    public static class FolderNode {
        private final Path path;
        private final String name;
        private long totalBytes;
        private long fileCount;
        private long folderCount;
        private final List<FolderNode> children = new ArrayList<>();

        public FolderNode(Path path, String name) {
            this.path = path;
            this.name = name;
        }

        public Path getPath() { return path; }
        public String getName() { return name; }
        public long getTotalBytes() { return totalBytes; }
        public long getFileCount() { return fileCount; }
        public long getFolderCount() { return folderCount; }
        public List<FolderNode> getChildren() { return children; }
    }

    public record ExtensionStat(String extension, long fileCount, long totalBytes) {
    }

    public record StorageAnalysisReport(
            Path rootPath,
            FolderNode rootNode,
            long totalAnalyzedBytes,
            long volumeTotalBytes,
            long volumeUsableBytes,
            List<FileItem> largestFiles,
            List<FolderNode> largestFolders,
            List<ExtensionStat> extensionStats,
            Map<String, Long> categoryDistribution,
            List<Path> emptyFolders,
            List<FileItem> oldFiles,
            List<FileItem> recentFiles
    ) {
        public double volumeUsagePercent() {
            if (volumeTotalBytes <= 0) return 0.0;
            return ((double) (volumeTotalBytes - volumeUsableBytes) / volumeTotalBytes) * 100.0;
        }
    }

    public StorageAnalysisReport analyze(Path rootPath, AtomicBoolean cancelled, Consumer<String> statusCallback) {
        List<FileItem> allFiles = new ArrayList<>();
        List<FolderNode> allFolders = new ArrayList<>();
        List<Path> emptyFolders = new ArrayList<>();
        Map<String, long[]> extAcc = new LinkedHashMap<>(); // [count, bytes]
        Map<String, Long> catAcc = new LinkedHashMap<>();

        String rootName = rootPath.getFileName() != null ? rootPath.getFileName().toString() : rootPath.toString();
        FolderNode rootNode = scanFolder(rootPath, rootName, allFiles, allFolders, emptyFolders, extAcc, catAcc, cancelled, statusCallback);

        long volTotal = 0L;
        long volUsable = 0L;
        try {
            FileStore store = Files.getFileStore(rootPath);
            volTotal = store.getTotalSpace();
            volUsable = store.getUsableSpace();
        } catch (IOException ignored) {
        }

        List<FileItem> largestFiles = allFiles.stream()
                .sorted(Comparator.comparingLong(FileItem::getSizeBytes).reversed())
                .limit(100)
                .toList();

        List<FolderNode> largestFolders = allFolders.stream()
                .filter(f -> !f.getPath().equals(rootPath))
                .sorted(Comparator.comparingLong(FolderNode::getTotalBytes).reversed())
                .limit(100)
                .toList();

        List<ExtensionStat> extStats = extAcc.entrySet().stream()
                .map(e -> new ExtensionStat(e.getKey(), e.getValue()[0], e.getValue()[1]))
                .sorted(Comparator.comparingLong(ExtensionStat::totalBytes).reversed())
                .toList();

        Instant oldCutoff = Instant.now().minus(180, ChronoUnit.DAYS);
        Instant recentCutoff = Instant.now().minus(7, ChronoUnit.DAYS);

        List<FileItem> oldFiles = allFiles.stream()
                .filter(f -> f.getModifiedTime() != null && f.getModifiedTime().isBefore(oldCutoff))
                .sorted(Comparator.comparing(FileItem::getModifiedTime))
                .limit(100)
                .toList();

        List<FileItem> recentFiles = allFiles.stream()
                .filter(f -> f.getModifiedTime() != null && f.getModifiedTime().isAfter(recentCutoff))
                .sorted(Comparator.comparing(FileItem::getModifiedTime).reversed())
                .limit(100)
                .toList();

        return new StorageAnalysisReport(
                rootPath,
                rootNode,
                rootNode.getTotalBytes(),
                volTotal,
                volUsable,
                largestFiles,
                largestFolders,
                extStats,
                catAcc,
                emptyFolders,
                oldFiles,
                recentFiles
        );
    }

    private FolderNode scanFolder(Path dir,
                                  String name,
                                  List<FileItem> allFiles,
                                  List<FolderNode> allFolders,
                                  List<Path> emptyFolders,
                                  Map<String, long[]> extAcc,
                                  Map<String, Long> catAcc,
                                  AtomicBoolean cancelled,
                                  Consumer<String> statusCallback) {
        if ((cancelled != null && cancelled.get()) || Thread.currentThread().isInterrupted()) {
            throw new OperationCancelledException("Storage analysis cancelled");
        }
        FolderNode node = new FolderNode(dir, name);
        allFolders.add(node);

        if (statusCallback != null && allFolders.size() % 50 == 0) {
            statusCallback.accept("Scanning: " + dir);
        }

        int childEntryCount = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path entry : stream) {
                if ((cancelled != null && cancelled.get()) || Thread.currentThread().isInterrupted()) {
                    throw new OperationCancelledException("Storage analysis cancelled");
                }
                childEntryCount++;
                if (Files.isSymbolicLink(entry)) {
                    continue; // Avoid symlink loops
                }
                if (Files.isDirectory(entry)) {
                    String childName = entry.getFileName() != null ? entry.getFileName().toString() : entry.toString();
                    FolderNode child = scanFolder(entry, childName, allFiles, allFolders, emptyFolders, extAcc, catAcc, cancelled, statusCallback);
                    node.children.add(child);
                    node.totalBytes += child.totalBytes;
                    node.fileCount += child.fileCount;
                    node.folderCount += 1 + child.folderCount;
                } else {
                    try {
                        BasicFileAttributes attrs = Files.readAttributes(entry, BasicFileAttributes.class);
                        long sz = attrs.size();
                        String fn = entry.getFileName().toString();
                        FileItem fi = new FileItem(entry, fn, false, Files.isHidden(entry), !Files.isWritable(entry), false,
                                sz,
                                attrs.lastModifiedTime() != null ? attrs.lastModifiedTime().toInstant() : null,
                                attrs.creationTime() != null ? attrs.creationTime().toInstant() : null);
                        allFiles.add(fi);
                        node.totalBytes += sz;
                        node.fileCount += 1;

                        String ext = FormatUtils.getExtension(fn);
                        String extKey = ext.isEmpty() ? "(no ext)" : "." + ext;
                        long[] pair = extAcc.computeIfAbsent(extKey, k -> new long[2]);
                        pair[0] += 1;
                        pair[1] += sz;

                        String category = classifyCategory(ext);
                        catAcc.merge(category, sz, Long::sum);
                    } catch (IOException ignored) {
                    }
                }
            }
        } catch (IOException ignored) {
        }

        if (childEntryCount == 0) {
            emptyFolders.add(dir);
        }
        node.children.sort(Comparator.comparingLong(FolderNode::getTotalBytes).reversed());
        return node;
    }

    private String classifyCategory(String ext) {
        String e = ext == null ? "" : ext.toLowerCase(Locale.ROOT);
        if (List.of("png", "jpg", "jpeg", "gif", "bmp", "webp", "svg", "tiff").contains(e)) return "Images";
        if (List.of("mp4", "mkv", "avi", "mov", "wmv", "webm").contains(e)) return "Videos";
        if (List.of("mp3", "wav", "flac", "aac", "ogg", "m4a").contains(e)) return "Audio";
        if (List.of("pdf", "doc", "docx", "txt", "md", "xlsx", "csv", "pptx", "rtf").contains(e)) return "Documents";
        if (List.of("zip", "rar", "7z", "tar", "gz", "bz2", "xz").contains(e)) return "Archives";
        if (List.of("java", "py", "js", "ts", "json", "xml", "html", "css", "sql").contains(e)) return "Code & Data";
        return "Other";
    }
}
