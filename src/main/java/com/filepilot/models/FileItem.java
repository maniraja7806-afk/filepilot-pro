package com.filepilot.models;

import com.filepilot.utilities.FormatUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.Objects;

/**
 * Represents a real filesystem entry (file, directory, or symbolic link) displayed in the browser.
 */
public class FileItem {

    private final Path path;
    private final String name;
    private final String extension;
    private final String typeDescription;
    private final boolean directory;
    private final boolean hidden;
    private final boolean readOnly;
    private final boolean symbolicLink;
    private final long sizeBytes;
    private final Instant modifiedTime;
    private final Instant createdTime;
    private String tagsSummary = "";

    public FileItem(Path path,
                    String name,
                    boolean directory,
                    boolean hidden,
                    boolean readOnly,
                    boolean symbolicLink,
                    long sizeBytes,
                    Instant modifiedTime,
                    Instant createdTime) {
        this.path = path.toAbsolutePath().normalize();
        this.name = name;
        this.directory = directory;
        this.hidden = hidden;
        this.readOnly = readOnly;
        this.symbolicLink = symbolicLink;
        this.sizeBytes = sizeBytes;
        this.modifiedTime = modifiedTime;
        this.createdTime = createdTime;
        this.extension = directory ? "" : FormatUtils.getExtension(name);
        this.typeDescription = FormatUtils.describeFileType(directory, name);
    }

    public static FileItem fromPath(Path path) {
        Path normalized = path.toAbsolutePath().normalize();
        String name = normalized.getFileName() != null
                ? normalized.getFileName().toString()
                : normalized.toString();

        boolean isDir = Files.isDirectory(normalized);
        boolean isHidden = false;
        boolean isReadOnly = false;
        boolean isSymlink = Files.isSymbolicLink(normalized);
        long size = 0L;
        Instant modified = null;
        Instant created = null;

        try {
            isHidden = Files.isHidden(normalized);
        } catch (Exception ignored) {
        }
        try {
            isReadOnly = !Files.isWritable(normalized);
        } catch (Exception ignored) {
        }
        try {
            BasicFileAttributes attrs = Files.readAttributes(normalized, BasicFileAttributes.class);
            isDir = attrs.isDirectory();
            size = isDir ? -1L : attrs.size();
            modified = attrs.lastModifiedTime() != null ? attrs.lastModifiedTime().toInstant() : null;
            created = attrs.creationTime() != null ? attrs.creationTime().toInstant() : null;
        } catch (Exception ignored) {
            try {
                if (!isDir && Files.exists(normalized)) {
                    size = Files.size(normalized);
                }
            } catch (Exception ignored2) {
            }
        }

        return new FileItem(normalized, name, isDir, isHidden, isReadOnly, isSymlink, size, modified, created);
    }

    public Path getPath() {
        return path;
    }

    public String getName() {
        return name;
    }

    public String getExtension() {
        return extension;
    }

    public String getTypeDescription() {
        return typeDescription;
    }

    public boolean isDirectory() {
        return directory;
    }

    public boolean isHidden() {
        return hidden;
    }

    public boolean isReadOnly() {
        return readOnly;
    }

    public boolean isSymbolicLink() {
        return symbolicLink;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public String getFormattedSize() {
        return directory ? "<DIR>" : FormatUtils.formatSize(sizeBytes);
    }

    public Instant getModifiedTime() {
        return modifiedTime;
    }

    public String getFormattedModifiedTime() {
        return FormatUtils.formatTimestamp(modifiedTime);
    }

    public Instant getCreatedTime() {
        return createdTime;
    }

    public String getFormattedCreatedTime() {
        return FormatUtils.formatTimestamp(createdTime);
    }

    public String getTagsSummary() {
        return tagsSummary;
    }

    public void setTagsSummary(String tagsSummary) {
        this.tagsSummary = tagsSummary == null ? "" : tagsSummary;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof FileItem that)) return false;
        return Objects.equals(path, that.path);
    }

    @Override
    public int hashCode() {
        return Objects.hash(path);
    }

    @Override
    public String toString() {
        return name;
    }
}
