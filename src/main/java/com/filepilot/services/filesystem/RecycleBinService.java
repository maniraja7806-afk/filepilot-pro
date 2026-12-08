package com.filepilot.services.filesystem;

import com.filepilot.exceptions.FilePilotException;
import com.sun.jna.platform.win32.Shell32;
import com.sun.jna.platform.win32.ShellAPI;
import com.sun.jna.platform.win32.WinDef;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Windows Recycle Bin management via JNA Shell32 SHFileOperation and PowerShell Shell.Application COM bridge.
 */
public class RecycleBinService {

    private static final Logger LOG = LoggerFactory.getLogger(RecycleBinService.class);

    public record RecycleBinItem(
            String name,
            String originalLocation,
            String deletedDate,
            String sizeText,
            String itemType,
            String fullPath
    ) {
    }

    /**
     * Moves one or more files/folders to the Windows Recycle Bin safely using Shell32 SHFileOperation.
     */
    public void moveToRecycleBin(List<Path> paths) {
        if (paths == null || paths.isEmpty()) {
            return;
        }
        StringBuilder doubleNullList = new StringBuilder();
        for (Path p : paths) {
            doubleNullList.append(p.toAbsolutePath().normalize()).append('\0');
        }
        doubleNullList.append('\0');

        ShellAPI.SHFILEOPSTRUCT op = new ShellAPI.SHFILEOPSTRUCT();
        op.wFunc = ShellAPI.FO_DELETE;
        op.pFrom = doubleNullList.toString();
        op.fFlags = (short) (ShellAPI.FOF_ALLOWUNDO | ShellAPI.FOF_NOCONFIRMATION | ShellAPI.FOF_SILENT | ShellAPI.FOF_NOERRORUI);

        int result = Shell32.INSTANCE.SHFileOperation(op);
        if (result != 0 || op.fAnyOperationsAborted) {
            throw new FilePilotException("Failed to move item(s) to Windows Recycle Bin (Shell error code " + result + ")");
        }
        LOG.info("Moved {} item(s) to Windows Recycle Bin", paths.size());
    }

    /**
     * Lists accessible items inside the Windows Recycle Bin using Shell.Application NameSpace(10).
     */
    public List<RecycleBinItem> listRecycleBinItems() {
        List<RecycleBinItem> items = new ArrayList<>();
        String script = """
                $shell = New-Object -ComObject Shell.Application
                $rb = $shell.NameSpace(10)
                if ($rb -ne $null) {
                    foreach ($item in $rb.Items()) {
                        $name = $rb.GetDetailsOf($item, 0) -replace "`t|`r|`n", " "
                        $orig = $rb.GetDetailsOf($item, 1) -replace "`t|`r|`n", " "
                        $delDate = $rb.GetDetailsOf($item, 2) -replace "`t|`r|`n", " "
                        $size = $rb.GetDetailsOf($item, 3) -replace "`t|`r|`n", " "
                        $type = $rb.GetDetailsOf($item, 4) -replace "`t|`r|`n", " "
                        $path = $item.Path -replace "`t|`r|`n", " "
                        Write-Output "$name`t$orig`t$delDate`t$size`t$type`t$path"
                    }
                }
                """;
        try {
            ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script);
            pb.redirectErrorStream(true);
            Process proc = pb.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String[] parts = line.split("\t", -1);
                    if (parts.length >= 6 && !parts[0].isBlank()) {
                        items.add(new RecycleBinItem(parts[0], parts[1], parts[2], parts[3], parts[4], parts[5]));
                    }
                }
            }
            proc.waitFor();
        } catch (Exception e) {
            LOG.warn("Unable to enumerate Windows Recycle Bin items", e);
        }
        return items;
    }

    /**
     * Attempts to restore a Recycle Bin item by its Shell path via the 'Restore' verb.
     */
    public boolean restoreItem(String shellItemPath) {
        if (shellItemPath == null || shellItemPath.isBlank()) {
            return false;
        }
        String escaped = shellItemPath.replace("'", "''");
        String script = String.format("""
                $shell = New-Object -ComObject Shell.Application
                $rb = $shell.NameSpace(10)
                $target = $rb.Items() | Where-Object { $_.Path -eq '%s' } | Select-Object -First 1
                if ($target -ne $null) {
                    $verb = $target.Verbs() | Where-Object { $_.Name -match 'Restore' } | Select-Object -First 1
                    if ($verb -ne $null) {
                        $verb.DoIt()
                        Write-Output 'RESTORED'
                    }
                }
                """, escaped);
        try {
            ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script);
            Process proc = pb.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.contains("RESTORED")) {
                        return true;
                    }
                }
            }
            proc.waitFor();
        } catch (Exception e) {
            LOG.error("Failed to restore item from Recycle Bin: {}", shellItemPath, e);
        }
        return false;
    }

    /**
     * Empties the Windows Recycle Bin using Shell32 SHEmptyRecycleBinW (requires prior user confirmation in UI).
     */
    public void emptyRecycleBin() {
        int hr = Shell32.INSTANCE.SHEmptyRecycleBin(null, null,
                0x00000001 | 0x00000002 | 0x00000004);
        // S_OK (0) or S_FALSE / E_UNEXPECTED when already empty
        if (hr != 0 && hr != 1 && hr != -2147418113) {
            throw new FilePilotException("Failed to empty Recycle Bin (HRESULT " + hr + ")");
        }
        LOG.info("Emptied Windows Recycle Bin");
    }

    public void openWindowsRecycleBin() {
        try {
            new ProcessBuilder("explorer.exe", "shell:RecycleBinFolder").start();
        } catch (Exception e) {
            throw new FilePilotException("Failed to open Windows Recycle Bin", e);
        }
    }
}
