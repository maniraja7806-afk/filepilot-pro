package com.filepilot;

import com.filepilot.services.security.SecureDeleteService;
import com.filepilot.services.utilities.AdvancedUtilitiesService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AdvancedUtilitiesServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void testSplitMergeMagicBytesImageConvertAndSecureDelete() throws IOException {
        AdvancedUtilitiesService svc = new AdvancedUtilitiesService();

        // Split & Merge
        byte[] payload = new byte[5000];
        for (int i = 0; i < payload.length; i++) payload[i] = (byte) (i % 127);
        Path bigFile = Files.write(tempDir.resolve("big.bin"), payload);
        Path partsDir = Files.createDirectory(tempDir.resolve("parts"));

        List<Path> parts = svc.splitFile(bigFile, partsDir, 2048);
        assertEquals(3, parts.size());

        Path merged = svc.mergeFiles(parts, tempDir.resolve("merged.bin"));
        assertArrayEquals(payload, Files.readAllBytes(merged));

        // Real Image Conversion & Magic Byte Inspection
        BufferedImage img = new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB);
        Path png = tempDir.resolve("sample.png");
        ImageIO.write(img, "png", png.toFile());

        var inspected = svc.inspectMagicBytes(png);
        assertEquals("PNG Image", inspected.detectedFormat());
        assertTrue(inspected.matchesExtension());

        Path jpg = svc.convertImageFormat(png, tempDir.resolve("sample.jpg"), "jpg");
        var inspectedJpg = svc.inspectMagicBytes(jpg);
        assertEquals("JPEG Image", inspectedJpg.detectedFormat());
        assertTrue(inspectedJpg.matchesExtension());

        // Secure Delete
        Path tempVictim = Files.writeString(tempDir.resolve("victim.txt"), "sensitive text");
        new SecureDeleteService().secureDelete(tempVictim, 2);
        assertFalse(Files.exists(tempVictim));
    }
}
