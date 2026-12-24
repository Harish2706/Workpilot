package com.labslot.drop;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import com.labslot.common.WorkspaceContext;
import com.labslot.drop.DropDtos.CreateDropRequest;
import com.labslot.drop.DropDtos.CreateDropResponse;
import com.labslot.drop.DropDtos.DownloadedDrop;
import com.labslot.drop.DropDtos.DropActionRequest;
import com.labslot.drop.DropDtos.DropMetaResponse;
import com.labslot.drop.DropDtos.RetrieveDropRequest;
import com.labslot.drop.DropDtos.RetrieveDropResponse;
import com.labslot.file.FileResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/drops")
public class DropController {

    private final DropService dropService;

    public DropController(DropService dropService) {
        this.dropService = dropService;
    }

    @PostMapping
    public ResponseEntity<CreateDropResponse> create(
            @RequestHeader(value = WorkspaceContext.HEADER_NAME, required = false) String workspaceHeader,
            @Valid @RequestBody CreateDropRequest request
    ) {
        UUID workspaceId = parseOptionalWorkspace(workspaceHeader);
        return ResponseEntity.status(HttpStatus.CREATED).body(dropService.createDrop(workspaceId, request));
    }

    @PostMapping(value = "/file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<CreateDropResponse> createFile(
            @RequestHeader(value = WorkspaceContext.HEADER_NAME, required = false) String workspaceHeader,
            @RequestPart("file") MultipartFile file,
            @RequestParam(value = "title", required = false) String title,
            @RequestParam(value = "passphrase", required = false) String passphrase,
            @RequestParam(value = "ttl", required = false) String ttl
    ) {
        UUID workspaceId = parseOptionalWorkspace(workspaceHeader);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(dropService.createFileDrop(workspaceId, file, title, passphrase, ttl));
    }

    @GetMapping("/{code}")
    public DropMetaResponse meta(
            @PathVariable String code,
            @RequestHeader(value = WorkspaceContext.HEADER_NAME, required = false) String workspaceHeader,
            HttpServletRequest servletRequest
    ) {
        return dropService.getMeta(code, resolveRateKey(workspaceHeader, servletRequest));
    }

    @PostMapping("/retrieve")
    public RetrieveDropResponse retrieve(
            @Valid @RequestBody RetrieveDropRequest request,
            @RequestHeader(value = WorkspaceContext.HEADER_NAME, required = false) String workspaceHeader,
            HttpServletRequest servletRequest
    ) {
        return dropService.retrieve(
                request.code(),
                request.passphrase(),
                resolveRateKey(workspaceHeader, servletRequest)
        );
    }

    @PostMapping("/download")
    public ResponseEntity<byte[]> download(
            @Valid @RequestBody DropActionRequest request,
            @RequestHeader(value = WorkspaceContext.HEADER_NAME, required = false) String workspaceHeader,
            HttpServletRequest servletRequest
    ) {
        DownloadedDrop drop = dropService.download(
                request.code(),
                request.passphrase(),
                request.actionToken(),
                resolveRateKey(workspaceHeader, servletRequest)
        );

        MediaType mediaType = MediaType.parseMediaType(drop.mimeType());
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(drop.filename(), StandardCharsets.UTF_8)
                .build();

        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-SHA256", drop.sha256())
                .header("X-Content-Type-Options", "nosniff")
                .body(drop.bytes());
    }

    @PostMapping("/promote")
    public ResponseEntity<FileResponse> promote(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @Valid @RequestBody DropActionRequest request,
            HttpServletRequest servletRequest
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        FileResponse file = dropService.promoteToWorkspace(
                workspaceId,
                request.code(),
                request.passphrase(),
                request.actionToken(),
                resolveRateKey(workspaceHeader, servletRequest)
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(file);
    }

    private UUID parseOptionalWorkspace(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        return WorkspaceContext.parseWorkspaceId(header);
    }

    private String resolveRateKey(String workspaceHeader, HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        String ip = (forwarded != null && !forwarded.isBlank())
                ? forwarded.split(",")[0].trim()
                : request.getRemoteAddr();
        if (workspaceHeader != null && !workspaceHeader.isBlank()) {
            return ip + ":" + workspaceHeader.trim();
        }
        return ip;
    }
}
