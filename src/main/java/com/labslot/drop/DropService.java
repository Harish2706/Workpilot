package com.labslot.drop;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.labslot.common.BadRequestException;
import com.labslot.common.PayloadTooLargeException;
import com.labslot.common.PiiTripwireScanner;
import com.labslot.common.ResourceNotFoundException;
import com.labslot.drop.DropDtos.CreateDropRequest;
import com.labslot.drop.DropDtos.CreateDropResponse;
import com.labslot.drop.DropDtos.DownloadedDrop;
import com.labslot.drop.DropDtos.DropMetaResponse;
import com.labslot.drop.DropDtos.RetrieveDropResponse;
import com.labslot.file.FileResponse;
import com.labslot.file.FileTypeDetector;
import com.labslot.file.FilenameSanitizer;
import com.labslot.file.UploadedFile;
import com.labslot.file.UploadedFileRepository;
import com.labslot.storage.StorageService;
import com.labslot.workspace.WorkspaceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class DropService {

    public static final String KIND_TEXT = "TEXT";
    public static final String KIND_FILE = "FILE";

    private static final Logger log = LoggerFactory.getLogger(DropService.class);
    private static final UUID SHARED_DROP_NAMESPACE = UUID.fromString("00000000-0000-0000-0000-00000000d007");
    private static final int MAX_CODE_ATTEMPTS = 8;
    private static final Set<String> COMPRESSIBLE_EXTENSIONS = Set.of("txt", "md", "json", "csv", "tsv");

    private final ProtectedTextDropRepository dropRepository;
    private final StorageService storageService;
    private final DropCryptoService cryptoService;
    private final DropRateLimiter rateLimiter;
    private final WorkspaceService workspaceService;
    private final UploadedFileRepository uploadedFileRepository;
    private final FileTypeDetector fileTypeDetector;
    private final PiiTripwireScanner piiScanner = new PiiTripwireScanner();
    private final long maxPayloadBytes;
    private final long maxFileBytes;
    private final long maxTotalStorageBytes;
    private final Duration fileTtl;

    public DropService(
            ProtectedTextDropRepository dropRepository,
            StorageService storageService,
            DropCryptoService cryptoService,
            DropRateLimiter rateLimiter,
            WorkspaceService workspaceService,
            UploadedFileRepository uploadedFileRepository,
            FileTypeDetector fileTypeDetector,
            @Value("${app.drop.max-payload-bytes:524288}") long maxPayloadBytes,
            @Value("${app.drop.max-file-bytes:5242880}") long maxFileBytes,
            @Value("${app.drop.max-total-storage-bytes:104857600}") long maxTotalStorageBytes,
            @Value("${app.storage.ttl-minutes:120}") long fileTtlMinutes
    ) {
        this.dropRepository = dropRepository;
        this.storageService = storageService;
        this.cryptoService = cryptoService;
        this.rateLimiter = rateLimiter;
        this.workspaceService = workspaceService;
        this.uploadedFileRepository = uploadedFileRepository;
        this.fileTypeDetector = fileTypeDetector;
        this.maxPayloadBytes = maxPayloadBytes;
        this.maxFileBytes = maxFileBytes;
        this.maxTotalStorageBytes = maxTotalStorageBytes;
        this.fileTtl = Duration.ofMinutes(fileTtlMinutes);
    }

    @Transactional
    public CreateDropResponse createDrop(UUID creatorWorkspaceId, CreateDropRequest request) {
        if (request == null || request.content() == null || request.content().isBlank()) {
            throw new BadRequestException("Text content cannot be empty");
        }
        byte[] plaintextBytes = request.content().getBytes(StandardCharsets.UTF_8);
        if (plaintextBytes.length > maxPayloadBytes) {
            throw new PayloadTooLargeException(
                    "Quick Drop text exceeds max limit of " + (maxPayloadBytes / 1024) + " KB");
        }

        DropFormat format = DropFormat.fromString(request.format());
        String cleanTitle = cleanTitle(request.title());
        String baseName = cleanTitle != null
                ? FilenameSanitizer.stripExtension(FilenameSanitizer.sanitize(cleanTitle, "quick-drop"))
                : "quick-drop";
        String filename = FilenameSanitizer.sanitize(baseName + "." + format.extension(), "quick-drop." + format.extension());

        return persistDrop(
                creatorWorkspaceId,
                plaintextBytes,
                KIND_TEXT,
                true,
                cleanTitle,
                filename,
                format.extension(),
                format.mimeType(),
                request.passphrase(),
                request.ttl()
        );
    }

    @Transactional
    public CreateDropResponse createFileDrop(
            UUID creatorWorkspaceId,
            MultipartFile file,
            String title,
            String passphrase,
            String ttl
    ) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Please choose a non-empty file to share");
        }
        if (file.getSize() > maxFileBytes) {
            throw new PayloadTooLargeException(
                    "Quick Drop file exceeds free-tier limit of " + formatMb(maxFileBytes));
        }

        String safeName = FilenameSanitizer.sanitize(file.getOriginalFilename(), "shared-file.bin");
        Path tempDir = storageService.createTempDirectory("drop-in");
        try {
            Path tempFile = tempDir.resolve(safeName);
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, tempFile, StandardCopyOption.REPLACE_EXISTING);
            }
            long actualSize = Files.size(tempFile);
            if (actualSize == 0) {
                throw new BadRequestException("Uploaded file is empty");
            }
            if (actualSize > maxFileBytes) {
                throw new PayloadTooLargeException(
                        "Quick Drop file exceeds free-tier limit of " + formatMb(maxFileBytes));
            }

            FileTypeDetector.DetectedFile detected = fileTypeDetector.inspect(tempFile, safeName);
            byte[] rawBytes = Files.readAllBytes(tempFile);
            boolean shouldCompress = COMPRESSIBLE_EXTENSIONS.contains(detected.extension());
            String cleanTitle = cleanTitle(title);

            return persistDrop(
                    creatorWorkspaceId,
                    rawBytes,
                    KIND_FILE,
                    shouldCompress,
                    cleanTitle != null ? cleanTitle : safeName,
                    safeName,
                    detected.extension(),
                    detected.mimeType(),
                    passphrase,
                    ttl
            );
        } catch (IOException ex) {
            throw new BadRequestException("Failed to read uploaded file '" + safeName + "'");
        } finally {
            storageService.deleteRecursively(tempDir);
        }
    }

    @Transactional
    public CreateDropResponse createDropFromStoredFile(
            UUID creatorWorkspaceId,
            Path sourcePath,
            String originalFilename,
            String mimeType,
            String passphrase,
            String ttl
    ) {
        String safeName = FilenameSanitizer.sanitize(originalFilename, "output.bin");
        long actualSize;
        byte[] rawBytes;
        try {
            actualSize = Files.size(sourcePath);
            if (actualSize == 0) {
                throw new BadRequestException("Output file is empty and cannot be shared");
            }
            if (actualSize > maxFileBytes) {
                throw new PayloadTooLargeException(
                        "Output file exceeds Quick Drop share limit of " + formatMb(maxFileBytes));
            }
            rawBytes = Files.readAllBytes(sourcePath);
        } catch (IOException ex) {
            throw new ResourceNotFoundException("Output file is no longer available to share");
        }

        String ext = FilenameSanitizer.extractExtension(safeName);
        if (ext.isEmpty()) {
            ext = "bin";
        }
        boolean shouldCompress = COMPRESSIBLE_EXTENSIONS.contains(ext);
        String dropKind = shouldCompress ? KIND_TEXT : KIND_FILE;
        return persistDrop(
                creatorWorkspaceId,
                rawBytes,
                dropKind,
                shouldCompress,
                safeName,
                safeName,
                ext,
                mimeType,
                passphrase,
                ttl != null && !ttl.isBlank() ? ttl : "24h"
        );
    }

    @Transactional(readOnly = true)
    public DropMetaResponse getMeta(String rawCode, String rateKey) {
        rateLimiter.checkAllowed(rateKey);
        String normalized = cryptoService.normalizeCode(rawCode);
        if (normalized.isEmpty()) {
            throw new ResourceNotFoundException("Quick Drop not found or expired");
        }
        String codeHash = cryptoService.hashCode(normalized);
        ProtectedTextDrop drop = requireAvailableDrop(codeHash, Instant.now());

        return new DropMetaResponse(
                normalized,
                drop.getTitle(),
                drop.getFilename(),
                drop.getFormat(),
                drop.getDropKind(),
                drop.getMimeType(),
                drop.getSizeBytes(),
                drop.getSha256(),
                drop.isEncrypted(),
                drop.getMaxReads() != null && drop.getMaxReads() == 1,
                drop.remainingReads(),
                drop.getExpiresAt(),
                drop.getCreatedAt()
        );
    }

    @Transactional
    public RetrieveDropResponse retrieve(String rawCode, String passphrase, String rateKey) {
        rateLimiter.checkAllowed(rateKey);
        Instant now = Instant.now();
        String normalized = cryptoService.normalizeCode(rawCode);
        String codeHash = cryptoService.hashCode(normalized);
        ProtectedTextDrop drop = requireAvailableDrop(codeHash, now);

        if (KIND_FILE.equals(drop.getDropKind())) {
            throw new BadRequestException("This Quick Drop is a file. Use Download or Send to Workspace.");
        }

        byte[] plaintext = decryptDrop(drop, passphrase);
        drop.incrementReadCount();
        dropRepository.save(drop);

        String actionToken = cryptoService.issueActionToken(codeHash, now);
        return new RetrieveDropResponse(
                normalized,
                drop.getTitle(),
                drop.getFilename(),
                drop.getFormat(),
                drop.getDropKind(),
                drop.getMimeType(),
                new String(plaintext, StandardCharsets.UTF_8),
                drop.getSizeBytes(),
                drop.getSha256(),
                drop.isEncrypted(),
                drop.getMaxReads() != null && drop.getMaxReads() == 1,
                drop.remainingReads(),
                drop.getExpiresAt(),
                actionToken
        );
    }

    @Transactional
    public DownloadedDrop download(String rawCode, String passphrase, String actionToken, String rateKey) {
        rateLimiter.checkAllowed(rateKey);
        Instant now = Instant.now();
        String normalized = cryptoService.normalizeCode(rawCode);
        String codeHash = cryptoService.hashCode(normalized);

        ProtectedTextDrop drop = dropRepository.findByCodeHash(codeHash)
                .orElseThrow(() -> new ResourceNotFoundException("Quick Drop not found or expired"));
        if (drop.isExpired(now) || !storageService.exists(drop.getStorageKey())) {
            throw new ResourceNotFoundException("Quick Drop not found or expired");
        }

        boolean usedActionToken = cryptoService.verifyActionToken(actionToken, codeHash, now);
        if (!usedActionToken) {
            if (drop.isBurned()) {
                throw new ResourceNotFoundException("Quick Drop has already been read and destroyed");
            }
            byte[] plaintext = decryptDrop(drop, passphrase);
            drop.incrementReadCount();
            dropRepository.save(drop);
            return new DownloadedDrop(plaintext, drop.getFilename(), drop.getMimeType(), drop.getSha256());
        }

        byte[] plaintext = decryptDrop(drop, drop.isEncrypted() ? passphrase : null);
        return new DownloadedDrop(plaintext, drop.getFilename(), drop.getMimeType(), drop.getSha256());
    }

    @Transactional
    public FileResponse promoteToWorkspace(
            UUID workspaceId,
            String rawCode,
            String passphrase,
            String actionToken,
            String rateKey
    ) {
        DownloadedDrop dropData = download(rawCode, passphrase, actionToken, rateKey);
        workspaceService.getOrCreate(workspaceId);

        StorageService.StoredObject stored = storageService.store(
                workspaceId,
                new ByteArrayInputStream(dropData.bytes())
        );

        try {
            Path storedPath = storageService.resolvePath(stored.storageKey());
            FileTypeDetector.DetectedFile detected = fileTypeDetector.inspect(storedPath, dropData.filename());
            Instant now = Instant.now();
            UploadedFile file = new UploadedFile(
                    workspaceId,
                    dropData.filename(),
                    detected.mimeType(),
                    detected.extension(),
                    stored.sizeBytes(),
                    stored.sha256(),
                    stored.storageKey(),
                    "{\"source\":\"quick-drop\"}",
                    now.plus(fileTtl),
                    now
            );
            return FileResponse.from(uploadedFileRepository.save(file));
        } catch (RuntimeException ex) {
            storageService.delete(stored.storageKey());
            throw ex;
        }
    }

    @Scheduled(fixedDelayString = "${app.drop.cleanup-interval-ms:300000}")
    @Transactional
    public void cleanupExpiredDrops() {
        Instant now = Instant.now();
        List<ProtectedTextDrop> stale = dropRepository.findExpiredOrBurned(now);
        if (stale.isEmpty()) {
            return;
        }
        int deleted = 0;
        for (ProtectedTextDrop drop : stale) {
            if (drop.isBurned() && !drop.isExpired(now)
                    && drop.getCreatedAt().plusSeconds(300).isAfter(now)) {
                continue;
            }
            storageService.delete(drop.getStorageKey());
            dropRepository.delete(drop);
            deleted++;
        }
        if (deleted > 0) {
            log.info("Cleaned up {} expired/burned Quick Drops", deleted);
        }
    }

    private CreateDropResponse persistDrop(
            UUID creatorWorkspaceId,
            byte[] rawBytes,
            String dropKind,
            boolean compress,
            String title,
            String filename,
            String extension,
            String mimeType,
            String passphrase,
            String ttl
    ) {
        Instant now = Instant.now();
        long activeBytes = dropRepository.sumActiveBytes(now);
        if (activeBytes + rawBytes.length > maxTotalStorageBytes) {
            throw new PayloadTooLargeException(
                    "Quick Drop free storage pool is temporarily full (" + formatMb(maxTotalStorageBytes)
                            + " cap). Please try again shortly.");
        }

        DropTtlOption ttlOption = DropTtlOption.fromString(ttl);
        if (creatorWorkspaceId != null) {
            workspaceService.getOrCreate(creatorWorkspaceId);
        }

        String rawCode = generateUniqueCode();
        String codeHash = cryptoService.hashCode(rawCode);
        String sha256 = cryptoService.sha256Hex(rawBytes);
        DropCryptoService.EncodedPayload encoded = cryptoService.encodeRaw(rawBytes, compress, passphrase);

        UUID storageNs = creatorWorkspaceId != null ? creatorWorkspaceId : SHARED_DROP_NAMESPACE;
        StorageService.StoredObject stored = storageService.store(storageNs, new ByteArrayInputStream(encoded.bytes()));

        Instant expiresAt = now.plus(ttlOption.duration());
        ProtectedTextDrop entity = new ProtectedTextDrop(
                codeHash,
                creatorWorkspaceId,
                title,
                filename,
                extension,
                dropKind,
                encoded.compressed(),
                mimeType,
                rawBytes.length,
                sha256,
                stored.storageKey(),
                encoded.encrypted(),
                encoded.saltB64(),
                encoded.ivB64(),
                expiresAt,
                ttlOption.maxReads(),
                now
        );

        try {
            dropRepository.save(entity);
        } catch (RuntimeException ex) {
            storageService.delete(stored.storageKey());
            throw ex;
        }

        List<String> privacyWarnings = new java.util.ArrayList<>(piiScanner.scanFilename(filename));
        if (KIND_TEXT.equals(dropKind) || COMPRESSIBLE_EXTENSIONS.contains(extension)) {
            privacyWarnings.addAll(piiScanner.scanText(new String(rawBytes, StandardCharsets.UTF_8)));
        }

        return new CreateDropResponse(
                rawCode,
                "/?tab=drop&code=" + rawCode,
                entity.getTitle(),
                entity.getFilename(),
                entity.getFormat(),
                entity.getDropKind(),
                entity.getMimeType(),
                entity.getSizeBytes(),
                entity.getSha256(),
                entity.isEncrypted(),
                entity.getMaxReads() != null && entity.getMaxReads() == 1,
                entity.getMaxReads(),
                entity.getExpiresAt(),
                entity.getCreatedAt(),
                privacyWarnings
        );
    }

    private ProtectedTextDrop requireAvailableDrop(String codeHash, Instant now) {
        ProtectedTextDrop drop = dropRepository.findByCodeHash(codeHash)
                .orElseThrow(() -> new ResourceNotFoundException("Quick Drop not found or expired"));
        if (drop.isExpired(now) || drop.isBurned() || !storageService.exists(drop.getStorageKey())) {
            throw new ResourceNotFoundException("Quick Drop not found or expired");
        }
        return drop;
    }

    private byte[] decryptDrop(ProtectedTextDrop drop, String passphrase) {
        byte[] storedBytes;
        try {
            storedBytes = Files.readAllBytes(storageService.resolvePath(drop.getStorageKey()));
        } catch (IOException ex) {
            throw new ResourceNotFoundException("Quick Drop payload is no longer available");
        }
        return cryptoService.decodeRaw(
                storedBytes,
                drop.isCompressed(),
                drop.isEncrypted(),
                drop.getKdfSalt(),
                drop.getCipherIv(),
                passphrase
        );
    }

    private String generateUniqueCode() {
        for (int i = 0; i < MAX_CODE_ATTEMPTS; i++) {
            String candidate = cryptoService.generateCode();
            if (!dropRepository.existsByCodeHash(cryptoService.hashCode(candidate))) {
                return candidate;
            }
        }
        throw new IllegalStateException("Could not generate unique Quick Drop code");
    }

    private String cleanTitle(String raw) {
        return raw == null || raw.isBlank() ? null : raw.trim();
    }

    private String formatMb(long bytes) {
        if (bytes >= 1024 * 1024) {
            return (bytes / (1024 * 1024)) + " MB";
        }
        return (bytes / 1024) + " KB";
    }
}
