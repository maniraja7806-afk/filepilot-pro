package com.filepilot.models;

import java.time.Instant;

public record AutomationHistoryEntry(
        long id,
        Long ruleId,
        String ruleName,
        String actionSummary,
        String undoJson,
        String status,
        String errorMessage,
        Instant executedAt
) {
}
