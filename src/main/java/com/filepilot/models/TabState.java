package com.filepilot.models;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;

/**
 * Holds independent navigation history, sorting, and view mode for a single browser tab.
 */
public class TabState {

    public enum SortField {
        NAME, TYPE, SIZE, MODIFIED, CREATED
    }

    private final String id;
    private String paneSide;
    private String customTitle;
    private Path currentPath;
    private final Deque<Path> backStack = new ArrayDeque<>();
    private final Deque<Path> forwardStack = new ArrayDeque<>();
    private SortField sortField = SortField.NAME;
    private boolean sortAscending = true;
    private ViewMode viewMode = ViewMode.DETAILS;
    private String quickFilter = "";

    public TabState(String paneSide, Path initialPath) {
        this.id = UUID.randomUUID().toString();
        this.paneSide = paneSide;
        this.currentPath = initialPath;
    }

    public String getId() {
        return id;
    }

    public String getPaneSide() {
        return paneSide;
    }

    public void setPaneSide(String paneSide) {
        this.paneSide = paneSide;
    }

    public String getCustomTitle() {
        return customTitle;
    }

    public void setCustomTitle(String customTitle) {
        this.customTitle = customTitle;
    }

    public String getEffectiveTitle() {
        if (customTitle != null && !customTitle.isBlank()) {
            return customTitle;
        }
        if (currentPath == null) {
            return "This PC";
        }
        Path fn = currentPath.getFileName();
        return fn != null ? fn.toString() : currentPath.toString();
    }

    public Path getCurrentPath() {
        return currentPath;
    }

    public void navigateTo(Path target) {
        if (target == null) {
            return;
        }
        Path normalized = target.toAbsolutePath().normalize();
        if (currentPath != null && !currentPath.equals(normalized)) {
            backStack.push(currentPath);
            forwardStack.clear();
        }
        this.currentPath = normalized;
    }

    public boolean canGoBack() {
        return !backStack.isEmpty();
    }

    public boolean canGoForward() {
        return !forwardStack.isEmpty();
    }

    public Path goBack() {
        if (backStack.isEmpty()) {
            return currentPath;
        }
        if (currentPath != null) {
            forwardStack.push(currentPath);
        }
        currentPath = backStack.pop();
        return currentPath;
    }

    public Path goForward() {
        if (forwardStack.isEmpty()) {
            return currentPath;
        }
        if (currentPath != null) {
            backStack.push(currentPath);
        }
        currentPath = forwardStack.pop();
        return currentPath;
    }

    public SortField getSortField() {
        return sortField;
    }

    public void setSortField(SortField sortField) {
        this.sortField = sortField;
    }

    public boolean isSortAscending() {
        return sortAscending;
    }

    public void setSortAscending(boolean sortAscending) {
        this.sortAscending = sortAscending;
    }

    public ViewMode getViewMode() {
        return viewMode;
    }

    public void setViewMode(ViewMode viewMode) {
        this.viewMode = viewMode;
    }

    public String getQuickFilter() {
        return quickFilter;
    }

    public void setQuickFilter(String quickFilter) {
        this.quickFilter = quickFilter == null ? "" : quickFilter;
    }

    public TabState duplicate(String newPaneSide) {
        TabState copy = new TabState(newPaneSide, this.currentPath);
        copy.customTitle = this.customTitle;
        copy.sortField = this.sortField;
        copy.sortAscending = this.sortAscending;
        copy.viewMode = this.viewMode;
        return copy;
    }
}
