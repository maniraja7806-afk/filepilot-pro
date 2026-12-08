package com.filepilot.services.automation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.filepilot.config.AppConfig;
import com.filepilot.exceptions.FilePilotException;
import com.filepilot.models.AutomationHistoryEntry;
import com.filepilot.models.AutomationRule;
import com.filepilot.repositories.AutomationRepository;
import com.filepilot.services.filesystem.FileOperationsService;
import com.filepilot.utilities.FormatUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Rule-based file automation engine with explicit watch-folder authorization,
 * dry-run preview, safe non-overwriting moves/renames, scheduling, history, and undo.
 */
public class AutomationEngineService {

    private static final Logger LOG = LoggerFactory.getLogger(AutomationEngineService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public enum RuleType {
        MOVE_BY_EXTENSION("Move matching extensions to folder"),
        ARCHIVE_OLDER_THAN_DAYS("Move files older than N days to folder"),
        ORGANIZE_BY_EXTENSION("Organize all files into extension subfolders"),
        PATTERN_RENAME("Rename files with prefix/suffix pattern");

        private final String label;

        RuleType(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public static class RuleDefinition {
        private RuleType type = RuleType.MOVE_BY_EXTENSION;
        private String extensionsCsv = "";
        private int olderThanDays = 30;
        private String destinationFolder = "";
        private String renamePrefix = "";
        private String renameSuffix = "";

        public RuleType getType() { return type; }
        public void setType(RuleType type) { this.type = type; }
        public String getExtensionsCsv() { return extensionsCsv; }
        public void setExtensionsCsv(String extensionsCsv) { this.extensionsCsv = extensionsCsv == null ? "" : extensionsCsv; }
        public int getOlderThanDays() { return olderThanDays; }
        public void setOlderThanDays(int olderThanDays) { this.olderThanDays = Math.max(0, olderThanDays); }
        public String getDestinationFolder() { return destinationFolder; }
        public void setDestinationFolder(String destinationFolder) { this.destinationFolder = destinationFolder == null ? "" : destinationFolder; }
        public String getRenamePrefix() { return renamePrefix; }
        public void setRenamePrefix(String renamePrefix) { this.renamePrefix = renamePrefix == null ? "" : renamePrefix; }
        public String getRenameSuffix() { return renameSuffix; }
        public void setRenameSuffix(String renameSuffix) { this.renameSuffix = renameSuffix == null ? "" : renameSuffix; }
    }

    public record PlannedAction(Path source, Path target, String description) {
    }

    public record UndoMoveRecord(String fromPath, String toPath) {
    }

    private final AutomationRepository repo;
    private final AppConfig config;
    private ScheduledExecutorService scheduler;

    public AutomationEngineService(AutomationRepository repo, AppConfig config) {
        this.repo = repo;
        this.config = config;
    }

    public void startScheduler() {
        stopScheduler();
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "filepilot-automation-scheduler");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleAtFixedRate(this::runDueScheduledRules, 1, 1, TimeUnit.MINUTES);
    }

    public void stopScheduler() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
    }

    private void runDueScheduledRules() {
        if (!config.isAutomationEnabled()) {
            return;
        }
        Instant now = Instant.now();
        for (AutomationRule rule : repo.findAllRules()) {
            if (!rule.enabled() || rule.scheduleMinutes() <= 0) continue;
            if (!config.isFolderAuthorizedForAutomation(Paths.get(rule.watchPath()))) continue;
            boolean due = rule.lastRun() == null
                    || rule.lastRun().plus(rule.scheduleMinutes(), ChronoUnit.MINUTES).isBefore(now);
            if (due) {
                try {
                    executeRule(rule);
                } catch (Exception e) {
                    LOG.warn("Scheduled automation rule '{}' failed: {}", rule.name(), e.getMessage());
                }
            }
        }
    }

    public List<PlannedAction> previewRule(AutomationRule rule) {
        Path watchDir = Paths.get(rule.watchPath()).toAbsolutePath().normalize();
        if (!config.isFolderAuthorizedForAutomation(watchDir)) {
            throw new FilePilotException("Folder is not authorized for automation: " + watchDir
                    + ". Please authorize it in Settings or the Automation dialog.");
        }
        if (!Files.isDirectory(watchDir)) {
            throw new FilePilotException("Watch folder does not exist: " + watchDir);
        }

        RuleDefinition def = parseDefinition(rule.ruleJson());
        List<PlannedAction> actions = new ArrayList<>();
        Set<String> exts = parseExtensions(def.getExtensionsCsv());
        Instant cutoff = Instant.now().minus(def.getOlderThanDays(), ChronoUnit.DAYS);

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(watchDir)) {
            for (Path entry : stream) {
                if (!Files.isRegularFile(entry)) continue;
                String name = entry.getFileName().toString();
                String ext = FormatUtils.getExtension(name);

                switch (def.getType()) {
                    case MOVE_BY_EXTENSION -> {
                        if ((exts.isEmpty() || exts.contains(ext)) && !def.getDestinationFolder().isBlank()) {
                            Path destDir = Paths.get(def.getDestinationFolder());
                            Path dest = FileOperationsService.generateUniqueCopyPath(destDir, name);
                            actions.add(new PlannedAction(entry, dest, "Move ." + ext + " -> " + destDir));
                        }
                    }
                    case ARCHIVE_OLDER_THAN_DAYS -> {
                        Instant mod = Files.getLastModifiedTime(entry).toInstant();
                        if (mod.isBefore(cutoff) && !def.getDestinationFolder().isBlank()) {
                            Path destDir = Paths.get(def.getDestinationFolder());
                            Path dest = FileOperationsService.generateUniqueCopyPath(destDir, name);
                            actions.add(new PlannedAction(entry, dest, "Archive old file -> " + destDir));
                        }
                    }
                    case ORGANIZE_BY_EXTENSION -> {
                        String sub = ext.isEmpty() ? "_no_ext" : ext.toUpperCase(Locale.ROOT);
                        Path destDir = def.getDestinationFolder().isBlank()
                                ? watchDir.resolve(sub)
                                : Paths.get(def.getDestinationFolder()).resolve(sub);
                        Path dest = FileOperationsService.generateUniqueCopyPath(destDir, name);
                        actions.add(new PlannedAction(entry, dest, "Organize -> " + sub + "/"));
                    }
                    case PATTERN_RENAME -> {
                        if (exts.isEmpty() || exts.contains(ext)) {
                            String base = FormatUtils.getBaseName(name);
                            String newName = def.getRenamePrefix() + base + def.getRenameSuffix() + (ext.isEmpty() ? "" : "." + ext);
                            if (!newName.equals(name)) {
                                Path dest = FileOperationsService.generateUniqueCopyPath(watchDir, newName);
                                actions.add(new PlannedAction(entry, dest, "Rename -> " + dest.getFileName()));
                            }
                        }
                    }
                }
            }
        } catch (IOException e) {
            throw new FilePilotException("Failed to evaluate automation rule: " + e.getMessage(), e);
        }
        return actions;
    }

