package com.filepilot.services.comparison;

import com.filepilot.controllers.DialogHelper;
import com.filepilot.exceptions.FilePilotException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Compares two text files line-by-line (LCS diff) or two folders by size and SHA-256 hash.
 */
public class FileComparisonService {

    public enum DiffType {
        EQUAL, ADDED, REMOVED
    }

    public record TextDiffLine(int leftLineNum, String leftText, int rightLineNum, String rightText, DiffType type) {
    }

    public enum FolderDiffStatus {
        IDENTICAL("Identical"),
        CHANGED("Changed"),
        MISSING_IN_RIGHT("Only in Left"),
        MISSING_IN_LEFT("Only in Right");

        private final String label;

        FolderDiffStatus(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    public record FolderDiffItem(
            String relativePath,
            long leftSize,
            long rightSize,
            String leftHash,
            String rightHash,
            FolderDiffStatus status
    ) {
    }

    public List<TextDiffLine> compareTextFiles(Path leftFile, Path rightFile) {
        try {
            List<String> leftLines = Files.readAllLines(leftFile, StandardCharsets.UTF_8);
            List<String> rightLines = Files.readAllLines(rightFile, StandardCharsets.UTF_8);
            return diffLines(leftLines, rightLines);
        } catch (IOException e) {
            throw new FilePilotException("Failed to compare text files: " + e.getMessage(), e);
        }
    }

    public List<TextDiffLine> diffLines(List<String> left, List<String> right) {
        int m = left.size();
        int n = right.size();
        // Guard against massive matrices by falling back to linear comparison beyond 4000 lines
        if ((long) m * n > 4_000_000L) {
            return linearDiff(left, right);
        }

        int[][] dp = new int[m + 1][n + 1];
        for (int i = m - 1; i >= 0; i--) {
            for (int j = n - 1; j >= 0; j--) {
                if (left.get(i).equals(right.get(j))) {
                    dp[i][j] = dp[i + 1][j + 1] + 1;
                } else {
                    dp[i][j] = Math.max(dp[i + 1][j], dp[i][j + 1]);
                }
            }
        }

        List<TextDiffLine> result = new ArrayList<>();
        int i = 0, j = 0;
        while (i < m && j < n) {
            if (left.get(i).equals(right.get(j))) {
                result.add(new TextDiffLine(i + 1, left.get(i), j + 1, right.get(j), DiffType.EQUAL));
                i++;
                j++;
            } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                result.add(new TextDiffLine(i + 1, left.get(i), -1, "", DiffType.REMOVED));
                i++;
            } else {
                result.add(new TextDiffLine(-1, "", j + 1, right.get(j), DiffType.ADDED));
                j++;
            }
        }
        while (i < m) {
            result.add(new TextDiffLine(i + 1, left.get(i), -1, "", DiffType.REMOVED));
            i++;
        }
        while (j < n) {
            result.add(new TextDiffLine(-1, "", j + 1, right.get(j), DiffType.ADDED));
            j++;
        }
        return result;
    }

    private List<TextDiffLine> linearDiff(List<String> left, List<String> right) {
        List<TextDiffLine> result = new ArrayList<>();
        int max = Math.max(left.size(), right.size());
        for (int i = 0; i < max; i++) {
            String l = i < left.size() ? left.get(i) : null;
            String r = i < right.size() ? right.get(i) : null;
            if (l != null && r != null) {
                if (l.equals(r)) {
                    result.add(new TextDiffLine(i + 1, l, i + 1, r, DiffType.EQUAL));
                } else {
                    result.add(new TextDiffLine(i + 1, l, -1, "", DiffType.REMOVED));
                    result.add(new TextDiffLine(-1, "", i + 1, r, DiffType.ADDED));
                }
            } else if (l != null) {
                result.add(new TextDiffLine(i + 1, l, -1, "", DiffType.REMOVED));
            } else {
                result.add(new TextDiffLine(-1, "", i + 1, r, DiffType.ADDED));
            }
        }
        return result;
    }

    public List<FolderDiffItem> compareFolders(Path leftDir, Path rightDir, boolean verifyHashes) {
        Map<String, Path> leftMap = collectFiles(leftDir);
        Map<String, Path> rightMap = collectFiles(rightDir);

        Set<String> allKeys = new TreeSet<>();
        allKeys.addAll(leftMap.keySet());
        allKeys.addAll(rightMap.keySet());

        List<FolderDiffItem> items = new ArrayList<>();
        for (String rel : allKeys) {
            Path lp = leftMap.get(rel);
            Path rp = rightMap.get(rel);
            if (lp != null && rp == null) {
                items.add(new FolderDiffItem(rel, safeSize(lp), -1L, "", "", FolderDiffStatus.MISSING_IN_RIGHT));
            } else if (lp == null && rp != null) {
                items.add(new FolderDiffItem(rel, -1L, safeSize(rp), "", "", FolderDiffStatus.MISSING_IN_LEFT));
            } else if (lp != null && rp != null) {
                long ls = safeSize(lp);
                long rs = safeSize(rp);
                if (ls != rs) {
                    String lh = verifyHashes ? DialogHelper.computeSha256Quick(lp) : "";
                    String rh = verifyHashes ? DialogHelper.computeSha256Quick(rp) : "";
                    items.add(new FolderDiffItem(rel, ls, rs, lh, rh, FolderDiffStatus.CHANGED));
                } else if (verifyHashes) {
                    String lh = DialogHelper.computeSha256Quick(lp);
                    String rh = DialogHelper.computeSha256Quick(rp);
                    FolderDiffStatus st = lh.equals(rh) ? FolderDiffStatus.IDENTICAL : FolderDiffStatus.CHANGED;
                    items.add(new FolderDiffItem(rel, ls, rs, lh, rh, st));
                } else {
                    items.add(new FolderDiffItem(rel, ls, rs, "", "", FolderDiffStatus.IDENTICAL));
                }
            }
        }
        return items;
    }

    private Map<String, Path> collectFiles(Path root) {
        if (root == null || !Files.isDirectory(root)) {
            return Collections.emptyMap();
        }
        Map<String, Path> map = new LinkedHashMap<>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    String rel = root.relativize(file).toString().replace('\\', '/');
                    map.put(rel, file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
        }
        return map;
    }

    private long safeSize(Path p) {
        try {
            return Files.size(p);
        } catch (IOException e) {
            return -1L;
        }
    }

    public void exportFolderDiffCsv(List<FolderDiffItem> items, Path outputFile) {
        List<String> lines = new ArrayList<>();
        lines.add("RelativePath,Status,LeftSize,RightSize,LeftSHA256,RightSHA256");
        for (FolderDiffItem item : items) {
            lines.add(String.format("\"%s\",\"%s\",%d,%d,\"%s\",\"%s\"",
                    item.relativePath().replace("\"", "\"\""),
                    item.status().getLabel(),
                    item.leftSize(),
                    item.rightSize(),
                    item.leftHash(),
                    item.rightHash()));
        }
        try {
            Files.write(outputFile, lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new FilePilotException("Failed to export comparison report: " + e.getMessage(), e);
        }
    }
}
