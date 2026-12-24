package com.labslot.storage;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import com.labslot.common.BadRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalDiskStorageServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void storeResolveAndDeleteObject() throws Exception {
        LocalDiskStorageService storage = new LocalDiskStorageService(tempDir.toString());
        UUID ws = UUID.randomUUID();
        byte[] bytes = "hello workpilot".getBytes(StandardCharsets.UTF_8);

        StorageService.StoredObject stored = storage.store(ws, new ByteArrayInputStream(bytes));

        assertThat(stored.sizeBytes()).isEqualTo(bytes.length);
        assertThat(stored.sha256()).hasSize(64);
        assertThat(storage.exists(stored.storageKey())).isTrue();

        Path resolved = storage.resolvePath(stored.storageKey());
        assertThat(Files.readAllBytes(resolved)).isEqualTo(bytes);

        storage.delete(stored.storageKey());
        assertThat(storage.exists(stored.storageKey())).isFalse();
    }

    @Test
    void rejectsPathTraversalKeys() {
        LocalDiskStorageService storage = new LocalDiskStorageService(tempDir.toString());

        assertThatThrownBy(() -> storage.resolvePath("../etc/passwd"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> storage.delete("../../outside"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void createsAndDeletesTempDirectorySafely() {
        LocalDiskStorageService storage = new LocalDiskStorageService(tempDir.toString());
        Path jobDir = storage.createTempDirectory("job-1");
        assertThat(Files.isDirectory(jobDir)).isTrue();

        storage.deleteRecursively(jobDir);
        assertThat(Files.exists(jobDir)).isFalse();
    }
}
