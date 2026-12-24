package com.labslot.file;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.labslot.common.BadRequestException;
import com.labslot.common.PayloadTooLargeException;
import com.labslot.common.ResourceNotFoundException;
import com.labslot.storage.StorageService;
import com.labslot.workspace.WorkspaceService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class FileService {

    private final UploadedFileRepository fileRepository;
    private final WorkspaceService workspaceService;
    private final StorageService storageService;
    private final FileTypeDetector fileTypeDetector;
    private final ObjectMapper objectMapper;
    private final long maxFileBytes;
    private final int maxFilesPerUpload;
    private final Duration fileTtl;

    public FileService(
            UploadedFileRepository fileRepository,
            WorkspaceService workspaceService,
            StorageService storageService,
            FileTypeDetector fileTypeDetector,
            ObjectMapper objectMapper,
            @Value("${app.storage.max-file-bytes:26214400}") long maxFileBytes,
            @Value("${app.storage.max-files-per-upload:10}") int maxFilesPerUpload,
            @Value("${app.storage.ttl-minutes:120}") long ttlMinutes
    ) {
        this.fileRepository = fileRepository;
        this.workspaceService = workspaceService;
        this.storageService = storageService;
        this.fileTypeDetector = fileTypeDetector;
        this.objectMapper = objectMapper;
        this.maxFileBytes = maxFileBytes;
        this.maxFilesPerUpload = maxFilesPerUpload;
        this.fileTtl = Duration.ofMinutes(ttlMinutes);
    }

    @Transactional
    public List<FileResponse> uploadFiles(UUID workspaceId, List<MultipartFile> files) {
        if (files == null || files.isEmpty()) {
            throw new BadRequestException("At least one file is required");
        }
        if (files.size() > maxFilesPerUpload) {
            throw new BadRequestException("Too many files in one request (max " + maxFilesPerUpload + ")");
        }

        workspaceService.getOrCreate(workspaceId);
        Instant now = Instant.now();
        Instant expiresAt = now.plus(fileTtl);
        List<FileResponse> results = new ArrayList<>();

        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) {
                throw new BadRequestException("Empty files are not allowed");
            }
            if (file.getSize() > maxFileBytes) {
                throw new PayloadTooLargeException(
                        "File exceeds maximum size of " + (maxFileBytes / (1024 * 1024)) + " MB");
            }

            String safeName = FilenameSanitizer.sanitize(file.getOriginalFilename(), "upload.bin");
            StorageService.StoredObject stored;
            try (InputStream in = file.getInputStream()) {
                stored = storageService.store(workspaceId, in);
            } catch (IOException ex) {
                throw new BadRequestException("Failed to read uploaded file '" + safeName + "'");
            }

            try {
                Path storedPath = storageService.resolvePath(stored.storageKey());
                FileTypeDetector.DetectedFile detected = fileTypeDetector.inspect(storedPath, safeName);
                String metaJson = serializeMetadata(detected.metadata());

                UploadedFile entity = new UploadedFile(
                        workspaceId,
                        safeName,
                        detected.mimeType(),
                        detected.extension(),
                        stored.sizeBytes(),
                        stored.sha256(),
                        stored.storageKey(),
                        metaJson,
                        expiresAt,
                        now
                );
                results.add(FileResponse.from(fileRepository.save(entity)));
            } catch (RuntimeException ex) {
                storageService.delete(stored.storageKey());
                throw ex;
            }
        }

        return results;
    }

    @Transactional(readOnly = true)
    public List<FileResponse> listFiles(UUID workspaceId) {
        return fileRepository.findByWorkspaceIdAndStatusOrderByCreatedAtDesc(workspaceId, FileStatus.READY)
                .stream()
                .map(FileResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public UploadedFile requireReadyFile(UUID workspaceId, Long fileId) {
        UploadedFile file = fileRepository.findByIdAndWorkspaceIdAndStatus(fileId, workspaceId, FileStatus.READY)
                .orElseThrow(() -> new ResourceNotFoundException("File not found: " + fileId));
        if (!storageService.exists(file.getStorageKey())) {
            throw new ResourceNotFoundException("File has expired or is no longer available: " + fileId);
        }
        return file;
    }

    @Transactional(readOnly = true)
    public FileResponse getFile(UUID workspaceId, Long fileId) {
        return FileResponse.from(requireReadyFile(workspaceId, fileId));
    }

    @Transactional
    public void deleteFile(UUID workspaceId, Long fileId) {
        UploadedFile file = fileRepository.findByIdAndWorkspaceIdAndStatus(fileId, workspaceId, FileStatus.READY)
                .orElseThrow(() -> new ResourceNotFoundException("File not found: " + fileId));
        storageService.delete(file.getStorageKey());
        file.markDeleted();
    }

    private String serializeMetadata(Object metadata) {
        try {
            return objectMapper.writeValueAsString(metadata);
        } catch (JsonProcessingException ex) {
            return "{}";
        }
    }
}
