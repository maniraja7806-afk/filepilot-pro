package com.filepilot.models;

import java.time.Instant;

public record FileTag(long id, String filePath, String tag, String color, Instant createdAt) {
}
