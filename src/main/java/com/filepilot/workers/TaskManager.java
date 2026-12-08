package com.filepilot.workers;

import javafx.application.Platform;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Centralized background thread executor and progress tracker for non-blocking UI operations.
 */
public class TaskManager {

    public static class RunningTaskHandle {
        private final String title;
        private final Task<?> task;
        private final AtomicBoolean cancelled = new AtomicBoolean(false);

        public RunningTaskHandle(String title, Task<?> task) {
            this.title = title;
            this.task = task;
        }

        public String getTitle() {
            return title;
        }

        public Task<?> getTask() {
            return task;
        }

        public void cancel() {
            cancelled.set(true);
            task.cancel(true);
        }

        public boolean isCancelled() {
            return cancelled.get() || task.isCancelled();
        }
    }

    private final ExecutorService ioExecutor = Executors.newFixedThreadPool(
            Math.max(4, Runtime.getRuntime().availableProcessors()),
            r -> {
                Thread t = new Thread(r, "filepilot-worker");
                t.setDaemon(true);
                return t;
            });

    private final ObservableList<RunningTaskHandle> activeTasks = FXCollections.observableArrayList();
    private final DoubleProperty currentProgress = new SimpleDoubleProperty(0.0);
    private final StringProperty currentStatusText = new SimpleStringProperty("Ready");

    public ObservableList<RunningTaskHandle> getActiveTasks() {
        return activeTasks;
    }

    public DoubleProperty currentProgressProperty() {
        return currentProgress;
    }

    public StringProperty currentStatusTextProperty() {
        return currentStatusText;
    }

    public <T> RunningTaskHandle submit(String title, Task<T> task) {
        RunningTaskHandle handle = new RunningTaskHandle(title, task);
        Platform.runLater(() -> {
            activeTasks.add(handle);
            currentStatusText.set(title);
            currentProgress.unbind();
            currentProgress.bind(task.progressProperty());
        });

        task.messageProperty().addListener((obs, oldMsg, newMsg) -> {
            if (newMsg != null && !newMsg.isBlank()) {
                Platform.runLater(() -> currentStatusText.set(newMsg));
            }
        });

        Runnable cleanup = () -> Platform.runLater(() -> {
            activeTasks.remove(handle);
            currentProgress.unbind();
            if (activeTasks.isEmpty()) {
                currentProgress.set(0.0);
                currentStatusText.set("Ready");
            } else {
                RunningTaskHandle next = activeTasks.get(activeTasks.size() - 1);
                currentStatusText.set(next.getTitle());
                currentProgress.bind(next.getTask().progressProperty());
            }
        });

        task.setOnSucceeded(e -> cleanup.run());
        task.setOnCancelled(e -> cleanup.run());
        task.setOnFailed(e -> cleanup.run());

        ioExecutor.submit(task);
        return handle;
    }

    public void cancelLatest() {
        if (!activeTasks.isEmpty()) {
            activeTasks.get(activeTasks.size() - 1).cancel();
        }
    }

    public void shutdown() {
        for (RunningTaskHandle handle : activeTasks) {
            handle.cancel();
        }
        ioExecutor.shutdownNow();
    }
}
