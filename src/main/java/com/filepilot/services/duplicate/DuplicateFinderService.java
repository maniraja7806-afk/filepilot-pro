package com.filepilot.services.duplicate;

import com.filepilot.exceptions.FilePilotException;
import com.filepilot.exceptions.OperationCancelledException;
import com.filepilot.models.FileItem;
import com.filepilot.services.security.HashService;
import com.filepilot.utilities.FormatUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Multi-method duplicate file detection supporting filename, file size, SHA-256 hash,
 * and exact byte-for-byte verification. Never deletes files automatically.
 */
public class DuplicateFinderService {

    public enum DetectionMethod {
        SAME_NAME("Same Filename"),
        SAME_SIZE("Same File Size"),
        SHA256_HASH("SHA-256 Hash"),
        EXACT_BYTES("Exact Byte-for-Byte Content");

        private final String label;

        DetectionMethod(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public record DuplicateGroup(
            String key,
            long fileSize,
            List<FileItem> files
    ) {
        public int count() {
            return files.size();
        }

        public long recoverableBytes() {
            if (files.size() <= 1 || fileSize < 0) return 0L;
            return fileSize * (files.size() - 1L);
        }
    }

    private final HashService hashService = new HashService();

    public List<DuplicateGroup> findDuplicates(List<Path> roots,
                                               DetectionMethod method,
                                               boolean ignoreEmptyFiles,
                                               AtomicBoolean cancelled,
                                               Consumer<String> statusCallback) {
        List<FileItem> allFiles = new ArrayList<>();
        for (Path root : roots) {
            if (isStopped(cancelled)) break;
            if (root == null || !Files.isDirectory(root)) continue;
            try {
                Files.walkFileTree(root, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (isStopped(cancelled)) return FileVisitResult.TERMINATE;
                        if (ignoreEmptyFiles && attrs.size() == 0) return FileVisitResult.CONTINUE;
                        allFiles.add(FileItem.fromPath(file));
                        if (statusCallback != null && allFiles.size() % 200 == 0) {
                            statusCallback.accept("Collected " + allFiles.size() + " files...");
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException exc) {
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException ignored) {
            }
        }

        if (isStopped(cancelled)) {
            throw new OperationCancelledException("Duplicate scan cancelled");
        }

        return switch (method) {
            case SAME_NAME -> groupByName(allFiles);
            case SAME_SIZE -> groupBySize(allFiles);
            case SHA256_HASH -> groupBySha256(allFiles, cancelled, statusCallback);
            case EXACT_BYTES -> groupByExactBytes(allFiles, cancelled, statusCallback);
        };
    }

    private List<DuplicateGroup> groupByName(List<FileItem> files) {
        Map<String, List<FileItem>> map = new LinkedHashMap<>();
        for (FileItem fi : files) {
            map.computeIfAbsent(fi.getName().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(fi);
        }
        return toGroups(map);
    }

    private List<DuplicateGroup> groupBySize(List<FileItem> files) {
        Map<Long, List<FileItem>> map = new LinkedHashMap<>();
        for (FileItem fi : files) {
            map.computeIfAbsent(fi.getSizeBytes(), k -> new ArrayList<>()).add(fi);
        }
        List<DuplicateGroup> groups = new ArrayList<>();
        for (var e : map.entrySet()) {
            if (e.getValue().size() > 1) {
                groups.add(new DuplicateGroup("Size: " + FormatUtils.formatSize(e.getKey()), e.getKey(), e.getValue()));
            }
        }
        groups.sort(Comparator.comparingLong(DuplicateGroup::recoverableBytes).reversed());
        return groups;
    }

    private List<DuplicateGroup> groupBySha256(List<FileItem> files, AtomicBoolean cancelled, Consumer<String> status) {
        // Pre-bucket by size to avoid hashing uniquely sized files
        Map<Long, List<FileItem>> bySize = new LinkedHashMap<>();
        for (FileItem fi : files) {
            bySize.computeIfAbsent(fi.getSizeBytes(), k -> new ArrayList<>()).add(fi);
        }
        Map<String, List<FileItem>> byHash = new LinkedHashMap<>();
        for (var entry : bySize.entrySet()) {
            if (entry.getValue().size() < 2) continue;
            for (FileItem fi : entry.getValue()) {
                if (isStopped(cancelled)) throw new OperationCancelledException("Duplicate scan cancelled");
                try {
                    if (status != null) status.accept("Hashing: " + fi.getName());
                    String hash = hashService.computeHash(fi.getPath(), HashService.Algorithm.SHA256, cancelled);
                    byHash.computeIfAbsent(hash, k -> new ArrayList<>()).add(fi);
                } catch (OperationCancelledException e) {
                    throw e;
                } catch (Exception ignored) {
                }
            }
        }
        return toGroups(byHash);
    }

    private List<DuplicateGroup> groupByExactBytes(List<FileItem> files, AtomicBoolean cancelled, Consumer<String> status) {
        List<DuplicateGroup> hashGroups = groupBySha256(files, cancelled, status);
        List<DuplicateGroup> verified = new ArrayList<>();
        for (DuplicateGroup g : hashGroups) {
            List<FileItem> remaining = new ArrayList<>(g.files());
            int subIdx = 1;
            while (remaining.size() > 1) {
                FileItem anchor = remaining.remove(0);
                List<FileItem> exactMatches = new ArrayList<>();
                exactMatches.add(anchor);
                var it = remaining.iterator();
                while (it.hasNext()) {
                    if (isStopped(cancelled)) throw new OperationCancelledException("Duplicate scan cancelled");
                    FileItem candidate = it.next();
                    if (filesAreByteEqual(anchor.getPath(), candidate.getPath(), cancelled)) {
                        exactMatches.add(candidate);
                        it.remove();
                    }
                }
                if (exactMatches.size() > 1) {
                    verified.add(new DuplicateGroup(g.key() + " #" + subIdx++, g.fileSize(), exactMatches));
                }
            }
        }
        verified.sort(Comparator.comparingLong(DuplicateGroup::recoverableBytes).reversed());
        return verified;
    }

    private boolean filesAreByteEqual(Path a, Path b, AtomicBoolean cancelled) {
        try {
            if (Files.size(a) != Files.size(b)) return false;
            byte[] bufA = new byte[64 * 1024];
            byte[] bufB = new byte[64 * 1024];
            try (InputStream inA = Files.newInputStream(a);
                 InputStream inB = Files.newInputStream(b)) {
                while (true) {
                    if (isStopped(cancelled)) throw new OperationCancelledException("Duplicate scan cancelled");
                    int nA = inA.readNBytes(bufA, 0, bufA.length);
                    int nB = inB.readNBytes(bufB, 0, bufB.length);
                    if (nA != nB) return false;
                    if (nA == 0) return true;
                    if (!Arrays.equals(bufA, 0, nA, bufB, 0, nB)) return false;
                }
            }
        } catch (OperationCancelledException e) {
            throw e;
        } catch (IOException e) {
            return false;
        }
    }

    private List<DuplicateGroup> toGroups(Map<String, List<FileItem>> map) {
        List<DuplicateGroup> groups = new ArrayList<>();
        for (var e : map.entrySet()) {
            if (e.getValue().size() > 1) {
                long sz = e.getValue().get(0).getSizeBytes();
                groups.add(new DuplicateGroup(e.getKey(), sz, e.getValue()));
            }
        }
        groups.sort(Comparator.comparingLong(DuplicateGroup::recoverableBytes).reversed());
        return groups;
    }

    public void exportCsvReport(List<DuplicateGroup> groups, Path outputFile) {
        List<String> lines = new ArrayList<>();
        lines.add("GroupKey,FileSizeBytes,FileName,FilePath,ModifiedTime");
        for (DuplicateGroup g : groups) {
            for (FileItem fi : g.files()) {
                lines.add(String.format("\"%s\",%d,\"%s\",\"%s\",\"%s\"",
                        g.key().replace("\"", "\"\""),
                        fi.getSizeBytes(),
                        fi.getName().replace("\"", "\"\""),
                        fi.getPath().toString().replace("\"", "\"\""),
                        fi.getFormattedModifiedTime()));
            }
        }
        try {
            Files.write(outputFile, lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new FilePilotException("Failed to export duplicate report: " + e.getMessage(), e);
        }
    }

    private boolean isStopped(AtomicBoolean cancelled) {
        return (cancelled != null && cancelled.get()) || Thread.currentThread().isInterrupted();
    }
}
