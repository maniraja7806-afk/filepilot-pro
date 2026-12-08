package com.filepilot.services.archive;

import com.filepilot.exceptions.FilePilotException;
import com.filepilot.exceptions.OperationCancelledException;
import com.filepilot.utilities.PathSecurityUtils;
import net.lingala.zip4j.ZipFile;
import net.lingala.zip4j.model.FileHeader;
import net.lingala.zip4j.model.ZipParameters;
import net.lingala.zip4j.model.enums.CompressionLevel;
import net.lingala.zip4j.model.enums.EncryptionMethod;
import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.ArchiveInputStream;
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.zip.Deflater;

/**
 * Multi-format archive manager supporting ZIP (including AES password protection and entry editing),
 * TAR, TAR.GZ, GZIP, BZIP2, and 7Z with strict path-traversal protection.
 */
public class ArchiveService {

    public enum ArchiveFormat {
        ZIP(".zip"),
        TAR(".tar"),
        TAR_GZ(".tar.gz"),
        GZIP(".gz"),
        BZIP2(".bz2"),
        SEVEN_Z(".7z");

        private final String extension;

        ArchiveFormat(String extension) {
            this.extension = extension;
        }

        public String getExtension() {
            return extension;
        }
    }

    public enum CompressionPreset {
        STORE("Store (No compression)"),
        FAST("Fast"),
        NORMAL("Normal"),
        BEST("Best");

        private final String label;

        CompressionPreset(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public record ArchiveEntryInfo(
            String name,
            boolean directory,
            long size,
            long compressedSize,
            Instant modifiedTime,
            boolean encrypted
    ) {
    }

    public record IntegrityReport(boolean valid, int entriesChecked, String message) {
    }

    public ArchiveFormat detectFormat(Path archivePath) {
        String name = archivePath.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".tar.gz") || name.endsWith(".tgz")) return ArchiveFormat.TAR_GZ;
        if (name.endsWith(".zip")) return ArchiveFormat.ZIP;
        if (name.endsWith(".tar")) return ArchiveFormat.TAR;
        if (name.endsWith(".gz")) return ArchiveFormat.GZIP;
        if (name.endsWith(".bz2")) return ArchiveFormat.BZIP2;
        if (name.endsWith(".7z")) return ArchiveFormat.SEVEN_Z;
        throw new FilePilotException("Unsupported archive format: " + name);
    }

    public List<ArchiveEntryInfo> listContents(Path archivePath, char[] password) {
        ArchiveFormat fmt = detectFormat(archivePath);
        List<ArchiveEntryInfo> list = new ArrayList<>();
        try {
            switch (fmt) {
                case ZIP -> {
                    try (ZipFile zf = password != null && password.length > 0
                            ? new ZipFile(archivePath.toFile(), password)
                            : new ZipFile(archivePath.toFile())) {
                        for (FileHeader fh : zf.getFileHeaders()) {
                            list.add(new ArchiveEntryInfo(
                                    fh.getFileName(),
                                    fh.isDirectory(),
                                    fh.getUncompressedSize(),
                                    fh.getCompressedSize(),
                                    fh.getLastModifiedTimeEpoch() > 0 ? Instant.ofEpochMilli(fh.getLastModifiedTimeEpoch()) : null,
                                    fh.isEncrypted()
                            ));
                        }
                    }
                }
                case TAR -> {
                    try (InputStream is = new BufferedInputStream(Files.newInputStream(archivePath));
                         TarArchiveInputStream tais = new TarArchiveInputStream(is)) {
                        readStreamEntries(tais, list);
                    }
                }
                case TAR_GZ -> {
                    try (InputStream is = new BufferedInputStream(Files.newInputStream(archivePath));
                         GzipCompressorInputStream gzis = new GzipCompressorInputStream(is);
                         TarArchiveInputStream tais = new TarArchiveInputStream(gzis)) {
                        readStreamEntries(tais, list);
                    }
                }
                case GZIP -> {
                    String innerName = stripSuffix(archivePath.getFileName().toString(), ".gz");
                    list.add(new ArchiveEntryInfo(innerName, false, -1, Files.size(archivePath), Files.getLastModifiedTime(archivePath).toInstant(), false));
                }
                case BZIP2 -> {
                    String innerName = stripSuffix(archivePath.getFileName().toString(), ".bz2");
                    list.add(new ArchiveEntryInfo(innerName, false, -1, Files.size(archivePath), Files.getLastModifiedTime(archivePath).toInstant(), false));
                }
                case SEVEN_Z -> {
                    try (SevenZFile sz = SevenZFile.builder().setPath(archivePath).get()) {
                        SevenZArchiveEntry entry;
                        while ((entry = sz.getNextEntry()) != null) {
                            list.add(new ArchiveEntryInfo(
                                    entry.getName(),
                                    entry.isDirectory(),
                                    entry.getSize(),
                                    -1,
                                    entry.getLastModifiedDate() != null ? entry.getLastModifiedDate().toInstant() : null,
                                    false
                            ));
                        }
                    }
                }
            }
        } catch (IOException e) {
            throw new FilePilotException("Failed to inspect archive '" + archivePath.getFileName() + "': " + e.getMessage(), e);
        }
        return list;
    }

