package com.filepilot;

import com.filepilot.database.DatabaseManager;
import com.filepilot.exceptions.VaultException;
import com.filepilot.repositories.SettingsRepository;
import com.filepilot.services.security.VaultService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class VaultServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void testVaultPasswordHashingAndAesGcmRoundTrip() throws IOException {
        DatabaseManager db = new DatabaseManager(tempDir.resolve("vault.db"));
        SettingsRepository settings = new SettingsRepository(db);
        Path vaultDir = tempDir.resolve("vaultStore");
        VaultService vault = new VaultService(settings, vaultDir);

        assertFalse(vault.isVaultInitialized());
        vault.initializeVaultPassword("StrongPass#2026".toCharArray());
        assertTrue(vault.isVaultInitialized());
        assertTrue(vault.verifyVaultPassword("StrongPass#2026".toCharArray()));
        assertFalse(vault.verifyVaultPassword("WrongPass".toCharArray()));

        // Verify password is never stored in plain text
        String stored = settings.get("vault_password_verifier").orElse("");
        assertFalse(stored.contains("StrongPass#2026"));

        Path secret = Files.writeString(tempDir.resolve("secret.txt"), "Confidential FilePilot Data");
        Path encrypted = vaultDir.resolve("secret.txt.fpvault");
        vault.encryptFile(secret, encrypted, "StrongPass#2026".toCharArray());
        assertTrue(Files.exists(encrypted));

        Path outDir = Files.createDirectory(tempDir.resolve("decrypted"));
        assertThrows(VaultException.class, () ->
                vault.decryptFile(encrypted, outDir, "WrongPassword".toCharArray()));

        Path restored = vault.decryptFile(encrypted, outDir, "StrongPass#2026".toCharArray());
        assertEquals("Confidential FilePilot Data", Files.readString(restored));
    }
}
