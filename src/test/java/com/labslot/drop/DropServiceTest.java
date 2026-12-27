package com.labslot.drop;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import com.labslot.common.BadRequestException;
import com.labslot.common.PayloadTooLargeException;
import com.labslot.common.ResourceNotFoundException;
import com.labslot.common.TooManyRequestsException;
import com.labslot.common.UnauthorizedException;
import com.labslot.drop.DropDtos.CreateDropRequest;
import com.labslot.drop.DropDtos.CreateDropResponse;
import com.labslot.drop.DropDtos.DownloadedDrop;
import com.labslot.drop.DropDtos.DropMetaResponse;
import com.labslot.drop.DropDtos.RetrieveDropResponse;
import com.labslot.file.FileResponse;
import com.labslot.file.FileTypeDetector;
import com.labslot.file.UploadedFile;
import com.labslot.file.UploadedFileRepository;
import com.labslot.storage.LocalDiskStorageService;
import com.labslot.workspace.Workspace;
import com.labslot.workspace.WorkspaceService;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DropServiceTest {

    @TempDir
    Path tempDir;

    private LocalDiskStorageService storageService;
    private DropCryptoService cryptoService;
    private ProtectedTextDropRepository dropRepo;
    private UploadedFileRepository fileRepo;
    private WorkspaceService workspaceService;
    private Map<String, ProtectedTextDrop> store;
    private DropService dropService;

    @BeforeEach
    void setUp() {
        storageService = new LocalDiskStorageService(tempDir.toString());
        cryptoService = new DropCryptoService("test-secret-key-for-drop-tokens");
        dropRepo = mock(ProtectedTextDropRepository.class);
        fileRepo = mock(UploadedFileRepository.class);
        workspaceService = mock(WorkspaceService.class);
        store = new HashMap<>();

        when(dropRepo.existsByCodeHash(anyString())).thenAnswer(inv -> store.containsKey(inv.getArgument(0)));
        when(dropRepo.findByCodeHash(anyString())).thenAnswer(inv -> Optional.ofNullable(store.get(inv.getArgument(0))));
        when(dropRepo.sumActiveBytes(any(Instant.class))).thenAnswer(inv -> {
            Instant now = inv.getArgument(0);
            return store.values().stream()
                    .filter(d -> !d.isExpired(now) && !d.isBurned())
                    .mapToLong(ProtectedTextDrop::getSizeBytes)
                    .sum();
        });
        when(dropRepo.save(any(ProtectedTextDrop.class))).thenAnswer(inv -> {
            ProtectedTextDrop drop = inv.getArgument(0);
            store.put(drop.getCodeHash(), drop);
            return drop;
        });

        AtomicLong fileIds = new AtomicLong(1);
        when(fileRepo.save(any(UploadedFile.class))).thenAnswer(inv -> {
            UploadedFile f = inv.getArgument(0);
            if (f.getId() == null) {
                ReflectionTestUtils.setField(f, "id", fileIds.getAndIncrement());
            }
            return f;
        });
        when(workspaceService.getOrCreate(any(UUID.class))).thenAnswer(inv ->
                new Workspace(inv.getArgument(0), Instant.now()));

        dropService = new DropService(
                dropRepo,
                storageService,
                cryptoService,
                new DropRateLimiter(50),
                workspaceService,
                fileRepo,
                new FileTypeDetector(),
                1024,      // 1 KB text cap for test
                1024 * 64, // 64 KB file cap for test
                1024 * 96, // 96 KB total pool cap for test
                120
        );
    }

    @Test
    void createMetaRetrieveDownloadAndPromoteEncryptedDrop() {
        UUID ws = UUID.randomUUID();
        CreateDropResponse created = dropService.createDrop(
                ws,
                new CreateDropRequest("# Release Notes\nAll green.", "release", "md", "secret123", "24h")
        );

        assertThat(created.code()).matches("\\d{6}");
        assertThat(created.sharePath()).isEqualTo("/d/" + created.code());
        assertThat(created.dropKind()).isEqualTo("TEXT");
        assertThat(created.encrypted()).isTrue();
        assertThat(created.filename()).isEqualTo("release.md");
        assertThat(store).doesNotContainKey(created.code());

        DropMetaResponse meta = dropService.getMeta(created.code().toLowerCase(), "ip1");
        assertThat(meta.encrypted()).isTrue();
        assertThat(meta.dropKind()).isEqualTo("TEXT");

        assertThatThrownBy(() -> dropService.retrieve(created.code(), "wrong", "ip1"))
                .isInstanceOf(UnauthorizedException.class);

        RetrieveDropResponse opened = dropService.retrieve(created.code(), "secret123", "ip1");
        assertThat(opened.content()).isEqualTo("# Release Notes\nAll green.");
        assertThat(opened.sha256()).isEqualTo(created.sha256());

        DownloadedDrop dl = dropService.download(created.code(), "secret123", opened.actionToken(), "ip1");
        assertThat(new String(dl.bytes(), StandardCharsets.UTF_8)).isEqualTo("# Release Notes\nAll green.");
        assertThat(dl.mimeType()).isEqualTo(FileTypeDetector.MIME_MD);

        FileResponse promoted = dropService.promoteToWorkspace(ws, created.code(), "secret123", opened.actionToken(), "ip1");
        assertThat(promoted.originalName()).isEqualTo("release.md");
    }

    @Test
    void fileDropSkipsGzipForPdfEncryptsAndPromotes() throws Exception {
        byte[] pdfBytes;
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage());
            doc.save(bos);
            pdfBytes = bos.toByteArray();
        }
        MockMultipartFile pdf = new MockMultipartFile("file", "handout.pdf", "application/pdf", pdfBytes);

        CreateDropResponse created = dropService.createFileDrop(null, pdf, "Class Handout", "pdfpass", "1h");
        assertThat(created.dropKind()).isEqualTo("FILE");
        assertThat(created.filename()).isEqualTo("handout.pdf");
        assertThat(created.encrypted()).isTrue();

        ProtectedTextDrop saved = store.get(cryptoService.hashCode(created.code()));
        assertThat(saved.isCompressed()).isFalse(); // PDF already compressed

        // retrieve() refuses binary files cleanly
        assertThatThrownBy(() -> dropService.retrieve(created.code(), "pdfpass", "ipf"))
                .isInstanceOf(BadRequestException.class);

        DownloadedDrop dl = dropService.download(created.code(), "pdfpass", null, "ipf");
        assertThat(dl.bytes()).isEqualTo(pdfBytes);
        assertThat(dl.mimeType()).isEqualTo(FileTypeDetector.MIME_PDF);

        UUID ws = UUID.randomUUID();
        FileResponse promoted = dropService.promoteToWorkspace(ws, created.code(), "pdfpass", null, "ipf");
        assertThat(promoted.fileExtension()).isEqualTo("pdf");

        // Spoofed PDF rejected by magic-byte detector
        MockMultipartFile spoof = new MockMultipartFile("file", "fake.pdf", "application/pdf",
                "MZ-not-a-pdf".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> dropService.createFileDrop(null, spoof, null, null, "1h"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void createsDropDirectlyFromStoredArtifactFile() throws Exception {
        Path txtPath = tempDir.resolve("summary.txt");
        java.nio.file.Files.writeString(txtPath, "Instant share output!", StandardCharsets.UTF_8);

        CreateDropResponse created = dropService.createDropFromStoredFile(
                UUID.randomUUID(),
                txtPath,
                "summary.txt",
                FileTypeDetector.MIME_TXT,
                null,
                "24h"
        );
        assertThat(created.code()).matches("\\d{6}");
        assertThat(created.sharePath()).isEqualTo("/d/" + created.code());
        assertThat(created.dropKind()).isEqualTo("TEXT"); // compressible text stays previewable
        RetrieveDropResponse opened = dropService.retrieve(created.code(), null, "ip-share");
        assertThat(opened.content()).isEqualTo("Instant share output!");
    }

    @Test
    void burnAfterReadDestroysSecondDirectReadButAllowsImmediateActionToken() {
        CreateDropResponse created = dropService.createDrop(
                null,
                new CreateDropRequest("{\"ok\":true}", "payload", "json", null, "burn")
        );
        assertThat(created.burnAfterRead()).isTrue();

        assertThatThrownBy(() -> dropService.getMeta("WP-ZZZZ-ZZ", "ip2"))
                .isInstanceOf(ResourceNotFoundException.class);

        RetrieveDropResponse opened = dropService.retrieve(created.code(), null, "ip2");
        assertThat(opened.content()).isEqualTo("{\"ok\":true}");
        assertThat(opened.remainingReads()).isZero();

        assertThatThrownBy(() -> dropService.retrieve(created.code(), null, "ip2"))
                .isInstanceOf(ResourceNotFoundException.class);

        DownloadedDrop dl = dropService.download(created.code(), null, opened.actionToken(), "ip2");
        assertThat(new String(dl.bytes(), StandardCharsets.UTF_8)).isEqualTo("{\"ok\":true}");

        UUID ws = UUID.randomUUID();
        FileResponse promoted = dropService.promoteToWorkspace(ws, created.code(), null, opened.actionToken(), "ip2");
        assertThat(promoted.fileExtension()).isEqualTo("json");
    }

    @Test
    void rejectsExpiredDropPayloadOverLimitAndRateLimit() {
        CreateDropResponse created = dropService.createDrop(
                null,
                new CreateDropRequest("temp data", "temp", "txt", null, "1h")
        );
        String codeHash = cryptoService.hashCode(created.code());
        ReflectionTestUtils.setField(store.get(codeHash), "expiresAt", Instant.now().minusSeconds(10));

        assertThatThrownBy(() -> dropService.retrieve(created.code(), null, "ip3"))
                .isInstanceOf(ResourceNotFoundException.class);

        assertThatThrownBy(() -> dropService.createDrop(
                null,
                new CreateDropRequest("x".repeat(2000), "big", "txt", null, "1h")
        )).isInstanceOf(PayloadTooLargeException.class);

        // Quota guard blocks oversized file pool
        MockMultipartFile bigPdf = new MockMultipartFile("file", "huge.pdf", "application/pdf", new byte[1024 * 70]);
        assertThatThrownBy(() -> dropService.createFileDrop(null, bigPdf, null, null, "1h"))
                .isInstanceOf(PayloadTooLargeException.class);

        DropRateLimiter tightLimiter = new DropRateLimiter(2);
        tightLimiter.checkAllowed("spammer");
        tightLimiter.checkAllowed("spammer");
        assertThatThrownBy(() -> tightLimiter.checkAllowed("spammer"))
                .isInstanceOf(TooManyRequestsException.class);
    }
}
