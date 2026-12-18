package org.synanton.syntology.infra.schema;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class SchemaBundleUnpacker {

    private SchemaBundleUnpacker() {
    }

    private static final long DEFAULT_MAX_TOTAL_BYTES = 16L * 1024 * 1024;
    private static final int DEFAULT_MAX_ENTRIES = 500;

    public static Path unpackZip(byte[] zipBytes) throws IOException {
        return unpackZip(zipBytes, DEFAULT_MAX_TOTAL_BYTES, DEFAULT_MAX_ENTRIES);
    }

    public static Path unpackZip(byte[] zipBytes, long maxTotalBytes, int maxEntries) throws IOException {
        Path dest = Files.createTempDirectory("syntology-schema-");
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            int entries = 0;
            long totalBytes = 0;
            byte[] buffer = new byte[8192];
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > maxEntries) {
                    throw new IllegalArgumentException("Zip bundle exceeds the entry limit");
                }
                Path resolved = dest.resolve(entry.getName()).normalize();
                if (!resolved.startsWith(dest)) {
                    throw new IllegalArgumentException("Zip entry escapes bundle root: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(resolved);
                    continue;
                }
                Files.createDirectories(resolved.getParent());
                try (var output = Files.newOutputStream(resolved)) {
                    int read;
                    while ((read = zip.read(buffer)) >= 0) {
                        totalBytes += read;
                        if (totalBytes > maxTotalBytes) {
                            throw new IllegalArgumentException("Zip bundle exceeds the uncompressed size limit");
                        }
                        output.write(buffer, 0, read);
                    }
                }
            }
            return dest;
        } catch (IOException | RuntimeException failure) {
            deleteRecursively(dest);
            throw failure;
        }
    }

    private static void deleteRecursively(Path root) {
        try (var paths = Files.walk(root)) {
            paths.sorted((left, right) -> right.compareTo(left)).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // Best-effort cleanup of an invalid bundle.
                }
            });
        } catch (IOException ignored) {
            // Best-effort cleanup of an invalid bundle.
        }
    }

    public static Path writeFiles(java.util.Map<String, byte[]> files) throws IOException {
        Path dest = Files.createTempDirectory("syntology-schema-");
        try {
            for (var file : files.entrySet()) {
                Path resolved = dest.resolve(file.getKey()).normalize();
                if (!resolved.startsWith(dest)) {
                    throw new IllegalArgumentException("File name escapes bundle root: " + file.getKey());
                }
                Files.createDirectories(resolved.getParent());
                Files.write(resolved, file.getValue());
            }
            return dest;
        } catch (IOException | RuntimeException failure) {
            deleteRecursively(dest);
            throw failure;
        }
    }
}
