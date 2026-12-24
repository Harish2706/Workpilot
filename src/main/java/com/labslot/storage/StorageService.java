package com.labslot.storage;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.UUID;

public interface StorageService {

    StoredObject store(UUID workspaceId, InputStream content);

    StoredObject store(UUID workspaceId, Path file);

    Path resolvePath(String storageKey);

    boolean exists(String storageKey);

    void delete(String storageKey);

    Path createTempDirectory(String prefix);

    void deleteRecursively(Path directory);

    record StoredObject(String storageKey, long sizeBytes, String sha256) {
    }
}
