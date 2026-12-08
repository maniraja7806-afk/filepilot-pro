package com.filepilot.services.rename;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.filepilot.exceptions.FilePilotException;
import com.filepilot.utilities.FormatUtils;
import com.filepilot.utilities.PathSecurityUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Preview-first batch file renaming engine supporting prefixes, suffixes, text replacement,
 * regex, case conversions, sequential numbering, date/time, EXIF metadata tokens,
 * duplicate collision detection, and full undo.
 */
public class BatchRenameService {

    public enum CaseMode {
        NONE("Keep Original"),
        LOWER("lowercase"),
        UPPER("UPPERCASE"),
        TITLE("Title Case");

        private final String label;

        CaseMode(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public static class RenameOptions {
        private String prefix = "";
        private String suffix = "";
        private String findText = "";
        private String replaceText = "";
        private boolean useRegex = false;
        private String removeText = "";
        private CaseMode caseMode = CaseMode.NONE;
        private boolean addNumbering = false;
        private int startNumber = 1;
        private int stepNumber = 1;
        private int zeroPadding = 3;
        private String numberingPosition = "SUFFIX"; // PREFIX or SUFFIX
        private String patternOverride = ""; // e.g. "Vacation_{num}" or "{name}_{date}"

        public String getPrefix() { return prefix; }
        public void setPrefix(String prefix) { this.prefix = prefix == null ? "" : prefix; }
        public String getSuffix() { return suffix; }
        public void setSuffix(String suffix) { this.suffix = suffix == null ? "" : suffix; }
        public String getFindText() { return findText; }
        public void setFindText(String findText) { this.findText = findText == null ? "" : findText; }
        public String getReplaceText() { return replaceText; }
        public void setReplaceText(String replaceText) { this.replaceText = replaceText == null ? "" : replaceText; }
        public boolean isUseRegex() { return useRegex; }
        public void setUseRegex(boolean useRegex) { this.useRegex = useRegex; }
        public String getRemoveText() { return removeText; }
        public void setRemoveText(String removeText) { this.removeText = removeText == null ? "" : removeText; }
        public CaseMode getCaseMode() { return caseMode; }
        public void setCaseMode(CaseMode caseMode) { this.caseMode = caseMode == null ? CaseMode.NONE : caseMode; }
        public boolean isAddNumbering() { return addNumbering; }
        public void setAddNumbering(boolean addNumbering) { this.addNumbering = addNumbering; }
        public int getStartNumber() { return startNumber; }
        public void setStartNumber(int startNumber) { this.startNumber = startNumber; }
        public int getStepNumber() { return stepNumber; }
        public void setStepNumber(int stepNumber) { this.stepNumber = Math.max(1, stepNumber); }
        public int getZeroPadding() { return zeroPadding; }
        public void setZeroPadding(int zeroPadding) { this.zeroPadding = Math.max(1, Math.min(8, zeroPadding)); }
        public String getNumberingPosition() { return numberingPosition; }
        public void setNumberingPosition(String numberingPosition) { this.numberingPosition = numberingPosition; }
        public String getPatternOverride() { return patternOverride; }
        public void setPatternOverride(String patternOverride) { this.patternOverride = patternOverride == null ? "" : patternOverride; }
    }

    public record RenamePreviewItem(
            Path sourcePath,
            String originalName,
            String proposedName,
            String status,
            boolean valid
    ) {
    }

    public record RenameRecord(Path oldPath, Path newPath) {
    }

    private static final DateTimeFormatter DATE_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter DATETIME_FMT =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss").withZone(ZoneId.systemDefault());

    public List<RenamePreviewItem> preview(List<Path> files, RenameOptions opts) {
        List<RenamePreviewItem> previews = new ArrayList<>();
        Map<Path, Integer> targetCounts = new HashMap<>();
        List<String> proposedNames = new ArrayList<>();

        int currentNum = opts.getStartNumber();
        for (Path p : files) {
            String origName = p.getFileName().toString();
            boolean isDir = Files.isDirectory(p);
            String base = isDir ? origName : FormatUtils.getBaseName(origName);
            String ext = isDir ? "" : FormatUtils.getExtension(origName);

            String seqFormatted = String.format(Locale.ROOT, "%0" + opts.getZeroPadding() + "d", currentNum);
            currentNum += opts.getStepNumber();

            String newBase;
            if (!opts.getPatternOverride().isBlank()) {
                newBase = applyTokens(opts.getPatternOverride(), p, base, ext, seqFormatted);
            } else {
                newBase = base;
                if (!opts.getRemoveText().isEmpty()) {
                    newBase = newBase.replace(opts.getRemoveText(), "");
                }
                if (!opts.getFindText().isEmpty()) {
                    if (opts.isUseRegex()) {
                        newBase = Pattern.compile(opts.getFindText()).matcher(newBase).replaceAll(opts.getReplaceText());
                    } else {
                        newBase = newBase.replace(opts.getFindText(), opts.getReplaceText());
                    }
                }
                newBase = applyTokens(opts.getPrefix(), p, base, ext, seqFormatted)
                        + newBase
                        + applyTokens(opts.getSuffix(), p, base, ext, seqFormatted);

                if (opts.isAddNumbering()) {
                    if ("PREFIX".equalsIgnoreCase(opts.getNumberingPosition())) {
                        newBase = seqFormatted + "_" + newBase;
                    } else {
                        newBase = newBase + "_" + seqFormatted;
                    }
                }
            }

            newBase = applyCase(newBase, opts.getCaseMode());
            String finalName = ext.isEmpty() ? newBase : newBase + "." + ext;
            proposedNames.add(finalName);

            Path targetPath = p.resolveSibling(finalName).toAbsolutePath().normalize();
            targetCounts.merge(targetPath, 1, Integer::sum);
        }

        for (int i = 0; i < files.size(); i++) {
            Path src = files.get(i);
            String orig = src.getFileName().toString();
            String prop = proposedNames.get(i);
            Path target = src.resolveSibling(prop).toAbsolutePath().normalize();

            String status;
            boolean valid;
            if (!PathSecurityUtils.isValidFileName(prop)) {
                status = "INVALID NAME";
                valid = false;
            } else if (targetCounts.getOrDefault(target, 0) > 1) {
                status = "DUPLICATE OUTPUT";
                valid = false;
            } else if (prop.equals(orig)) {
                status = "Unchanged";
                valid = true;
            } else if (Files.exists(target) && !files.contains(target)) {
                status = "TARGET EXISTS";
                valid = false;
            } else {
                status = "Ready";
                valid = true;
            }
            previews.add(new RenamePreviewItem(src, orig, prop, status, valid));
        }

        return previews;
    }

    public List<RenameRecord> execute(List<RenamePreviewItem> previews) {
        for (RenamePreviewItem item : previews) {
            if (!item.valid()) {
                throw new FilePilotException("Cannot execute batch rename: " + item.proposedName() + " (" + item.status() + ")");
            }
        }
        List<RenameRecord> performed = new ArrayList<>();
        List<RenamePreviewItem> changes = previews.stream()
                .filter(p -> !p.originalName().equals(p.proposedName()))
                .toList();

        // Two-phase rename via unique temporary suffix prevents A->B, B->A swap collisions
        List<Path> tempPaths = new ArrayList<>();
        try {
            for (int i = 0; i < changes.size(); i++) {
                RenamePreviewItem item = changes.get(i);
                Path tmp = item.sourcePath().resolveSibling(".fp_tmp_" + System.nanoTime() + "_" + i);
                Files.move(item.sourcePath(), tmp);
                tempPaths.add(tmp);
            }
            for (int i = 0; i < changes.size(); i++) {
                RenamePreviewItem item = changes.get(i);
                Path tmp = tempPaths.get(i);
                Path dest = item.sourcePath().resolveSibling(item.proposedName());
                Files.move(tmp, dest);
                performed.add(new RenameRecord(item.sourcePath(), dest));
            }
            return performed;
        } catch (IOException e) {
            throw new FilePilotException("Batch rename failed: " + e.getMessage(), e);
        }
    }

    public void undo(List<RenameRecord> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        try {
            List<Path> temps = new ArrayList<>();
            for (int i = 0; i < records.size(); i++) {
                RenameRecord rec = records.get(i);
                if (Files.exists(rec.newPath())) {
                    Path tmp = rec.newPath().resolveSibling(".fp_undo_" + System.nanoTime() + "_" + i);
                    Files.move(rec.newPath(), tmp);
                    temps.add(tmp);
                } else {
                    temps.add(null);
                }
            }
            for (int i = 0; i < records.size(); i++) {
                Path tmp = temps.get(i);
                if (tmp != null) {
                    Files.move(tmp, records.get(i).oldPath());
                }
            }
        } catch (IOException e) {
            throw new FilePilotException("Failed to undo batch rename: " + e.getMessage(), e);
        }
    }

    private String applyTokens(String template, Path path, String baseName, String ext, String seq) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        String parentName = path.getParent() != null && path.getParent().getFileName() != null
                ? path.getParent().getFileName().toString() : "";

        Instant modInstant = Instant.now();
        try {
            BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
            if (attrs.lastModifiedTime() != null) {
                modInstant = attrs.lastModifiedTime().toInstant();
            }
        } catch (IOException ignored) {
        }

        String out = template
                .replace("{name}", baseName)
                .replace("{ext}", ext)
                .replace("{num}", seq)
                .replace("{parent}", parentName)
                .replace("{date}", DATE_FMT.format(Instant.now()))
                .replace("{datetime}", DATETIME_FMT.format(Instant.now()))
                .replace("{modified}", DATE_FMT.format(modInstant));

        if (out.contains("{camera}") || out.contains("{exifdate}")) {
            String[] exif = readExifSummary(path);
            out = out.replace("{camera}", exif[0]).replace("{exifdate}", exif[1]);
        }
        return out;
    }

