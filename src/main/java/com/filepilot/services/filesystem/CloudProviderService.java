package com.filepilot.services.filesystem;

import com.filepilot.repositories.SettingsRepository;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Honest cloud & network provider architecture.
 * Detects real local sync folders (OneDrive / Google Drive / Dropbox) when installed,
 * and provides official OAuth2 / API configuration state without ever faking cloud connectivity.
 */
public class CloudProviderService {

    public enum CloudVendor {
        GOOGLE_DRIVE("Google Drive", "https://accounts.google.com/o/oauth2/v2/auth", "https://www.googleapis.com/drive/v3"),
        ONEDRIVE("Microsoft OneDrive", "https://login.microsoftonline.com/common/oauth2/v2.0/authorize", "https://graph.microsoft.com/v1.0"),
        DROPBOX("Dropbox", "https://www.dropbox.com/oauth2/authorize", "https://api.dropboxapi.com/2");

        private final String displayName;
        private final String oauthAuthorizeEndpoint;
        private final String apiBaseUrl;

        CloudVendor(String displayName, String oauthAuthorizeEndpoint, String apiBaseUrl) {
            this.displayName = displayName;
            this.oauthAuthorizeEndpoint = oauthAuthorizeEndpoint;
            this.apiBaseUrl = apiBaseUrl;
        }

        public String getDisplayName() { return displayName; }
        public String getOauthAuthorizeEndpoint() { return oauthAuthorizeEndpoint; }
        public String getApiBaseUrl() { return apiBaseUrl; }
    }

    public record CloudAccountStatus(
            CloudVendor vendor,
            boolean authenticated,
            String clientId,
            Path detectedLocalSyncFolder,
            String statusMessage
    ) {
    }

    private final SettingsRepository settingsRepo;

    public CloudProviderService(SettingsRepository settingsRepo) {
        this.settingsRepo = settingsRepo;
    }

    public List<CloudAccountStatus> getProviderStatuses() {
        List<CloudAccountStatus> list = new ArrayList<>();
        for (CloudVendor v : CloudVendor.values()) {
            String clientId = settingsRepo.get("cloud_client_id_" + v.name()).orElse("");
            String tokenPresent = settingsRepo.get("cloud_auth_connected_" + v.name()).orElse("false");
            boolean authenticated = Boolean.parseBoolean(tokenPresent) && !clientId.isBlank();
            Path localSync = detectLocalSyncFolder(v);
            String msg = authenticated
                    ? "OAuth2 configured"
                    : "Not connected (requires official OAuth2 Client ID & user authorization)";
            list.add(new CloudAccountStatus(v, authenticated, clientId, localSync, msg));
        }
        return list;
    }

    public void saveClientId(CloudVendor vendor, String clientId) {
        settingsRepo.set("cloud_client_id_" + vendor.name(), clientId == null ? "" : clientId.trim());
    }

    public void disconnect(CloudVendor vendor) {
        settingsRepo.set("cloud_auth_connected_" + vendor.name(), "false");
    }

    public Path detectLocalSyncFolder(CloudVendor vendor) {
        String userHome = System.getProperty("user.home");
        List<Path> candidates = switch (vendor) {
            case ONEDRIVE -> List.of(
                    Paths.get(userHome, "OneDrive"),
                    Paths.get(userHome, "OneDrive - Personal")
            );
            case GOOGLE_DRIVE -> List.of(
                    Paths.get(userHome, "Google Drive"),
                    Paths.get(userHome, "My Drive")
            );
            case DROPBOX -> List.of(
                    Paths.get(userHome, "Dropbox")
            );
        };
        for (Path p : candidates) {
            if (Files.exists(p) && Files.isDirectory(p)) {
                return p;
            }
        }
        return null;
    }
}
