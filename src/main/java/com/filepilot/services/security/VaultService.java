package com.filepilot.services.security;

import com.filepilot.exceptions.VaultException;
import com.filepilot.repositories.SettingsRepository;

import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.CipherOutputStream;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;

/**
 * Authenticated file encryption (AES-256-GCM + PBKDF2WithHmacSHA256) and
 * password-protected local vault. Never stores passwords in plain text.
 */
public class VaultService {

    private static final byte[] MAGIC = {'F', 'P', 'V', '1'};
    private static final int SALT_LEN = 16;
    private static final int IV_LEN = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int PBKDF2_ITERATIONS = 150_000;
    private static final int KEY_BITS = 256;

    private static final String VAULT_VERIFIER_KEY = "vault_password_verifier";

    private final SettingsRepository settingsRepo;
    private final Path vaultDirectory;
    private final SecureRandom secureRandom = new SecureRandom();

    public VaultService(SettingsRepository settingsRepo) {
        this(settingsRepo, Paths.get(System.getProperty("user.home"), ".filepilot-pro", "vault"));
    }

    public VaultService(SettingsRepository settingsRepo, Path vaultDirectory) {
        this.settingsRepo = settingsRepo;
        this.vaultDirectory = vaultDirectory.toAbsolutePath().normalize();
    }

    public Path getVaultDirectory() {
        return vaultDirectory;
    }

    public boolean isVaultInitialized() {
        return settingsRepo.get(VAULT_VERIFIER_KEY).isPresent();
    }

    public void initializeVaultPassword(char[] masterPassword) {
        if (masterPassword == null || masterPassword.length < 6) {
            throw new VaultException("Master password must be at least 6 characters.");
        }
        try {
            byte[] salt = new byte[SALT_LEN];
            secureRandom.nextBytes(salt);
            byte[] derived = pbkdf2(masterPassword, salt);
            String verifier = Base64.getEncoder().encodeToString(salt) + ":" + Base64.getEncoder().encodeToString(derived);
            settingsRepo.set(VAULT_VERIFIER_KEY, verifier);
            Files.createDirectories(vaultDirectory);
        } catch (IOException | GeneralSecurityException e) {
            throw new VaultException("Failed to initialize local vault: " + e.getMessage(), e);
        }
    }

    public boolean verifyVaultPassword(char[] masterPassword) {
        String stored = settingsRepo.get(VAULT_VERIFIER_KEY).orElse(null);
        if (stored == null || masterPassword == null) {
            return false;
        }
        String[] parts = stored.split(":");
        if (parts.length != 2) return false;
        try {
            byte[] salt = Base64.getDecoder().decode(parts[0]);
            byte[] expected = Base64.getDecoder().decode(parts[1]);
            byte[] actual = pbkdf2(masterPassword, salt);
            return MessageDigest.isEqual(expected, actual);
        } catch (Exception e) {
            return false;
        }
    }

    public List<Path> listVaultFiles() {
        try {
            if (!Files.exists(vaultDirectory)) {
                return List.of();
            }
            try (var stream = Files.list(vaultDirectory)) {
                return stream.filter(Files::isRegularFile).toList();
            }
        } catch (IOException e) {
            throw new VaultException("Failed to list vault contents", e);
        }
    }

    public void encryptFile(Path sourceFile, Path destinationVaultFile, char[] password) {
        if (password == null || password.length == 0) {
            throw new VaultException("Password cannot be empty.");
        }
        try {
            if (destinationVaultFile.getParent() != null) {
                Files.createDirectories(destinationVaultFile.getParent());
            }
            byte[] salt = new byte[SALT_LEN];
            byte[] iv = new byte[IV_LEN];
            secureRandom.nextBytes(salt);
            secureRandom.nextBytes(iv);

            SecretKey key = new SecretKeySpec(pbkdf2(password, salt), "AES");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));

            byte[] origNameBytes = sourceFile.getFileName().toString().getBytes(StandardCharsets.UTF_8);

            try (DataOutputStream dos = new DataOutputStream(Files.newOutputStream(destinationVaultFile))) {
                dos.write(MAGIC);
                dos.write(salt);
                dos.write(iv);
                dos.writeInt(origNameBytes.length);
                dos.write(origNameBytes);
                dos.flush();

                try (CipherOutputStream cos = new CipherOutputStream(dos, cipher);
                     InputStream in = Files.newInputStream(sourceFile)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        cos.write(buf, 0, n);
                    }
                }
            }
        } catch (IOException | GeneralSecurityException e) {
            throw new VaultException("Encryption failed: " + e.getMessage(), e);
        }
    }

    public Path decryptFile(Path encryptedFile, Path outputDirectory, char[] password) {
        if (password == null || password.length == 0) {
            throw new VaultException("Password cannot be empty.");
        }
        try {
            Files.createDirectories(outputDirectory);
            try (DataInputStream dis = new DataInputStream(Files.newInputStream(encryptedFile))) {
                byte[] magic = new byte[4];
                dis.readFully(magic);
                if (!MessageDigest.isEqual(magic, MAGIC)) {
                    throw new VaultException("Invalid encrypted vault file header.");
                }
                byte[] salt = new byte[SALT_LEN];
                byte[] iv = new byte[IV_LEN];
                dis.readFully(salt);
                dis.readFully(iv);
                int nameLen = dis.readInt();
                if (nameLen <= 0 || nameLen > 4096) {
                    throw new VaultException("Corrupted vault file metadata.");
                }
                byte[] nameBytes = new byte[nameLen];
                dis.readFully(nameBytes);
                String origName = Paths.get(new String(nameBytes, StandardCharsets.UTF_8)).getFileName().toString();
                Path target = outputDirectory.resolve(origName);

                SecretKey key = new SecretKeySpec(pbkdf2(password, salt), "AES");
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));

                try (CipherInputStream cis = new CipherInputStream(dis, cipher);
                     OutputStream out = Files.newOutputStream(target)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = cis.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                }
                return target;
            }
        } catch (IOException | GeneralSecurityException e) {
            throw new VaultException("Decryption failed (wrong password or corrupted file): " + e.getMessage(), e);
        }
    }

    private byte[] pbkdf2(char[] password, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password, salt, PBKDF2_ITERATIONS, KEY_BITS);
        try {
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return skf.generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }
}
