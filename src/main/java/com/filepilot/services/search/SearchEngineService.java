package com.filepilot.services.search;

import com.filepilot.models.FileItem;
import com.filepilot.utilities.FormatUtils;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Streaming multi-location file search engine supporting name, extension, type,
 * size ranges, creation/modification dates, hidden files, empty folders, and text content.
 */
public class SearchEngineService {

    public enum FileTypeFilter {
        ALL("All Items"),
        FILES_ONLY("Files Only"),
        FOLDERS_ONLY("Folders Only"),
        EMPTY_FOLDERS("Empty Folders"),
        IMAGES("Images"),
        DOCUMENTS("Documents & PDF"),
        AUDIO("Audio"),
        VIDEO("Video"),
        ARCHIVES("Archives"),
        CODE("Code & Data");

        private final String label;

        FileTypeFilter(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public static class SearchCriteria {
        private List<Path> roots = new ArrayList<>();
        private String nameQuery = "";
        private boolean regexName = false;
        private String extensionsCsv = "";
        private FileTypeFilter typeFilter = FileTypeFilter.ALL;
        private Long minSizeBytes;
        private Long maxSizeBytes;
        private LocalDate createdAfter;
        private LocalDate createdBefore;
        private LocalDate modifiedAfter;
        private LocalDate modifiedBefore;
        private String pathContains = "";
        private String contentQuery = "";
        private boolean includeHidden = false;
        private int maxResults = 5000;

        public List<Path> getRoots() { return roots; }
        public void setRoots(List<Path> roots) { this.roots = roots; }
        public String getNameQuery() { return nameQuery; }
        public void setNameQuery(String nameQuery) { this.nameQuery = nameQuery; }
        public boolean isRegexName() { return regexName; }
        public void setRegexName(boolean regexName) { this.regexName = regexName; }
        public String getExtensionsCsv() { return extensionsCsv; }
        public void setExtensionsCsv(String extensionsCsv) { this.extensionsCsv = extensionsCsv; }
        public FileTypeFilter getTypeFilter() { return typeFilter; }
        public void setTypeFilter(FileTypeFilter typeFilter) { this.typeFilter = typeFilter; }
        public Long getMinSizeBytes() { return minSizeBytes; }
        public void setMinSizeBytes(Long minSizeBytes) { this.minSizeBytes = minSizeBytes; }
        public Long getMaxSizeBytes() { return maxSizeBytes; }
        public void setMaxSizeBytes(Long maxSizeBytes) { this.maxSizeBytes = maxSizeBytes; }
        public LocalDate getCreatedAfter() { return createdAfter; }
        public void setCreatedAfter(LocalDate createdAfter) { this.createdAfter = createdAfter; }
        public LocalDate getCreatedBefore() { return createdBefore; }
        public void setCreatedBefore(LocalDate createdBefore) { this.createdBefore = createdBefore; }
        public LocalDate getModifiedAfter() { return modifiedAfter; }
        public void setModifiedAfter(LocalDate modifiedAfter) { this.modifiedAfter = modifiedAfter; }
        public LocalDate getModifiedBefore() { return modifiedBefore; }
        public void setModifiedBefore(LocalDate modifiedBefore) { this.modifiedBefore = modifiedBefore; }
        public String getPathContains() { return pathContains; }
        public void setPathContains(String pathContains) { this.pathContains = pathContains; }
        public String getContentQuery() { return contentQuery; }
        public void setContentQuery(String contentQuery) { this.contentQuery = contentQuery; }
        public boolean isIncludeHidden() { return includeHidden; }
        public void setIncludeHidden(boolean includeHidden) { this.includeHidden = includeHidden; }
        public int getMaxResults() { return maxResults; }
        public void setMaxResults(int maxResults) { this.maxResults = maxResults; }
    }

    public record SearchResult(FileItem item, String matchedSnippet, int matchedLineNumber) {
    }

    private static final Set<String> TEXT_SEARCHABLE_EXTS = Set.of(
            "txt", "md", "json", "xml", "csv", "log", "ini", "cfg", "conf", "yaml", "yml",
            "java", "py", "js", "ts", "html", "htm", "css", "sql", "ps1", "bat", "sh", "fxml"
    );

    public List<SearchResult> search(SearchCriteria criteria,
                                     AtomicBoolean cancelled,
                                     Consumer<SearchResult> onResultFound,
                                     Consumer<Path> onScanningDir) {
        List<SearchResult> results = new ArrayList<>();
        if (criteria.getRoots() == null || criteria.getRoots().isEmpty()) {
            return results;
        }

        Pattern namePattern = compileNamePattern(criteria);
        Set<String> allowedExts = parseExtensions(criteria.getExtensionsCsv());
        String pathFilterLower = criteria.getPathContains() == null ? "" : criteria.getPathContains().trim().toLowerCase(Locale.ROOT);
        String contentLower = criteria.getContentQuery() == null ? "" : criteria.getContentQuery().trim().toLowerCase(Locale.ROOT);

        for (Path root : criteria.getRoots()) {
            if (isStopped(cancelled) || results.size() >= criteria.getMaxResults()) {
                break;
            }
            if (root == null || !Files.exists(root)) {
                continue;
            }
            try {
                Files.walkFileTree(root, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                        if (isStopped(cancelled) || results.size() >= criteria.getMaxResults()) {
                            return FileVisitResult.TERMINATE;
                        }
                        if (!dir.equals(root) && !criteria.isIncludeHidden() && isHiddenSafe(dir)) {
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                        if (onScanningDir != null) {
                            onScanningDir.accept(dir);
                        }
                        if (!dir.equals(root)) {
                            SearchResult dirMatch = evaluateEntry(dir, attrs, true, criteria, namePattern, allowedExts, pathFilterLower, contentLower);
                            if (dirMatch != null) {
                                results.add(dirMatch);
                                if (onResultFound != null) onResultFound.accept(dirMatch);
                            }
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (isStopped(cancelled) || results.size() >= criteria.getMaxResults()) {
                            return FileVisitResult.TERMINATE;
                        }
                        if (!criteria.isIncludeHidden() && isHiddenSafe(file)) {
                            return FileVisitResult.CONTINUE;
                        }
                        SearchResult fileMatch = evaluateEntry(file, attrs, false, criteria, namePattern, allowedExts, pathFilterLower, contentLower);
                        if (fileMatch != null) {
                            results.add(fileMatch);
                            if (onResultFound != null) onResultFound.accept(fileMatch);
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
        return results;
    }

    private SearchResult evaluateEntry(Path path,
                                       BasicFileAttributes attrs,
                                       boolean isDir,
                                       SearchCriteria c,
                                       Pattern namePattern,
                                       Set<String> allowedExts,
                                       String pathFilterLower,
                                       String contentLower) {
        String name = path.getFileName() != null ? path.getFileName().toString() : path.toString();

        if (!matchesTypeFilter(path, isDir, name, c.getTypeFilter())) {
            return null;
        }
        if (namePattern != null && !namePattern.matcher(name).find()) {
            return null;
        }
        if (!allowedExts.isEmpty()) {
            if (isDir || !allowedExts.contains(FormatUtils.getExtension(name))) {
                return null;
            }
        }
        if (!pathFilterLower.isEmpty() && !path.toAbsolutePath().toString().toLowerCase(Locale.ROOT).contains(pathFilterLower)) {
            return null;
        }

        long size = isDir ? 0L : attrs.size();
        if (!isDir) {
            if (c.getMinSizeBytes() != null && size < c.getMinSizeBytes()) return null;
            if (c.getMaxSizeBytes() != null && size > c.getMaxSizeBytes()) return null;
        } else if (c.getMinSizeBytes() != null || c.getMaxSizeBytes() != null) {
            return null;
        }

        Instant created = attrs.creationTime() != null ? attrs.creationTime().toInstant() : null;
        Instant modified = attrs.lastModifiedTime() != null ? attrs.lastModifiedTime().toInstant() : null;

        if (!matchesDateRange(created, c.getCreatedAfter(), c.getCreatedBefore())) return null;
        if (!matchesDateRange(modified, c.getModifiedAfter(), c.getModifiedBefore())) return null;

        String snippet = "";
        int matchedLine = -1;
        if (!contentLower.isEmpty()) {
            if (isDir) return null;
            String ext = FormatUtils.getExtension(name);
            if (!TEXT_SEARCHABLE_EXTS.contains(ext) || size > 15L * 1024 * 1024) {
                return null;
            }
            ContentMatch match = searchTextContent(path, contentLower);
            if (match == null) {
                return null;
            }
            snippet = match.lineText();
            matchedLine = match.lineNumber();
        }

        return new SearchResult(FileItem.fromPath(path), snippet, matchedLine);
    }

    private boolean matchesTypeFilter(Path path, boolean isDir, String name, FileTypeFilter filter) {
        if (filter == null || filter == FileTypeFilter.ALL) return true;
        return switch (filter) {
            case FILES_ONLY -> !isDir;
            case FOLDERS_ONLY -> isDir;
            case EMPTY_FOLDERS -> isDir && isDirectoryEmpty(path);
            case IMAGES -> !isDir && Set.of("png", "jpg", "jpeg", "gif", "bmp", "webp", "svg", "tiff").contains(FormatUtils.getExtension(name));
            case DOCUMENTS -> !isDir && Set.of("pdf", "doc", "docx", "txt", "md", "rtf", "odt", "csv", "xlsx").contains(FormatUtils.getExtension(name));
            case AUDIO -> !isDir && Set.of("mp3", "wav", "flac", "aac", "ogg", "m4a").contains(FormatUtils.getExtension(name));
            case VIDEO -> !isDir && Set.of("mp4", "mkv", "avi", "mov", "wmv", "webm").contains(FormatUtils.getExtension(name));
            case ARCHIVES -> !isDir && Set.of("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz").contains(FormatUtils.getExtension(name));
            case CODE -> !isDir && Set.of("java", "py", "js", "ts", "json", "xml", "html", "css", "sql", "ps1", "sh").contains(FormatUtils.getExtension(name));
            case ALL -> true;
        };
    }

    private boolean isDirectoryEmpty(Path dir) {
        try (var stream = Files.list(dir)) {
            return stream.findFirst().isEmpty();
        } catch (IOException e) {
            return false;
        }
    }

    private boolean matchesDateRange(Instant instant, LocalDate after, LocalDate before) {
        if (after == null && before == null) return true;
        if (instant == null) return false;
        LocalDate date = instant.atZone(ZoneId.systemDefault()).toLocalDate();
        if (after != null && date.isBefore(after)) return false;
        if (before != null && date.isAfter(before)) return false;
        return true;
    }

    private record ContentMatch(int lineNumber, String lineText) {
    }

    private ContentMatch searchTextContent(Path file, String needleLower) {
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            int lineNum = 0;
            while ((line = reader.readLine()) != null) {
                lineNum++;
                if (line.toLowerCase(Locale.ROOT).contains(needleLower)) {
                    String trimmed = line.trim();
                    if (trimmed.length() > 160) {
                        trimmed = trimmed.substring(0, 160) + "...";
                    }
                    return new ContentMatch(lineNum, trimmed);
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private Pattern compileNamePattern(SearchCriteria c) {
        String q = c.getNameQuery() == null ? "" : c.getNameQuery().trim();
        if (q.isEmpty()) return null;
        if (c.isRegexName()) {
            return Pattern.compile(q, Pattern.CASE_INSENSITIVE);
        }
        if (q.contains("*") || q.contains("?")) {
            String regex = "^" + Pattern.quote(q).replace("\\*", "\\E.*\\Q").replace("\\?", "\\E.\\Q") + "$";
            return Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
        }
        return Pattern.compile(Pattern.quote(q), Pattern.CASE_INSENSITIVE);
    }

    private Set<String> parseExtensions(String csv) {
        if (csv == null || csv.isBlank()) return Set.of();
        return java.util.Arrays.stream(csv.split("[,;\\s]+"))
                .map(s -> s.replace(".", "").trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(java.util.stream.Collectors.toSet());
    }

    private boolean isHiddenSafe(Path p) {
        try {
            return Files.isHidden(p);
        } catch (IOException e) {
            return false;
        }
    }

    private boolean isStopped(AtomicBoolean cancelled) {
        return (cancelled != null && cancelled.get()) || Thread.currentThread().isInterrupted();
    }
}
