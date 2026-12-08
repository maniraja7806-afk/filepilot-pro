package com.filepilot.models;

import java.time.Instant;

public record BookmarkItem(long id, String name, String path, String category, int sortOrder, Instant createdAt) {
}
