package com.filepilot.models;

import java.time.Instant;

public record RecentLocation(long id, String path, Instant lastVisited, int visitCount) {
}
