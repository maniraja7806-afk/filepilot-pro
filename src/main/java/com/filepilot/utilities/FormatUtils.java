package com.filepilot.utilities;

import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Formatting helpers for sizes, timestamps, durations, and extensions.
 */
public final class FormatUtils {

    private static final DateTimeFormatter DATE_TIME_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private static final DateTimeFormatter DATE_TIME_SEC_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private FormatUtils() {
    }

    public static String formatSize(long bytes) {
        if (bytes < 0) {
            return "-";
        }
        if (bytes < 1024) {
            return bytes + " B";
        }
        String[] units = {"B", "KB", "MB", "GB", "TB", "PB"};
        int unitIdx = 0;
        double value = bytes;
        while (value >= 1024.0 && unitIdx < units.length - 1) {
            value /= 1024.0;
            unitIdx++;
        }
        if (value >= 100) {
            return String.format(Locale.US, "%.0f %s", value, units[unitIdx]);
        }
        if (value >= 10) {
            return String.format(Locale.US, "%.1f %s", value, units[unitIdx]);
        }
        return String.format(Locale.US, "%.2f %s", value, units[unitIdx]);
    }

    public static String formatTimestamp(Instant instant) {
        if (instant == null) {
            return "";
        }
        return DATE_TIME_FMT.format(instant);
    }

    public static String formatTimestampWithSeconds(Instant instant) {
        if (instant == null) {
            return "";
        }
        return DATE_TIME_SEC_FMT.format(instant);
    }

    public static String formatDurationMillis(long millis) {
        if (millis < 0) {
            return "00:00";
        }
        long totalSec = millis / 1000;
        long hours = totalSec / 3600;
        long minutes = (totalSec % 3600) / 60;
        long seconds = totalSec % 60;
        if (hours > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }

    public static String getExtension(String fileName) {
        if (fileName == null) {
            return "";
        }
        int lastDot = fileName.lastIndexOf('.');
        if (lastDot <= 0 || lastDot == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(lastDot + 1).toLowerCase(Locale.ROOT);
    }

    public static String getExtension(Path path) {
        if (path == null || path.getFileName() == null) {
            return "";
        }
        return getExtension(path.getFileName().toString());
    }

    public static String getBaseName(String fileName) {
        if (fileName == null) {
            return "";
        }
        int lastDot = fileName.lastIndexOf('.');
        if (lastDot <= 0) {
            return fileName;
        }
        return fileName.substring(0, lastDot);
    }

    public static String describeFileType(boolean isDirectory, String fileName) {
        if (isDirectory) {
            return "Folder";
        }
        String ext = getExtension(fileName);
        if (ext.isEmpty()) {
            return "File";
        }
        return switch (ext) {
            case "txt", "log", "ini", "cfg", "conf" -> "Text Document";
            case "md" -> "Markdown Document";
            case "pdf" -> "PDF Document";
            case "doc", "docx", "odt", "rtf" -> "Word Document";
            case "xls", "xlsx", "ods", "csv" -> "Spreadsheet / CSV";
            case "ppt", "pptx", "odp" -> "Presentation";
            case "png", "jpg", "jpeg", "gif", "bmp", "webp", "svg", "ico", "tiff" -> ext.toUpperCase(Locale.ROOT) + " Image";
            case "mp3", "wav", "flac", "aac", "ogg", "m4a", "wma" -> ext.toUpperCase(Locale.ROOT) + " Audio";
            case "mp4", "mkv", "avi", "mov", "wmv", "webm", "flv" -> ext.toUpperCase(Locale.ROOT) + " Video";
            case "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz" -> ext.toUpperCase(Locale.ROOT) + " Archive";
            case "java", "py", "js", "ts", "cs", "cpp", "c", "h", "rs", "go", "kt", "sql", "sh", "ps1", "bat" -> ext.toUpperCase(Locale.ROOT) + " Source";
            case "json", "xml", "yaml", "yml", "toml", "fxml" -> ext.toUpperCase(Locale.ROOT) + " Data";
            case "html", "htm", "css" -> ext.toUpperCase(Locale.ROOT) + " Web File";
            case "exe", "msi" -> "Windows Application";
            case "fpvault" -> "FilePilot Encrypted Vault";
            default -> ext.toUpperCase(Locale.ROOT) + " File";
        };
    }
}
