package com.filepilot.models;

import java.time.Instant;

public record SavedSearch(long id, String name, String filterJson, Instant createdAt) {
}
