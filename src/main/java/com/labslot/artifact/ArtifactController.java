package com.labslot.artifact;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.labslot.common.IdempotencyRecord;
import com.labslot.common.IdempotencyRecordRepository;
import com.labslot.common.ResourceNotFoundException;
import com.labslot.common.WorkspaceContext;
import com.labslot.drop.DropDtos.CreateDropResponse;
import com.labslot.drop.DropService;
import com.labslot.file.FileResponse;
import com.labslot.file.FilenameSanitizer;
import com.labslot.file.UploadedFile;
import com.labslot.file.UploadedFileRepository;
import com.labslot.storage.StorageService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/artifacts")
public class ArtifactController {

    private final ArtifactRepository artifactRepository;
    private final UploadedFileRepository fileRepository;
    private final StorageService storageService;
    private final DropService dropService;
    private final IdempotencyRecordRepository idempotencyRepository;
    private final ObjectMapper objectMapper;
    private final Duration fileTtl;

    public ArtifactController(
            ArtifactRepository artifactRepository,
            UploadedFileRepository fileRepository,
            StorageService storageService,
            DropService dropService,
            IdempotencyRecordRepository idempotencyRepository,
            ObjectMapper objectMapper,
            @Value("${app.storage.ttl-minutes:120}") long ttlMinutes
    ) {
        this.artifactRepository = artifactRepository;
        this.fileRepository = fileRepository;
        this.storageService = storageService;
        this.dropService = dropService;
        this.idempotencyRepository = idempotencyRepository;
        this.objectMapper = objectMapper;
        this.fileTtl = Duration.ofMinutes(ttlMinutes);
    }

    @GetMapping("/{id}")
    public ArtifactResponse get(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @PathVariable Long id
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        Artifact artifact = artifactRepository.findByIdAndWorkspaceId(id, workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Artifact not found: " + id));
        return ArtifactResponse.from(artifact);
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<Resource> download(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @PathVariable Long id
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        Artifact artifact = artifactRepository.findByIdAndWorkspaceId(id, workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Artifact not found: " + id));
        Path path = storageService.resolvePath(artifact.getStorageKey());
        Resource resource = new FileSystemResource(path);
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(artifact.getFileName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(MediaType.parseMediaType(artifact.getMimeType()))
                .contentLength(artifact.getSizeBytes())
                .body(resource);
    }

    /** Copies a final output artifact into workspace uploads so users can chain another action without re-uploading. */
    @PostMapping("/{id}/promote")
    @Transactional
    public ResponseEntity<FileResponse> promote(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable Long id
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        String cleanKey = (idempotencyKey != null && !idempotencyKey.isBlank()) ? idempotencyKey.trim() : null;
        if (cleanKey != null) {
            Optional<IdempotencyRecord> existing = idempotencyRepository
                    .findByWorkspaceIdAndScopeAndIdempotencyKey(workspaceId, "PROMOTE:" + id, cleanKey);
            if (existing.isPresent() && existing.get().getExpiresAt().isAfter(Instant.now())) {
                try {
                    FileResponse cached = objectMapper.readValue(existing.get().getResponseJson(), FileResponse.class);
                    return ResponseEntity.status(HttpStatus.OK).body(cached);
                } catch (Exception ignored) {
                    // Fallback to regenerating if cached JSON is unreadable
                }
            }
        }
        Artifact artifact = artifactRepository.findByIdAndWorkspaceId(id, workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Artifact not found: " + id));
        Path source = storageService.resolvePath(artifact.getStorageKey());
        StorageService.StoredObject stored = storageService.store(workspaceId, source);
        String ext = FilenameSanitizer.extractExtension(artifact.getFileName());
        Instant now = Instant.now();
        UploadedFile file = new UploadedFile(
                workspaceId,
                artifact.getFileName(),
                artifact.getMimeType(),
                ext.isEmpty() ? "bin" : ext,
                stored.sizeBytes(),
                stored.sha256(),
                stored.storageKey(),
                artifact.getValidationJson(),
                now.plus(fileTtl),
                now
        );
        FileResponse response = FileResponse.from(fileRepository.save(file));
        if (cleanKey != null) {
            try {
                idempotencyRepository.save(new IdempotencyRecord(
                        workspaceId,
                        "PROMOTE:" + id,
                        cleanKey,
                        response.id(),
                        objectMapper.writeValueAsString(response),
                        now.plus(fileTtl),
                        now
                ));
            } catch (Exception ignored) {
            }
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /** Creates an instant Quick Drop share code directly from an output artifact without re-uploading. */
    @PostMapping("/{id}/drop")
    @Transactional
    public ResponseEntity<CreateDropResponse> shareAsDrop(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @PathVariable Long id,
            @org.springframework.lang.Nullable @RequestBody(required = false) ShareDropBody body
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        Artifact artifact = artifactRepository.findByIdAndWorkspaceId(id, workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Artifact not found: " + id));
        Path source = storageService.resolvePath(artifact.getStorageKey());
        String passphrase = body != null ? body.passphrase() : null;
        String ttl = body != null ? body.ttl() : "24h";
        CreateDropResponse created = dropService.createDropFromStoredFile(
                workspaceId,
                source,
                artifact.getFileName(),
                artifact.getMimeType(),
                passphrase,
                ttl
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    public record ShareDropBody(String passphrase, String ttl) {
    }
}
