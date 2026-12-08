package com.filepilot.services.filesystem;

import com.filepilot.exceptions.FilePilotException;
import com.filepilot.exceptions.OperationCancelledException;
import com.filepilot.models.ConflictAction;
import com.filepilot.models.ConflictResolution;
import com.filepilot.models.FileItem;
import com.filepilot.models.TabState;
import com.filepilot.repositories.OperationHistoryRepository;
import com.filepilot.utilities.FormatUtils;
import com.filepilot.utilities.PathSecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Desktop;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;

/**
 * Performs real, thread-safe NIO filesystem operations with conflict handling,
 * progress reporting, cancellation checks, and SQLite audit logging.
 */
public class FileOperationsService {

    private static final Logger LOG = LoggerFactory.getLogger(FileOperationsService.class);
    private static final int BUFFER_SIZE = 64 * 1024;

    private final OperationHistoryRepository historyRepo;
    private final RecycleBinService recycleBinService;

    public FileOperationsService(OperationHistoryRepository historyRepo, RecycleBinService recycleBinService) {
        this.historyRepo = historyRepo;
        this.recycleBinService = recycleBinService;
    }

    public List<FileItem> listDirectory(Path dir,
                                        boolean showHidden,
                                        String filterText,
                                        TabState.SortField sortField,
                                        boolean ascending) {
        if (dir == null || !Files.exists(dir) || !Files.isDirectory(dir)) {
            throw new FilePilotException("Directory does not exist: " + dir);
        }
        List<FileItem> items = new ArrayList<>();
        String filterLower = filterText == null ? "" : filterText.trim().toLowerCase(Locale.ROOT);

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path entry : stream) {
                FileItem item = FileItem.fromPath(entry);
                if (!showHidden && item.isHidden()) {
                    continue;
                }
                if (!filterLower.isEmpty() && !item.getName().toLowerCase(Locale.ROOT).contains(filterLower)) {
                    continue;
                }
                items.add(item);
            }
        } catch (IOException e) {
            throw new FilePilotException("Cannot read directory " + dir + ": " + e.getMessage(), e);
        }

        Comparator<FileItem> comparator = buildComparator(sortField, ascending);
        items.sort(comparator);
        return items;
    }

    public static Comparator<FileItem> buildComparator(TabState.SortField sortField, boolean ascending) {
        Comparator<FileItem> base = switch (sortField) {
            case TYPE -> Comparator.comparing(FileItem::getTypeDescription, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(FileItem::getName, String.CASE_INSENSITIVE_ORDER);
            case SIZE -> Comparator.comparingLong(FileItem::getSizeBytes)
                    .thenComparing(FileItem::getName, String.CASE_INSENSITIVE_ORDER);
            case MODIFIED -> Comparator.comparing(
                    f -> f.getModifiedTime() != null ? f.getModifiedTime() : java.time.Instant.EPOCH);
            case CREATED -> Comparator.comparing(
                    f -> f.getCreatedTime() != null ? f.getCreatedTime() : java.time.Instant.EPOCH);
            case NAME -> Comparator.comparing(FileItem::getName, String.CASE_INSENSITIVE_ORDER);
        };
        if (!ascending) {
            base = base.reversed();
        }
        // Keep folders grouped ahead of files
        return Comparator.comparing(FileItem::isDirectory, Comparator.reverseOrder()).thenComparing(base);
    }

    public Path createFolder(Path parentDir, String folderName) {
        if (!PathSecurityUtils.isValidFileName(folderName)) {
            throw new FilePilotException("Invalid folder name: " + folderName);
        }
        Path target = parentDir.resolve(folderName.trim());
        if (Files.exists(target)) {
            throw new FilePilotException("Folder already exists: " + target.getFileName());
        }
        try {
            Path created = Files.createDirectory(target);
            recordLog("CREATE_FOLDER", null, created.toString(), "SUCCESS", "");
            return created;
        } catch (IOException e) {
            recordLog("CREATE_FOLDER", null, target.toString(), "FAILED", e.getMessage());
            throw new FilePilotException("Failed to create folder: " + e.getMessage(), e);
        }
    }

    public Path createFile(Path parentDir, String fileName) {
        if (!PathSecurityUtils.isValidFileName(fileName)) {
            throw new FilePilotException("Invalid file name: " + fileName);
        }
        Path target = parentDir.resolve(fileName.trim());
        if (Files.exists(target)) {
            throw new FilePilotException("File already exists: " + target.getFileName());
        }
        try {
            Path created = Files.createFile(target);
            recordLog("CREATE_FILE", null, created.toString(), "SUCCESS", "");
            return created;
        } catch (IOException e) {
            recordLog("CREATE_FILE", null, target.toString(), "FAILED", e.getMessage());
            throw new FilePilotException("Failed to create file: " + e.getMessage(), e);
        }
    }

    public Path rename(Path source, String newName) {
        if (!PathSecurityUtils.isValidFileName(newName)) {
            throw new FilePilotException("Invalid name: " + newName);
        }
        Path target = source.resolveSibling(newName.trim());
        if (source.equals(target)) {
            return source;
        }
        if (Files.exists(target) && !source.toString().equalsIgnoreCase(target.toString())) {
            throw new FilePilotException("An item named '" + newName + "' already exists.");
        }
        try {
            Path moved = Files.move(source, target);
            recordLog("RENAME", source.toString(), moved.toString(), "SUCCESS", "");
            return moved;
        } catch (IOException e) {
            recordLog("RENAME", source.toString(), target.toString(), "FAILED", e.getMessage());
            throw new FilePilotException("Failed to rename '" + source.getFileName() + "': " + e.getMessage(), e);
        }
    }

    public Path duplicate(Path source) {
        Path parent = source.getParent();
        if (parent == null) {
            throw new FilePilotException("Cannot duplicate root path");
        }
        Path target = generateUniqueCopyPath(parent, source.getFileName().toString());
        copyItems(List.of(source), parent, (s, t) -> new ConflictResolution(ConflictAction.KEEP_BOTH, true),
                (done, total) -> {}, new AtomicBoolean(false), target.getFileName().toString());
        return target;
    }

    public void copyItems(List<Path> sources,
                          Path targetDir,
                          BiFunction<Path, Path, ConflictResolution> conflictCallback,
                          BiConsumer<Long, Long> progressCallback,
                          AtomicBoolean cancelled) {
        copyItems(sources, targetDir, conflictCallback, progressCallback, cancelled, null);
    }

    private void copyItems(List<Path> sources,
                           Path targetDir,
                           BiFunction<Path, Path, ConflictResolution> conflictCallback,
                           BiConsumer<Long, Long> progressCallback,
                           AtomicBoolean cancelled,
                           String overrideFirstRootName) {
        long totalBytes = computeTotalBytes(sources);
        long[] copiedBytes = {0L};
        ConflictResolution[] sticky = {null};

        for (int i = 0; i < sources.size(); i++) {
            Path src = sources.get(i).toAbsolutePath().normalize();
            String destName = (i == 0 && overrideFirstRootName != null)
                    ? overrideFirstRootName
                    : src.getFileName().toString();
            Path destRoot = targetDir.resolve(destName);

            if (Files.isDirectory(src) && PathSecurityUtils.isSubPathOrSame(src, destRoot)) {
                throw new FilePilotException("Cannot copy folder into itself: " + src.getFileName());
            }

            copyRecursive(src, destRoot, conflictCallback, sticky, progressCallback, copiedBytes, totalBytes, cancelled);
        }
        progressCallback.accept(totalBytes, totalBytes);
    }

    public void moveItems(List<Path> sources,
                          Path targetDir,
                          BiFunction<Path, Path, ConflictResolution> conflictCallback,
                          BiConsumer<Long, Long> progressCallback,
                          AtomicBoolean cancelled) {
        long totalBytes = computeTotalBytes(sources);
        long[] processedBytes = {0L};
        ConflictResolution[] sticky = {null};

        for (Path rawSrc : sources) {
            checkCancelled(cancelled);
            Path src = rawSrc.toAbsolutePath().normalize();
            Path dest = targetDir.resolve(src.getFileName().toString());

            if (src.equals(dest)) {
                continue;
            }
            if (Files.isDirectory(src) && PathSecurityUtils.isSubPathOrSame(src, dest)) {
                throw new FilePilotException("Cannot move folder into itself: " + src.getFileName());
            }

            if (Files.exists(dest)) {
                ConflictResolution res = resolveConflict(src, dest, conflictCallback, sticky);
                if (res.action() == ConflictAction.CANCEL) {
                    throw new OperationCancelledException("Move cancelled by user");
                }
                if (res.action() == ConflictAction.SKIP) {
                    continue;
                }
                if (res.action() == ConflictAction.KEEP_BOTH) {
                    dest = generateUniqueCopyPath(targetDir, dest.getFileName().toString());
                } else if (res.action() == ConflictAction.REPLACE) {
                    if (!Files.isDirectory(src) || !Files.isDirectory(dest)) {
                        deleteRecursively(dest);
                    }
                }
            }

            try {
                // Fast atomic/same-volume move when destination doesn't exist
                if (!Files.exists(dest)) {
                    Files.move(src, dest);
                    long sz = computeTotalBytes(List.of(dest));
                    processedBytes[0] += sz;
                    progressCallback.accept(processedBytes[0], totalBytes);
                    recordLog("MOVE", src.toString(), dest.toString(), "SUCCESS", "");
                    continue;
                }
            } catch (IOException ignored) {
                // Cross-volume move or directory merge falls back to copy + delete
            }

            copyRecursive(src, dest, conflictCallback, sticky, progressCallback, processedBytes, totalBytes, cancelled);
            deleteRecursively(src);
            recordLog("MOVE", src.toString(), dest.toString(), "SUCCESS", "Cross-volume / merged move");
        }
        progressCallback.accept(totalBytes, totalBytes);
    }

    /**
     * Copies only the directory tree structure without copying files.
     */
    public int copyFolderStructure(Path sourceDir, Path targetParent) {
        Path destRoot = targetParent.resolve(sourceDir.getFileName().toString());
        if (PathSecurityUtils.isSubPathOrSame(sourceDir, destRoot)) {
            throw new FilePilotException("Cannot copy folder structure into itself.");
        }
        int[] count = {0};
        try {
            Files.walkFileTree(sourceDir, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                    Path rel = sourceDir.relativize(dir);
                    Path targetDir = destRoot.resolve(rel);
                    Files.createDirectories(targetDir);
                    count[0]++;
                    return FileVisitResult.CONTINUE;
                }
            });
            recordLog("COPY_STRUCTURE", sourceDir.toString(), destRoot.toString(), "SUCCESS", count[0] + " folders");
            return count[0];
        } catch (IOException e) {
            throw new FilePilotException("Failed to copy folder structure: " + e.getMessage(), e);
        }
    }

    public void moveToRecycleBin(List<Path> paths) {
        if (recycleBinService == null) {
            throw new FilePilotException("Recycle Bin service is unavailable");
        }
        recycleBinService.moveToRecycleBin(paths);
        for (Path p : paths) {
            recordLog("RECYCLE", p.toString(), "Recycle Bin", "SUCCESS", "");
        }
    }

    public void deletePermanently(List<Path> paths, AtomicBoolean cancelled) {
        for (Path p : paths) {
            checkCancelled(cancelled);
            deleteRecursively(p);
            recordLog("DELETE_PERMANENT", p.toString(), null, "SUCCESS", "");
        }
    }

    public void openWithDefaultApp(Path path) {
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(path.toFile());
            } else {
                new ProcessBuilder("cmd.exe", "/c", "start", "", path.toAbsolutePath().toString()).start();
            }
        } catch (Exception e) {
            throw new FilePilotException("Cannot open '" + path.getFileName() + "': " + e.getMessage(), e);
        }
    }

    public void openWithDialog(Path path) {
        try {
            new ProcessBuilder("rundll32.exe", "shell32.dll,OpenAs_RunDLL", path.toAbsolutePath().toString()).start();
        } catch (IOException e) {
            throw new FilePilotException("Failed to open Windows 'Open With' dialog: " + e.getMessage(), e);
        }
    }

    private void copyRecursive(Path src,
                               Path dest,
                               BiFunction<Path, Path, ConflictResolution> conflictCallback,
                               ConflictResolution[] sticky,
                               BiConsumer<Long, Long> progressCallback,
                               long[] copiedBytes,
                               long totalBytes,
                               AtomicBoolean cancelled) {
        checkCancelled(cancelled);
        try {
            if (Files.isDirectory(src)) {
                Files.createDirectories(dest);
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(src)) {
                    for (Path child : stream) {
                        copyRecursive(child, dest.resolve(child.getFileName()), conflictCallback, sticky,
                                progressCallback, copiedBytes, totalBytes, cancelled);
                    }
                }
                recordLog("COPY_DIR", src.toString(), dest.toString(), "SUCCESS", "");
                return;
            }

            Path finalDest = dest;
            if (Files.exists(finalDest)) {
                ConflictResolution res = resolveConflict(src, finalDest, conflictCallback, sticky);
                if (res.action() == ConflictAction.CANCEL) {
                    throw new OperationCancelledException("Copy cancelled by user");
                }
                if (res.action() == ConflictAction.SKIP) {
                    copiedBytes[0] += safeSize(src);
                    progressCallback.accept(copiedBytes[0], totalBytes);
                    return;
                }
                if (res.action() == ConflictAction.KEEP_BOTH) {
                    finalDest = generateUniqueCopyPath(dest.getParent(), dest.getFileName().toString());
                }
            }

            if (finalDest.getParent() != null) {
                Files.createDirectories(finalDest.getParent());
            }

            copyFileWithProgress(src, finalDest, progressCallback, copiedBytes, totalBytes, cancelled);
            recordLog("COPY", src.toString(), finalDest.toString(), "SUCCESS", FormatUtils.formatSize(safeSize(finalDest)));
        } catch (OperationCancelledException e) {
            throw e;
        } catch (IOException e) {
            recordLog("COPY", src.toString(), dest.toString(), "FAILED", e.getMessage());
            throw new FilePilotException("Failed to copy '" + src.getFileName() + "': " + e.getMessage(), e);
        }
    }

    private void copyFileWithProgress(Path src,
                                      Path dest,
                                      BiConsumer<Long, Long> progressCallback,
                                      long[] copiedBytes,
                                      long totalBytes,
                                      AtomicBoolean cancelled) throws IOException {
        byte[] buffer = new byte[BUFFER_SIZE];
        try (InputStream in = Files.newInputStream(src);
             OutputStream out = Files.newOutputStream(dest)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                checkCancelled(cancelled);
                out.write(buffer, 0, read);
                copiedBytes[0] += read;
                progressCallback.accept(copiedBytes[0], Math.max(totalBytes, copiedBytes[0]));
            }
        }
        try {
            Files.setLastModifiedTime(dest, Files.getLastModifiedTime(src));
        } catch (IOException ignored) {
        }
    }

    private ConflictResolution resolveConflict(Path src,
                                               Path dest,
                                               BiFunction<Path, Path, ConflictResolution> conflictCallback,
                                               ConflictResolution[] sticky) {
        if (sticky[0] != null && sticky[0].applyToAll()) {
            return sticky[0];
        }
        ConflictResolution res = conflictCallback != null
                ? conflictCallback.apply(src, dest)
                : new ConflictResolution(ConflictAction.KEEP_BOTH, false);
        if (res == null) {
            res = new ConflictResolution(ConflictAction.CANCEL, false);
        }
        if (res.applyToAll()) {
            sticky[0] = res;
        }
        return res;
    }

    public static Path generateUniqueCopyPath(Path parentDir, String originalName) {
        Path candidate = parentDir.resolve(originalName);
        if (!Files.exists(candidate)) {
            return candidate;
        }
        boolean isDir = Files.isDirectory(candidate);
        String base = isDir ? originalName : FormatUtils.getBaseName(originalName);
        String ext = isDir ? "" : FormatUtils.getExtension(originalName);
        String dotExt = ext.isEmpty() ? "" : "." + ext;

        int counter = 1;
        while (true) {
            String suffix = counter == 1 ? " - Copy" : " - Copy (" + counter + ")";
            Path next = parentDir.resolve(base + suffix + dotExt);
            if (!Files.exists(next)) {
                return next;
            }
            counter++;
        }
    }

    public static void deleteRecursively(Path target) {
        if (!Files.exists(target)) {
            return;
        }
        try {
            Files.walkFileTree(target, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.deleteIfExists(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                    Files.deleteIfExists(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new FilePilotException("Failed to delete '" + target + "': " + e.getMessage(), e);
        }
    }

    public static long computeTotalBytes(List<Path> paths) {
        long sum = 0L;
        for (Path p : paths) {
            if (!Files.exists(p)) {
                continue;
            }
            if (Files.isRegularFile(p)) {
                sum += safeSize(p);
            } else if (Files.isDirectory(p)) {
                try {
                    final long[] dirSum = {0L};
                    Files.walkFileTree(p, new SimpleFileVisitor<>() {
                        @Override
                        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                            dirSum[0] += attrs.size();
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFileFailed(Path file, IOException exc) {
                            return FileVisitResult.CONTINUE;
                        }
                    });
                    sum += dirSum[0];
                } catch (IOException ignored) {
                }
            }
        }
        return sum;
    }

    private static long safeSize(Path path) {
        try {
            return Files.size(path);
        } catch (IOException e) {
            return 0L;
        }
    }

    private static void checkCancelled(AtomicBoolean cancelled) {
        if ((cancelled != null && cancelled.get()) || Thread.currentThread().isInterrupted()) {
            throw new OperationCancelledException("Operation cancelled");
        }
    }

    private void recordLog(String type, String source, String target, String status, String details) {
        if (historyRepo != null) {
            try {
                historyRepo.record(type, source, target, status, details);
            } catch (Exception e) {
                LOG.warn("Failed to record operation history", e);
            }
        }
    }
}
