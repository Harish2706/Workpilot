package com.labslot.file;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface UploadedFileRepository extends JpaRepository<UploadedFile, Long> {

    List<UploadedFile> findByWorkspaceIdAndStatusOrderByCreatedAtDesc(UUID workspaceId, FileStatus status);

    Optional<UploadedFile> findByIdAndWorkspaceIdAndStatus(Long id, UUID workspaceId, FileStatus status);

    List<UploadedFile> findByStatusAndExpiresAtBefore(FileStatus status, Instant cutoff);
}
