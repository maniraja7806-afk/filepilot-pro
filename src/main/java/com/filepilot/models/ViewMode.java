package com.filepilot.models;

import java.nio.file.Path;

/**
 * View modes supported by each file browser pane.
 */
public enum ViewMode {
    DETAILS("Details"),
    LIST("List"),
    SMALL_ICONS("Small Icons"),
    LARGE_ICONS("Large Icons"),
    THUMBNAILS("Thumbnails");

    private final String label;

    ViewMode(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    @Override
    public String toString() {
        return label;
    }
}