    public void createArchive(List<Path> inputs,
                              Path outputArchive,
                              ArchiveFormat format,
                              CompressionPreset preset,
                              char[] zipPassword,
                              BiConsumer<Integer, Integer> progress,
                              AtomicBoolean cancelled) {
        if (inputs == null || inputs.isEmpty()) {
            throw new FilePilotException("No input files selected for archive creation");
        }
        try {
            if (outputArchive.getParent() != null) {
                Files.createDirectories(outputArchive.getParent());
            }
            List<PathEntry> flattened = collectInputEntries(inputs);
            int total = Math.max(1, flattened.size());

            switch (format) {
                case ZIP -> createZip(inputs, outputArchive, preset, zipPassword, flattened, progress, total, cancelled);
                case TAR -> createTar(outputArchive, flattened, progress, total, cancelled, false);
                case TAR_GZ -> createTar(outputArchive, flattened, progress, total, cancelled, true);
                case GZIP -> createSingleCompressed(inputs.get(0), outputArchive, true, cancelled);
                case BZIP2 -> createSingleCompressed(inputs.get(0), outputArchive, false, cancelled);
                case SEVEN_Z -> createSevenZ(outputArchive, flattened, progress, total, cancelled);
            }
        } catch (OperationCancelledException e) {
            try { Files.deleteIfExists(outputArchive); } catch (IOException ignored) {}
            throw e;
        } catch (IOException e) {
            throw new FilePilotException("Failed to create archive: " + e.getMessage(), e);
        }
    }

    public void extractArchive(Path archivePath,
                               Path destinationDir,
                               Set<String> selectedEntryNames,
                               char[] password,
                               BiConsumer<Integer, Integer> progress,
                               AtomicBoolean cancelled) {
        ArchiveFormat fmt = detectFormat(archivePath);
        try {
            Files.createDirectories(destinationDir);
            switch (fmt) {
                case ZIP -> extractZip(archivePath, destinationDir, selectedEntryNames, password, progress, cancelled);
                case TAR -> {
                    try (InputStream is = new BufferedInputStream(Files.newInputStream(archivePath));
                         TarArchiveInputStream tais = new TarArchiveInputStream(is)) {
                        extractArchiveStream(tais, destinationDir, selectedEntryNames, progress, cancelled);
                    }
                }
                case TAR_GZ -> {
                    try (InputStream is = new BufferedInputStream(Files.newInputStream(archivePath));
                         GzipCompressorInputStream gzis = new GzipCompressorInputStream(is);
                         TarArchiveInputStream tais = new TarArchiveInputStream(gzis)) {
                        extractArchiveStream(tais, destinationDir, selectedEntryNames, progress, cancelled);
                    }
                }
                case GZIP -> {
                    String outName = stripSuffix(archivePath.getFileName().toString(), ".gz");
                    Path target = PathSecurityUtils.resolveSafeArchiveEntry(destinationDir, outName);
                    try (InputStream is = new BufferedInputStream(Files.newInputStream(archivePath));
                         GzipCompressorInputStream gzis = new GzipCompressorInputStream(is);
                         OutputStream out = Files.newOutputStream(target)) {
                        copyStream(gzis, out, cancelled);
                    }
                    if (progress != null) progress.accept(1, 1);
                }
                case BZIP2 -> {
                    String outName = stripSuffix(archivePath.getFileName().toString(), ".bz2");
                    Path target = PathSecurityUtils.resolveSafeArchiveEntry(destinationDir, outName);
                    try (InputStream is = new BufferedInputStream(Files.newInputStream(archivePath));
                         BZip2CompressorInputStream bzis = new BZip2CompressorInputStream(is);
                         OutputStream out = Files.newOutputStream(target)) {
                        copyStream(bzis, out, cancelled);
                    }
                    if (progress != null) progress.accept(1, 1);
                }
                case SEVEN_Z -> extractSevenZ(archivePath, destinationDir, selectedEntryNames, progress, cancelled);
            }
        } catch (OperationCancelledException e) {
            throw e;
        } catch (IOException e) {
            throw new FilePilotException("Failed to extract archive: " + e.getMessage(), e);
        }
    }

