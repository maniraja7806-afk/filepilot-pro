package com.filepilot.models;

public record ConflictResolution(ConflictAction action, boolean applyToAll) {
}