    private String[] readExifSummary(Path path) {
        String camera = "UnknownCamera";
        String exifDate = DATE_FMT.format(Instant.now());
        try {
            Metadata md = ImageMetadataReader.readMetadata(path.toFile());
            ExifIFD0Directory ifd0 = md.getFirstDirectoryOfType(ExifIFD0Directory.class);
            if (ifd0 != null && ifd0.containsTag(ExifIFD0Directory.TAG_MODEL)) {
                camera = ifd0.getString(ExifIFD0Directory.TAG_MODEL).replaceAll("[^a-zA-Z0-9_-]", "_");
            }
            ExifSubIFDDirectory sub = md.getFirstDirectoryOfType(ExifSubIFDDirectory.class);
            if (sub != null && sub.getDateOriginal() != null) {
                exifDate = DATE_FMT.format(sub.getDateOriginal().toInstant());
            }
        } catch (Exception ignored) {
        }
        return new String[]{camera, exifDate};
    }

    private String applyCase(String text, CaseMode mode) {
        return switch (mode) {
            case LOWER -> text.toLowerCase(Locale.ROOT);
            case UPPER -> text.toUpperCase(Locale.ROOT);
            case TITLE -> toTitleCase(text);
            case NONE -> text;
        };
    }

    private String toTitleCase(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        boolean capitalizeNext = true;
        for (char c : text.toCharArray()) {
            if (Character.isWhitespace(c) || c == '_' || c == '-') {
                sb.append(c);
                capitalizeNext = true;
            } else if (capitalizeNext) {
                sb.append(Character.toUpperCase(c));
                capitalizeNext = false;
            } else {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }
}
