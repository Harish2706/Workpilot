package com.labslot.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

import com.labslot.common.BadRequestException;
import com.labslot.common.ResourceNotFoundException;
import org.apache.commons.io.FileUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class LocalDiskStorageService implements StorageService {

    private final Path rootDir;
    private final Path tempRootDir;

    public LocalDiskStorageService(@Value("${app.storage.root:/tmp/workpilot}") String root) {
        this.rootDir = Path.of(root).toAbsolutePath().normalize();
        this.tempRootDir = this.rootDir.resolve("tmp").normalize();
        try {
            Files.createDirectories(this.rootDir);
            Files.createDirectories(this.tempRootDir);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to initialize storage directory", ex);
        }
    }

    @Override
    public StoredObject store(UUID workspaceId, InputStream content) {
        String storageKey = workspaceId + "/" + UUID.randomUUID();
        Path target = resolveSafe(storageKey);
        try {
            Files.createDirectories(target.getParent());
            MessageDigest digest = sha256Digest();
            long bytes;
            try (DigestInputStream din = new DigestInputStream(content, digest);
                 OutputStream out = Files.newOutputStream(target)) {
                bytes = din.transferTo(out);
            }
            return new StoredObject(storageKey, bytes, HexFormat.of().formatHex(digest.digest()));
        } catch (IOException ex) {
            deleteQuietly(target);
            throw new UncheckedIOException("Failed to store object", ex);
        }
    }

    @Override
    public StoredObject store(UUID workspaceId, Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            return store(workspaceId, in);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to store object from file", ex);
        }
    }

    @Override
    public Path resolvePath(String storageKey) {
        Path path = resolveSafe(storageKey);
        if (!Files.isRegularFile(path)) {
            throw new ResourceNotFoundException("Stored file not found or expired");
        }
        return path;
    }

    @Override
    public boolean exists(String storageKey) {
        return Files.isRegularFile(resolveSafe(storageKey));
    }

    @Override
    public void delete(String storageKey) {
        deleteQuietly(resolveSafe(storageKey));
    }

    @Override
    public Path createTempDirectory(String prefix) {
        try {
            Files.createDirectories(tempRootDir);
            return Files.createTempDirectory(tempRootDir, sanitizePrefix(prefix));
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to create temp directory", ex);
        }
    }

    @Override
    public void deleteRecursively(Path directory) {
        if (directory == null) {
            return;
        }
        Path normalized = directory.toAbsolutePath().normalize();
        if (!normalized.startsWith(tempRootDir)) {
            return;
        }
        FileUtils.deleteQuietly(normalized.toFile());
    }

    private Path resolveSafe(String storageKey) {
        if (storageKey == null || storageKey.isBlank() || storageKey.contains("..")) {
            throw new BadRequestException("Invalid storage key");
        }
        Path resolved = rootDir.resolve(storageKey).normalize();
        if (!resolved.startsWith(rootDir) || resolved.equals(rootDir)) {
            throw new BadRequestException("Invalid storage key path");
        }
        return resolved;
    }

    private String sanitizePrefix(String prefix) {
        if (prefix == null || prefix.isBlank()) {
            return "wp-";
        }
        return prefix.replaceAll("[^a-zA-Z0-9_-]", "") + "-";
    }

    private void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
        }
    }

    private MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