    public void addFilesToZip(Path zipPath, List<Path> filesToAdd, char[] password) {
        try (ZipFile zf = password != null && password.length > 0
                ? new ZipFile(zipPath.toFile(), password)
                : new ZipFile(zipPath.toFile())) {
            ZipParameters params = new ZipParameters();
            if (password != null && password.length > 0) {
                params.setEncryptFiles(true);
                params.setEncryptionMethod(EncryptionMethod.AES);
            }
            for (Path p : filesToAdd) {
                if (Files.isDirectory(p)) {
                    zf.addFolder(p.toFile(), params);
                } else {
                    zf.addFile(p.toFile(), params);
                }
            }
        } catch (IOException e) {
            throw new FilePilotException("Failed to add files to ZIP: " + e.getMessage(), e);
        }
    }

    public void removeEntriesFromZip(Path zipPath, List<String> entryNames, char[] password) {
        try (ZipFile zf = password != null && password.length > 0
                ? new ZipFile(zipPath.toFile(), password)
                : new ZipFile(zipPath.toFile())) {
            zf.removeFiles(entryNames);
        } catch (IOException e) {
            throw new FilePilotException("Failed to remove entries from ZIP: " + e.getMessage(), e);
        }
    }

    public void renameEntryInZip(Path zipPath, String oldEntryName, String newEntryName, char[] password) {
        try (ZipFile zf = password != null && password.length > 0
                ? new ZipFile(zipPath.toFile(), password)
                : new ZipFile(zipPath.toFile())) {
            zf.renameFile(oldEntryName, newEntryName);
        } catch (IOException e) {
            throw new FilePilotException("Failed to rename entry in ZIP: " + e.getMessage(), e);
        }
    }

