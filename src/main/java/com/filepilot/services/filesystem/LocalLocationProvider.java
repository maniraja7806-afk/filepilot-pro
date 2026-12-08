package com.filepilot.services.filesystem;

import com.filepilot.models.DriveInfo;
import oshi.SystemInfo;
import oshi.software.os.OSFileStore;

import javax.swing.filechooser.FileSystemView;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Discovers real Windows local disks, removable/external drives, mapped network drives,
 * and standard Windows user folders using Java NIO, Swing FileSystemView, and OSHI.
 */
public class LocalLocationProvider implements LocationProvider {

    private final SystemInfo systemInfo = new SystemInfo();

    @Override
    public String getProviderId() {
        return "local-windows";
    }

    @Override
    public String getDisplayName() {
        return "This PC";
    }

    @Override
    public boolean isConnected() {
        return true;
    }

    @Override
    public Map<String, Path> getKnownFolders() {
        Map<String, Path> map = new LinkedHashMap<>();
        Path home = Paths.get(System.getProperty("user.home")).toAbsolutePath().normalize();
        map.put("Home", home);
        addIfExists(map, "Desktop", home.resolve("Desktop"));
        addIfExists(map, "Downloads", home.resolve("Downloads"));
        addIfExists(map, "Documents", home.resolve("Documents"));
        addIfExists(map, "Pictures", home.resolve("Pictures"));
        addIfExists(map, "Videos", home.resolve("Videos"));
        addIfExists(map, "Music", home.resolve("Music"));
        return map;
    }

    private void addIfExists(Map<String, Path> map, String label, Path p) {
        if (Files.exists(p) && Files.isDirectory(p)) {
            map.put(label, p);
        }
    }

    @Override
    public List<DriveInfo> listRoots() {
        List<DriveInfo> drives = new ArrayList<>();
        FileSystemView fsv = FileSystemView.getFileSystemView();
        List<OSFileStore> stores = List.of();
        try {
            stores = systemInfo.getOperatingSystem().getFileSystem().getFileStores();
        } catch (Exception ignored) {
        }

        File[] roots = File.listRoots();
        if (roots == null) {
            return drives;
        }
        for (File root : roots) {
            Path rootPath = root.toPath();
            String sysDesc = "";
            String displayName = root.getAbsolutePath();
            try {
                sysDesc = fsv.getSystemTypeDescription(root);
                String fsvName = fsv.getSystemDisplayName(root);
                if (fsvName != null && !fsvName.isBlank()) {
                    displayName = fsvName;
                }
            } catch (Exception ignored) {
            }

            OSFileStore matchedStore = findMatchingStore(stores, root.getAbsolutePath());
            long total = matchedStore != null && matchedStore.getTotalSpace() > 0
                    ? matchedStore.getTotalSpace() : root.getTotalSpace();
            long usable = matchedStore != null && matchedStore.getUsableSpace() >= 0
                    ? matchedStore.getUsableSpace() : root.getUsableSpace();
            String fsType = matchedStore != null ? matchedStore.getType() : "";

            DriveInfo.DriveCategory category = classifyDrive(sysDesc, matchedStore, fsv, root);
            drives.add(new DriveInfo(
                    root.getAbsolutePath(),
                    displayName,
                    rootPath,
                    category,
                    total,
                    usable,
                    fsType
            ));
        }
        return drives;
    }

    private OSFileStore findMatchingStore(List<OSFileStore> stores, String rootPath) {
        String normRoot = rootPath.toUpperCase(Locale.ROOT);
        for (OSFileStore store : stores) {
            String mount = store.getMount();
            if (mount != null && mount.toUpperCase(Locale.ROOT).startsWith(normRoot.substring(0, Math.min(2, normRoot.length())))) {
                return store;
            }
        }
        return null;
    }

    private DriveInfo.DriveCategory classifyDrive(String sysDesc, OSFileStore store, FileSystemView fsv, File root) {
        String combined = ((sysDesc == null ? "" : sysDesc) + " " + (store != null ? store.getDescription() : ""))
                .toLowerCase(Locale.ROOT);
        if (combined.contains("network") || combined.contains("remote") || combined.contains("smb") || combined.contains("cifs")) {
            return DriveInfo.DriveCategory.NETWORK_DRIVE;
        }
        if (combined.contains("cd") || combined.contains("dvd") || combined.contains("optical")) {
            return DriveInfo.DriveCategory.OPTICAL;
        }
        if (combined.contains("removable") || combined.contains("usb") || combined.contains("flash") || combined.contains("external")) {
            return DriveInfo.DriveCategory.EXTERNAL_DRIVE;
        }
        try {
            if (fsv.isFloppyDrive(root)) {
                return DriveInfo.DriveCategory.EXTERNAL_DRIVE;
            }
        } catch (Exception ignored) {
        }
        return DriveInfo.DriveCategory.LOCAL_DISK;
    }

    public oshi.hardware.HardwareAbstractionLayer getHardware() {
        return systemInfo.getHardware();
    }

    public oshi.software.os.OperatingSystem getOperatingSystem() {
        return systemInfo.getOperatingSystem();
    }
}
