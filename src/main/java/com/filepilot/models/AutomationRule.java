package com.filepilot.models;

import java.time.Instant;

public record AutomationRule(
        long id,
        String name,
        boolean enabled,
        String watchPath,
        String ruleJson,
        int scheduleMinutes,
        Instant lastRun,
        Instant createdAt
) {
}