    public IntegrityReport verifyIntegrity(Path archivePath, char[] password) {
        ArchiveFormat fmt = detectFormat(archivePath);
        int count = 0;
        byte[] buf = new byte[32 * 1024];
        try {
            switch (fmt) {
                case ZIP -> {
                    try (ZipFile zf = password != null && password.length > 0
                            ? new ZipFile(archivePath.toFile(), password)
                            : new ZipFile(archivePath.toFile())) {
                        if (!zf.isValidZipFile()) {
                            return new IntegrityReport(false, 0, "Invalid ZIP structure.");
                        }
                        for (FileHeader fh : zf.getFileHeaders()) {
                            if (!fh.isDirectory()) {
                                try (InputStream in = zf.getInputStream(fh)) {
                                    while (in.read(buf) != -1) {
                                        // drain stream to verify CRC
                                    }
                                }
                            }
                            count++;
                        }
                    }
                }
                case TAR -> {
                    try (TarArchiveInputStream tais = new TarArchiveInputStream(new BufferedInputStream(Files.newInputStream(archivePath)))) {
                        while (tais.getNextEntry() != null) {
                            while (tais.read(buf) != -1) {}
                            count++;
                        }
                    }
                }
                case TAR_GZ -> {
                    try (TarArchiveInputStream tais = new TarArchiveInputStream(new GzipCompressorInputStream(new BufferedInputStream(Files.newInputStream(archivePath))))) {
                        while (tais.getNextEntry() != null) {
                            while (tais.read(buf) != -1) {}
                            count++;
                        }
                    }
                }
                case GZIP -> {
                    try (GzipCompressorInputStream gzis = new GzipCompressorInputStream(new BufferedInputStream(Files.newInputStream(archivePath)))) {
                        while (gzis.read(buf) != -1) {}
                        count = 1;
                    }
                }
                case BZIP2 -> {
                    try (BZip2CompressorInputStream bzis = new BZip2CompressorInputStream(new BufferedInputStream(Files.newInputStream(archivePath)))) {
                        while (bzis.read(buf) != -1) {}
                        count = 1;
                    }
                }
                case SEVEN_Z -> {
                    try (SevenZFile sz = SevenZFile.builder().setPath(archivePath).get()) {
                        SevenZArchiveEntry entry;
                        while ((entry = sz.getNextEntry()) != null) {
                            if (!entry.isDirectory()) {
                                while (sz.read(buf) != -1) {}
                            }
                            count++;
                        }
                    }
                }
            }
            return new IntegrityReport(true, count, "Archive integrity verified (" + count + " entries checked).");
        } catch (Exception e) {
            return new IntegrityReport(false, count, "Integrity check failed: " + e.getMessage());
        }
    }

    // --- Internal Helpers ---

    private record PathEntry(Path path, String archiveEntryName, boolean directory) {
    }

