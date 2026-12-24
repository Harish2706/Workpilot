package com.labslot.file;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import com.labslot.common.RequestRateLimiter;
import com.labslot.common.WorkspaceContext;
import com.labslot.storage.StorageService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/files")
public class FileController {

    private final FileService fileService;
    private final StorageService storageService;
    private final ContentInspector contentInspector;
    private final RequestRateLimiter rateLimiter;

    public FileController(
            FileService fileService,
            StorageService storageService,
            ContentInspector contentInspector,
            RequestRateLimiter rateLimiter
    ) {
        this.fileService = fileService;
        this.storageService = storageService;
        this.contentInspector = contentInspector;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<List<FileResponse>> upload(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @RequestPart("files") List<MultipartFile> files,
            HttpServletRequest servletRequest
    ) {
        rateLimiter.checkUpload(servletRequest);
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        return ResponseEntity.status(HttpStatus.CREATED).body(fileService.uploadFiles(workspaceId, files));
    }

    @GetMapping
    public List<FileResponse> list(@RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        return fileService.listFiles(workspaceId);
    }

    @GetMapping("/{id}")
    public FileResponse get(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @PathVariable Long id
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        return fileService.getFile(workspaceId, id);
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<Resource> download(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @PathVariable Long id
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        UploadedFile file = fileService.requireReadyFile(workspaceId, id);
        Path path = storageService.resolvePath(file.getStorageKey());
        Resource resource = new FileSystemResource(path);
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(file.getOriginalName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(MediaType.parseMediaType(file.getDetectedMime()))
                .contentLength(file.getSizeBytes())
                .body(resource);
    }

    @PostMapping("/analyze")
    public AnalyzeResponse analyze(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @RequestBody AnalyzeRequest request
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        List<Long> ids = (request != null && request.fileIds() != null) ? request.fileIds() : List.of();
        List<ContentInspector.FileInsight> insights = ids.stream()
                .distinct()
                .limit(10)
                .map(id -> {
                    UploadedFile file = fileService.requireReadyFile(workspaceId, id);
                    Path path = storageService.resolvePath(file.getStorageKey());
                    return contentInspector.inspectFile(path, file);
                })
                .toList();
        return new AnalyzeResponse(insights, contentInspector.crossFileAdvisories(insights));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @PathVariable Long id
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        fileService.deleteFile(workspaceId, id);
        return ResponseEntity.noContent().build();
    }

    public record AnalyzeRequest(List<Long> fileIds) {
    }

    public record AnalyzeResponse(List<ContentInspector.FileInsight> files, List<String> crossFileAdvisories) {
    }
}
