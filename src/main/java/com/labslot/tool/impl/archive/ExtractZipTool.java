package com.labslot.tool.impl.archive;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileTypeDetector;
import com.labslot.file.FilenameSanitizer;
import com.labslot.tool.ToolDescriptor;
import com.labslot.tool.ToolExecutionContext;
import com.labslot.tool.ToolInput;
import com.labslot.tool.ToolOutput;
import com.labslot.tool.ToolResult;
import com.labslot.tool.WorkPilotTool;
import org.springframework.stereotype.Component;

@Component
public class ExtractZipTool implements WorkPilotTool {

    static final int MAX_ENTRIES = 500;
    static final long MAX_TOTAL_UNCOMPRESSED_BYTES = 100L * 1024 * 1024; // 100 MB
    static final double MAX_COMPRESSION_RATIO = 100.0;

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "extract_zip",
            "ARCHIVE",
            "Extract ZIP",
            "Safely extracts a ZIP archive with Zip-Slip path traversal and ZIP-bomb protection.",
            List.of("zip"),
            List.of(FileTypeDetector.MIME_ZIP),
            1,
            1,
            List.of(),
            "Extracted safe files from the archive (capped at 500 files / 100 MB uncompressed)"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_ZIP.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("extract_zip requires exactly 1 ZIP archive");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        Path extractDir = context.workDir().resolve("extracted").normalize();
        Files.createDirectories(extractDir);

        List<ToolOutput> outputs = new ArrayList<>();
        long totalBytes = 0;
        int entryCount = 0;
        byte[] buffer = new byte[8192];

        try (InputStream fis = Files.newInputStream(input.path());
             ZipInputStream zis = new ZipInputStream(fis)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                context.checkCancelled();
                if (entry.isDirectory()) {
                    zis.closeEntry();
                    continue;
                }
                entryCount++;
                if (entryCount > MAX_ENTRIES) {
                    throw new BadRequestException("ZIP archive exceeds maximum allowed entries (" + MAX_ENTRIES + ")");
                }

                // Zip-Slip path traversal guard
                Path resolved = extractDir.resolve(entry.getName()).normalize();
                if (!resolved.startsWith(extractDir) || resolved.equals(extractDir)) {
                    throw new BadRequestException("ZIP archive contains unsafe entry path: " + entry.getName());
                }
                String safeName = FilenameSanitizer.sanitize(entry.getName(), "entry_" + entryCount);
                Path target = extractDir.resolve(safeName).normalize();
                if (Files.exists(target)) {
                    String stem = FilenameSanitizer.stripExtension(safeName);
                    String ext = FilenameSanitizer.extractExtension(safeName);
                    target = extractDir.resolve(stem + "_" + entryCount + (ext.isEmpty() ? "" : "." + ext)).normalize();
                }

                long entryBytes = 0;
                try (OutputStream out = Files.newOutputStream(target)) {
                    int read;
                    while ((read = zis.read(buffer)) != -1) {
                        entryBytes += read;
                        totalBytes += read;
                        if (totalBytes > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                            throw new BadRequestException("ZIP archive exceeds maximum uncompressed size limit (100 MB)");
                        }
                        if (entry.getCompressedSize() > 0 && entryBytes > entry.getCompressedSize() * MAX_COMPRESSION_RATIO) {
                            throw new BadRequestException("ZIP archive rejected due to suspicious compression ratio");
                        }
                        out.write(buffer, 0, read);
                    }
                }
                zis.closeEntry();

                String ext = FilenameSanitizer.extractExtension(target.getFileName().toString());
                outputs.add(new ToolOutput(
                        target,
                        target.getFileName().toString(),
                        guessMime(ext),
                        Map.of("sizeBytes", entryBytes)
                ));
            }
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("extractedCount", outputs.size());
        summary.put("totalUncompressedBytes", totalBytes);
        return ToolResult.of(outputs, summary);
    }

    private String guessMime(String ext) {
        return switch (ext) {
            case "pdf" -> FileTypeDetector.MIME_PDF;
            case "docx" -> FileTypeDetector.MIME_DOCX;
            case "doc" -> FileTypeDetector.MIME_DOC;
            case "xlsx" -> FileTypeDetector.MIME_XLSX;
            case "xls" -> FileTypeDetector.MIME_XLS;
            case "pptx" -> FileTypeDetector.MIME_PPTX;
            case "ppt" -> FileTypeDetector.MIME_PPT;
            case "csv" -> FileTypeDetector.MIME_CSV;
            case "tsv" -> FileTypeDetector.MIME_TSV;
            case "png" -> FileTypeDetector.MIME_PNG;
            case "jpg", "jpeg" -> FileTypeDetector.MIME_JPEG;
            case "webp" -> FileTypeDetector.MIME_WEBP;
            case "md" -> FileTypeDetector.MIME_MD;
            case "txt", "log" -> FileTypeDetector.MIME_TXT;
            case "zip" -> FileTypeDetector.MIME_ZIP;
            default -> "application/octet-stream";
        };
    }
}