    private List<PathEntry> collectInputEntries(List<Path> inputs) throws IOException {
        List<PathEntry> result = new ArrayList<>();
        for (Path input : inputs) {
            Path abs = input.toAbsolutePath().normalize();
            Path baseParent = abs.getParent() != null ? abs.getParent() : abs;
            if (Files.isDirectory(abs)) {
                Files.walkFileTree(abs, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                        String rel = baseParent.relativize(dir).toString().replace('\\', '/') + "/";
                        result.add(new PathEntry(dir, rel, true));
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        String rel = baseParent.relativize(file).toString().replace('\\', '/');
                        result.add(new PathEntry(file, rel, false));
                        return FileVisitResult.CONTINUE;
                    }
                });
            } else {
                result.add(new PathEntry(abs, abs.getFileName().toString(), false));
            }
        }
        return result;
    }

    private void createZip(List<Path> inputs,
                           Path outputArchive,
                           CompressionPreset preset,
                           char[] zipPassword,
                           List<PathEntry> flattened,
                           BiConsumer<Integer, Integer> progress,
                           int total,
                           AtomicBoolean cancelled) throws IOException {
        if (zipPassword != null && zipPassword.length > 0) {
            try (ZipFile zf = new ZipFile(outputArchive.toFile(), zipPassword)) {
                ZipParameters params = new ZipParameters();
                params.setEncryptFiles(true);
                params.setEncryptionMethod(EncryptionMethod.AES);
                params.setCompressionLevel(switch (preset) {
                    case STORE -> CompressionLevel.NO_COMPRESSION;
                    case FAST -> CompressionLevel.FASTEST;
                    case NORMAL -> CompressionLevel.NORMAL;
                    case BEST -> CompressionLevel.MAXIMUM;
                });
                int idx = 0;
                for (Path input : inputs) {
                    checkCancel(cancelled);
                    if (Files.isDirectory(input)) {
                        zf.addFolder(input.toFile(), params);
                    } else {
                        zf.addFile(input.toFile(), params);
                    }
                    idx++;
                    if (progress != null) progress.accept(idx, inputs.size());
                }
            }
            return;
        }

        int level = switch (preset) {
            case STORE -> Deflater.NO_COMPRESSION;
            case FAST -> Deflater.BEST_SPEED;
            case NORMAL -> Deflater.DEFAULT_COMPRESSION;
            case BEST -> Deflater.BEST_COMPRESSION;
        };
        try (ZipArchiveOutputStream zos = new ZipArchiveOutputStream(new BufferedOutputStream(Files.newOutputStream(outputArchive)))) {
            zos.setLevel(level);
            for (int i = 0; i < flattened.size(); i++) {
                checkCancel(cancelled);
                PathEntry pe = flattened.get(i);
                ZipArchiveEntry entry = new ZipArchiveEntry(pe.path(), pe.archiveEntryName());
                zos.putArchiveEntry(entry);
                if (!pe.directory()) {
                    try (InputStream in = Files.newInputStream(pe.path())) {
                        copyStream(in, zos, cancelled);
                    }
                }
                zos.closeArchiveEntry();
                if (progress != null) progress.accept(i + 1, total);
            }
        }
    }

    private void createTar(Path outputArchive,
                           List<PathEntry> flattened,
                           BiConsumer<Integer, Integer> progress,
                           int total,
                           AtomicBoolean cancelled,
                           boolean gzip) throws IOException {
        OutputStream baseOut = new BufferedOutputStream(Files.newOutputStream(outputArchive));
        OutputStream wrapped = gzip ? new GzipCompressorOutputStream(baseOut) : baseOut;
        try (TarArchiveOutputStream tos = new TarArchiveOutputStream(wrapped)) {
            tos.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
            tos.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX);
            for (int i = 0; i < flattened.size(); i++) {
                checkCancel(cancelled);
                PathEntry pe = flattened.get(i);
                TarArchiveEntry entry = new TarArchiveEntry(pe.path(), pe.archiveEntryName());
                tos.putArchiveEntry(entry);
                if (!pe.directory()) {
                    try (InputStream in = Files.newInputStream(pe.path())) {
                        copyStream(in, tos, cancelled);
                    }
                }
                tos.closeArchiveEntry();
                if (progress != null) progress.accept(i + 1, total);
            }
        }
    }

    private void createSingleCompressed(Path inputFile, Path outputArchive, boolean gzip, AtomicBoolean cancelled) throws IOException {
        if (Files.isDirectory(inputFile)) {
            throw new FilePilotException("GZIP/BZIP2 compresses a single file. Use TAR.GZ or ZIP for folders.");
        }
        try (InputStream in = new BufferedInputStream(Files.newInputStream(inputFile));
             OutputStream rawOut = new BufferedOutputStream(Files.newOutputStream(outputArchive));
             OutputStream compOut = gzip ? new GzipCompressorOutputStream(rawOut) : new BZip2CompressorOutputStream(rawOut)) {
            copyStream(in, compOut, cancelled);
        }
    }

    private void createSevenZ(Path outputArchive,
                              List<PathEntry> flattened,
                              BiConsumer<Integer, Integer> progress,
                              int total,
                              AtomicBoolean cancelled) throws IOException {
        try (SevenZOutputFile szOut = new SevenZOutputFile(outputArchive.toFile())) {
            byte[] buf = new byte[64 * 1024];
            for (int i = 0; i < flattened.size(); i++) {
                checkCancel(cancelled);
                PathEntry pe = flattened.get(i);
                SevenZArchiveEntry entry = szOut.createArchiveEntry(pe.path(), pe.archiveEntryName());
                szOut.putArchiveEntry(entry);
                if (!pe.directory()) {
                    try (InputStream in = Files.newInputStream(pe.path())) {
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            checkCancel(cancelled);
                            szOut.write(buf, 0, n);
                        }
                    }
                }
                szOut.closeArchiveEntry();
                if (progress != null) progress.accept(i + 1, total);
            }
        }
    }

    private void extractZip(Path archivePath,
                            Path destinationDir,
                            Set<String> selectedEntryNames,
                            char[] password,
                            BiConsumer<Integer, Integer> progress,
                            AtomicBoolean cancelled) throws IOException {
        try (ZipFile zf = password != null && password.length > 0
                ? new ZipFile(archivePath.toFile(), password)
                : new ZipFile(archivePath.toFile())) {
            List<FileHeader> headers = zf.getFileHeaders();
            int total = Math.max(1, headers.size());
            int count = 0;
            for (FileHeader fh : headers) {
                checkCancel(cancelled);
                count++;
                if (selectedEntryNames != null && !selectedEntryNames.isEmpty() && !selectedEntryNames.contains(fh.getFileName())) {
                    continue;
                }
                Path safeTarget = PathSecurityUtils.resolveSafeArchiveEntry(destinationDir, fh.getFileName());
                if (fh.isDirectory()) {
                    Files.createDirectories(safeTarget);
                } else {
                    if (safeTarget.getParent() != null) {
                        Files.createDirectories(safeTarget.getParent());
                    }
                    try (InputStream in = zf.getInputStream(fh);
                         OutputStream out = new BufferedOutputStream(Files.newOutputStream(safeTarget))) {
                        copyStream(in, out, cancelled);
                    }
                }
                if (progress != null) progress.accept(count, total);
            }
        }
    }

    private void extractArchiveStream(ArchiveInputStream<?> ais,
                                      Path destinationDir,
                                      Set<String> selectedEntryNames,
                                      BiConsumer<Integer, Integer> progress,
                                      AtomicBoolean cancelled) throws IOException {
        ArchiveEntry entry;
        int count = 0;
        while ((entry = ais.getNextEntry()) != null) {
            checkCancel(cancelled);
            count++;
            if (selectedEntryNames != null && !selectedEntryNames.isEmpty() && !selectedEntryNames.contains(entry.getName())) {
                continue;
            }
            Path safeTarget = PathSecurityUtils.resolveSafeArchiveEntry(destinationDir, entry.getName());
            if (entry.isDirectory()) {
                Files.createDirectories(safeTarget);
            } else {
                if (safeTarget.getParent() != null) {
                    Files.createDirectories(safeTarget.getParent());
                }
                try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(safeTarget))) {
                    copyStream(ais, out, cancelled);
                }
            }
            if (progress != null) progress.accept(count, count);
        }
    }

    private void extractSevenZ(Path archivePath,
                               Path destinationDir,
                               Set<String> selectedEntryNames,
                               BiConsumer<Integer, Integer> progress,
                               AtomicBoolean cancelled) throws IOException {
        try (SevenZFile sz = SevenZFile.builder().setPath(archivePath).get()) {
            SevenZArchiveEntry entry;
            byte[] buf = new byte[64 * 1024];
            int count = 0;
            while ((entry = sz.getNextEntry()) != null) {
                checkCancel(cancelled);
                count++;
                if (selectedEntryNames != null && !selectedEntryNames.isEmpty() && !selectedEntryNames.contains(entry.getName())) {
                    continue;
                }
                Path safeTarget = PathSecurityUtils.resolveSafeArchiveEntry(destinationDir, entry.getName());
                if (entry.isDirectory()) {
                    Files.createDirectories(safeTarget);
                } else {
                    if (safeTarget.getParent() != null) {
                        Files.createDirectories(safeTarget.getParent());
                    }
                    try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(safeTarget))) {
                        int n;
                        while ((n = sz.read(buf)) > 0) {
                            checkCancel(cancelled);
                            out.write(buf, 0, n);
                        }
                    }
                }
                if (progress != null) progress.accept(count, count);
            }
        }
    }

    private void readStreamEntries(ArchiveInputStream<?> ais, List<ArchiveEntryInfo> list) throws IOException {
        ArchiveEntry entry;
        while ((entry = ais.getNextEntry()) != null) {
            list.add(new ArchiveEntryInfo(
                    entry.getName(),
                    entry.isDirectory(),
                    entry.getSize(),
                    -1,
                    entry.getLastModifiedDate() != null ? entry.getLastModifiedDate().toInstant() : null,
                    false
            ));
        }
    }

    private void copyStream(InputStream in, OutputStream out, AtomicBoolean cancelled) throws IOException {
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) != -1) {
            checkCancel(cancelled);
            out.write(buf, 0, n);
        }
    }

    private void checkCancel(AtomicBoolean cancelled) {
        if ((cancelled != null && cancelled.get()) || Thread.currentThread().isInterrupted()) {
            throw new OperationCancelledException("Archive operation cancelled");
        }
    }

    private String stripSuffix(String name, String suffix) {
        if (name.toLowerCase(Locale.ROOT).endsWith(suffix)) {
            return name.substring(0, name.length() - suffix.length());
        }
        return name + ".out";
    }
}
