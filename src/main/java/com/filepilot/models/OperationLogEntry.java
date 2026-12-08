package com.filepilot.models;

import java.time.Instant;

public record OperationLogEntry(
        long id,
        String operationType,
        String sourcePath,
        String targetPath,
        String status,
        String details,
        Instant createdAt
) {
}
