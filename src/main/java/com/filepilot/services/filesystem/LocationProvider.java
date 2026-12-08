package com.filepilot.services.filesystem;

import com.filepilot.models.DriveInfo;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Location provider abstraction supporting local drives, removable drives,
 * mapped network drives, UNC shares, and optional authenticated cloud providers.
 */
public interface LocationProvider {

    String getProviderId();

    String getDisplayName();

    boolean isConnected();

    List<DriveInfo> listRoots();

    Map<String, Path> getKnownFolders();
}
