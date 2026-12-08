package com.filepilot.models;

import java.time.Instant;

public record SavedComparison(
        long id,
        String name,
        String leftPath,
        String rightPath,
        String mode,
        String summaryJson,
        Instant createdAt
) {
}
