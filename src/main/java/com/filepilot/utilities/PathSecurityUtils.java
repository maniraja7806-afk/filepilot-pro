package com.filepilot.utilities;

import com.filepilot.exceptions.PathTraversalException;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;

/**
 * Validates filesystem paths and protects archive extraction and file operations
 * against path traversal, invalid characters, and unsafe Windows names.
 */
public final class PathSecurityUtils {

    private static final Set<String> RESERVED_WINDOWS_NAMES = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    );

    private static final String INVALID_FILENAME_CHARS = "<>:\"/\\|?*";

    private PathSecurityUtils() {
    }

    /**
     * Resolves an archive entry name safely inside destinationDir.
     * Rejects absolute paths, drive prefixes, null bytes, and '..' escapes.
     */
    public static Path resolveSafeArchiveEntry(Path destinationDir, String entryName) {
        if (entryName == null || entryName.isBlank()) {
            throw new PathTraversalException("Archive entry name is empty");
        }
        if (entryName.indexOf('\0') >= 0) {
            throw new PathTraversalException("Archive entry contains null byte");
        }
        String normalizedEntry = entryName.replace('\\', '/');
        if (normalizedEntry.startsWith("/") || (normalizedEntry.length() >= 2 && normalizedEntry.charAt(1) == ':')) {
            throw new PathTraversalException("Archive entry has absolute or drive-qualified path: " + entryName);
        }
        Path base = destinationDir.toAbsolutePath().normalize();
        Path resolved = base.resolve(normalizedEntry).normalize();
        if (!resolved.startsWith(base)) {
            throw new PathTraversalException("Blocked archive path traversal attempt: " + entryName);
        }
        return resolved;
    }

    /**
     * Validates a single file or folder name on Windows.
     */
    public static boolean isValidFileName(String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        String trimmed = name.trim();
        if (trimmed.equals(".") || trimmed.equals("..")) {
            return false;
        }
        if (trimmed.endsWith(".") || trimmed.endsWith(" ")) {
            return false;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c < 32 || INVALID_FILENAME_CHARS.indexOf(c) >= 0) {
                return false;
            }
        }
        int dotIdx = trimmed.indexOf('.');
        String baseName = (dotIdx > 0 ? trimmed.substring(0, dotIdx) : trimmed).toUpperCase();
        return !RESERVED_WINDOWS_NAMES.contains(baseName);
    }

    /**
     * Parses a user-supplied path string safely.
     */
    public static Path parsePathSafe(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return null;
        }
        try {
            return Paths.get(rawPath.trim()).normalize();
        } catch (InvalidPathException e) {
            return null;
        }
    }

    /**
     * Returns true if target is the same as or inside source, preventing recursive self-copy/move.
     */
    public static boolean isSubPathOrSame(Path source, Path target) {
        Path s = source.toAbsolutePath().normalize();
        Path t = target.toAbsolutePath().normalize();
        return t.equals(s) || t.startsWith(s);
    }
}
