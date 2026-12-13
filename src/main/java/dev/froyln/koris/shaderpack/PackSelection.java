package dev.froyln.koris.shaderpack;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class PackSelection {
    private static final int MAX_BYTES = 1024;

    private PackSelection() {
    }

    public static String read(Path file) throws IOException {
        try {
            if (Files.size(file) > MAX_BYTES) {
                throw new IOException("Koris pack selection is too large");
            }
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (NoSuchFileException e) {
            return null;
        }
    }

    public static void write(Path file, String name) throws IOException {
        byte[] value = (name == null ? "" : name).getBytes(StandardCharsets.UTF_8);
        if (value.length > MAX_BYTES) {
            throw new IOException("Koris pack selection is too large");
        }
        file = file.toAbsolutePath();
        Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), "koris-", ".tmp");
        try {
            Files.write(temporary, value);
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
