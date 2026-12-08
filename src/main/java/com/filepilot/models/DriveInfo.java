package com.filepilot.models;

import com.filepilot.utilities.FormatUtils;

import java.nio.file.Path;

public record DriveInfo(
        String name,
        String displayName,
        Path rootPath,
        DriveCategory category,
        long totalBytes,
        long usableBytes,
        String fileSystemType
) {
    public enum DriveCategory {
        LOCAL_DISK("Local Disks"),
        EXTERNAL_DRIVE("External Drives"),
        NETWORK_DRIVE("Network Locations"),
        OPTICAL("Optical Drives");

        private final String label;

        DriveCategory(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    public long usedBytes() {
        return Math.max(0L, totalBytes - usableBytes);
    }

    public double usageRatio() {
        if (totalBytes <= 0) {
            return 0.0;
        }
        return (double) usedBytes() / (double) totalBytes;
    }

    public String summaryText() {
        if (totalBytes <= 0) {
            return displayName;
        }
        return displayName + " (" + FormatUtils.formatSize(usableBytes) + " free of " + FormatUtils.formatSize(totalBytes) + ")";
    }
}
