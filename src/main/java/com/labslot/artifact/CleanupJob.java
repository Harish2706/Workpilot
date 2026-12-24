package com.labslot.artifact;

import java.time.Instant;
import java.util.List;

import com.labslot.file.FileStatus;
import com.labslot.file.UploadedFile;
import com.labslot.file.UploadedFileRepository;
import com.labslot.storage.StorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class CleanupJob {

    private static final Logger log = LoggerFactory.getLogger(CleanupJob.class);

    private final UploadedFileRepository fileRepository;
    private final ArtifactRepository artifactRepository;
    private final StorageService storageService;

    public CleanupJob(
            UploadedFileRepository fileRepository,
            ArtifactRepository artifactRepository,
            StorageService storageService
    ) {
        this.fileRepository = fileRepository;
        this.artifactRepository = artifactRepository;
        this.storageService = storageService;
    }

    @Scheduled(fixedDelayString = "${app.execution.cleanup-interval-ms:900000}")
    @Transactional
    public void purgeExpired() {
        Instant now = Instant.now();
        List<UploadedFile> expiredFiles = fileRepository.findByStatusAndExpiresAtBefore(FileStatus.READY, now);
        for (UploadedFile file : expiredFiles) {
            storageService.delete(file.getStorageKey());
            file.markExpired();
        }
        List<Artifact> expiredArtifacts = artifactRepository.findByExpiresAtBefore(now);
        for (Artifact artifact : expiredArtifacts) {
            storageService.delete(artifact.getStorageKey());
        }
        if (!expiredArtifacts.isEmpty()) {
            artifactRepository.deleteAll(expiredArtifacts);
        }
        if (!expiredFiles.isEmpty() || !expiredArtifacts.isEmpty()) {
            log.info("Purged {} expired uploads and {} expired artifacts", expiredFiles.size(), expiredArtifacts.size());
        }
    }
}
