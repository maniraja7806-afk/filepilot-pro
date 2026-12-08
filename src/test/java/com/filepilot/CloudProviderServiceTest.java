package com.filepilot;

import com.filepilot.database.DatabaseManager;
import com.filepilot.repositories.SettingsRepository;
import com.filepilot.services.filesystem.CloudProviderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class CloudProviderServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void testCloudProviderHonestAuthStatus() {
        DatabaseManager db = new DatabaseManager(tempDir.resolve("cloud.db"));
        CloudProviderService svc = new CloudProviderService(new SettingsRepository(db));

        var statuses = svc.getProviderStatuses();
        assertEquals(3, statuses.size());
        assertTrue(statuses.stream().noneMatch(CloudProviderService.CloudAccountStatus::authenticated));

        svc.saveClientId(CloudProviderService.CloudVendor.GOOGLE_DRIVE, "my-client-id");
        var updated = svc.getProviderStatuses().stream()
                .filter(s -> s.vendor() == CloudProviderService.CloudVendor.GOOGLE_DRIVE)
                .findFirst().orElseThrow();
        assertEquals("my-client-id", updated.clientId());
        assertFalse(updated.authenticated()); // Still not authenticated without real OAuth flow
    }
}
