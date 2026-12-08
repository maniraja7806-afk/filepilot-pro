package com.filepilot.services.filesystem;

import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Integrates copy/cut/paste and path copying with the Windows system clipboard.
 */
public class ClipboardService {

    public enum Mode {
        COPY, CUT
    }

    private Mode currentMode = Mode.COPY;
    private List<Path> internalFiles = List.of();

    public void copyFiles(List<Path> files) {
        putFilesOnClipboard(files, Mode.COPY);
    }

    public void cutFiles(List<Path> files) {
        putFilesOnClipboard(files, Mode.CUT);
    }

    private void putFilesOnClipboard(List<Path> files, Mode mode) {
        if (files == null || files.isEmpty()) {
            return;
        }
        this.currentMode = mode;
        this.internalFiles = List.copyOf(files);

        ClipboardContent content = new ClipboardContent();
        List<File> fileList = files.stream().map(Path::toFile).collect(Collectors.toList());
        content.putFiles(fileList);
        content.putString(files.stream().map(p -> p.toAbsolutePath().toString()).collect(Collectors.joining(System.lineSeparator())));
        Clipboard.getSystemClipboard().setContent(content);
    }

    public Mode getMode() {
        return currentMode;
    }

    public List<Path> getFilesToPaste() {
        Clipboard cb = Clipboard.getSystemClipboard();
        if (cb.hasFiles()) {
            List<Path> list = new ArrayList<>();
            for (File f : cb.getFiles()) {
                list.add(f.toPath());
            }
            return list;
        }
        return internalFiles;
    }

    public void clearCutState() {
        if (currentMode == Mode.CUT) {
            currentMode = Mode.COPY;
            internalFiles = List.of();
        }
    }

    public void copyText(String text) {
        if (text == null) {
            return;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    public void copyFilePaths(List<Path> paths) {
        copyText(paths.stream().map(p -> p.toAbsolutePath().toString()).collect(Collectors.joining(System.lineSeparator())));
    }

    public void copyFileNames(List<Path> paths) {
        copyText(paths.stream()
                .map(p -> p.getFileName() != null ? p.getFileName().toString() : p.toString())
                .collect(Collectors.joining(System.lineSeparator())));
    }

    public void copyFolderPaths(List<Path> paths) {
        copyText(paths.stream()
                .map(p -> {
                    Path parent = p.getParent();
                    return parent != null ? parent.toAbsolutePath().toString() : p.toAbsolutePath().toString();
                })
                .distinct()
                .collect(Collectors.joining(System.lineSeparator())));
    }
}
