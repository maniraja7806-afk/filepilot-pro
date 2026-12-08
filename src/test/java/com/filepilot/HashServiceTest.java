package com.filepilot;

import com.filepilot.services.security.HashService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class HashServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void testSha256CalculationAndVerification() throws IOException {
        Path file = Files.writeString(tempDir.resolve("hello.txt"), "abc");
        HashService svc = new HashService();
        String expected = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

        String actual = svc.computeHash(file, HashService.Algorithm.SHA256, new AtomicBoolean(false));
        assertEquals(expected, actual);
        assertTrue(svc.verifyHash(file, HashService.Algorithm.SHA256, expected.toUpperCase(), new AtomicBoolean(false)));
        assertFalse(svc.verifyHash(file, HashService.Algorithm.SHA256, "0000", new AtomicBoolean(false)));
    }
}