    public int executeRule(AutomationRule rule) {
        List<PlannedAction> planned;
        try {
            planned = previewRule(rule);
        } catch (Exception e) {
            repo.recordHistory(rule.id(), rule.name(), "Evaluation failed", null, "ERROR", e.getMessage());
            throw e;
        }

        if (planned.isEmpty()) {
            repo.markRuleRun(rule.id());
            return 0;
        }

        List<UndoMoveRecord> undoRecords = new ArrayList<>();
        int count = 0;
        try {
            for (PlannedAction action : planned) {
                if (action.target().getParent() != null) {
                    Files.createDirectories(action.target().getParent());
                }
                Path actualTarget = Files.exists(action.target())
                        ? FileOperationsService.generateUniqueCopyPath(action.target().getParent(), action.target().getFileName().toString())
                        : action.target();
                Files.move(action.source(), actualTarget);
                undoRecords.add(new UndoMoveRecord(action.source().toString(), actualTarget.toString()));
                count++;
            }
            repo.markRuleRun(rule.id());
            String undoJson = MAPPER.writeValueAsString(undoRecords);
            repo.recordHistory(rule.id(), rule.name(), "Processed " + count + " file(s)", undoJson, "SUCCESS", null);
            return count;
        } catch (Exception e) {
            repo.recordHistory(rule.id(), rule.name(), "Partial execution (" + count + " moved)", null, "ERROR", e.getMessage());
            throw new FilePilotException("Automation rule execution error: " + e.getMessage(), e);
        }
    }

    public int undoHistoryEntry(AutomationHistoryEntry entry) {
        if (entry == null || entry.undoJson() == null || entry.undoJson().isBlank()) {
            throw new FilePilotException("No undo data available for this execution.");
        }
        try {
            List<UndoMoveRecord> records = MAPPER.readValue(entry.undoJson(), new TypeReference<>() {});
            int restored = 0;
            for (int i = records.size() - 1; i >= 0; i--) {
                UndoMoveRecord rec = records.get(i);
                Path current = Paths.get(rec.toPath());
                Path original = Paths.get(rec.fromPath());
                if (Files.exists(current) && !Files.exists(original)) {
                    if (original.getParent() != null) {
                        Files.createDirectories(original.getParent());
                    }
                    Files.move(current, original);
                    restored++;
                }
            }
            repo.updateHistoryStatus(entry.id(), "UNDONE", null);
            return restored;
        } catch (Exception e) {
            throw new FilePilotException("Failed to undo automation action: " + e.getMessage(), e);
        }
    }

    public static String serializeDefinition(RuleDefinition def) {
        try {
            return MAPPER.writeValueAsString(def);
        } catch (Exception e) {
            throw new FilePilotException("Failed to serialize rule", e);
        }
    }

    public static RuleDefinition parseDefinition(String json) {
        try {
            return MAPPER.readValue(json, RuleDefinition.class);
        } catch (Exception e) {
            throw new FilePilotException("Invalid rule definition JSON", e);
        }
    }

    private Set<String> parseExtensions(String csv) {
        if (csv == null || csv.isBlank()) return Set.of();
        return java.util.Arrays.stream(csv.split("[,;\\s]+"))
                .map(s -> s.replace(".", "").trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(java.util.stream.Collectors.toSet());
    }
}
