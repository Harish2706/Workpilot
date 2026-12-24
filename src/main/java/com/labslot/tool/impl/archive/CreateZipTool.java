package com.labslot.tool.impl.archive;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.fasterxml.jackson.databind.ObjectMapper;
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
public class CreateZipTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "create_zip",
            "ARCHIVE",
            "Create ZIP Archive",
            "Bundles 1 or more files into a single compressed ZIP archive.",
            List.of("pdf", "docx", "doc", "xlsx", "xls", "pptx", "ppt", "csv", "tsv", "png", "jpg", "jpeg", "webp", "txt", "md", "zip"),
            List.of(
                    FileTypeDetector.MIME_PDF,
                    FileTypeDetector.MIME_DOCX,
                    FileTypeDetector.MIME_DOC,
                    FileTypeDetector.MIME_XLSX,
                    FileTypeDetector.MIME_XLS,
                    FileTypeDetector.MIME_PPTX,
                    FileTypeDetector.MIME_PPT,
                    FileTypeDetector.MIME_CSV,
                    FileTypeDetector.MIME_TSV,
                    FileTypeDetector.MIME_PNG,
                    FileTypeDetector.MIME_JPEG,
                    FileTypeDetector.MIME_WEBP,
                    FileTypeDetector.MIME_TXT,
                    FileTypeDetector.MIME_MD,
                    FileTypeDetector.MIME_ZIP
            ),
            List.of(FileTypeDetector.MIME_ZIP),
            1,
            20,
            List.of(
                    new ToolDescriptor.ParamSpec("outputFileName", "string", "Archive name", false, "bundle.zip", "Name of the output ZIP file."),
                    new ToolDescriptor.ParamSpec("includeManifest", "boolean", "Include provenance manifest.json", false, true, "Embed SHA-256 checksums, tool version, and UTC timestamp in manifest.json.")
            ),
            "ZIP archive containing all selected files"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.isEmpty()) {
            throw new BadRequestException("create_zip requires at least 1 input file");
        }
    }

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        String outName = context.outputNameParam("bundle.zip", ".zip");
        boolean includeManifest = Boolean.parseBoolean(String.valueOf(context.params().getOrDefault("includeManifest", true)));
        Path outPath = context.workDir().resolve(outName);
        Set<String> usedNames = new HashSet<>();
        List<Map<String, Object>> manifestEntries = new ArrayList<>();

        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(outPath))) {
            for (ToolInput input : context.inputs()) {
                context.checkCancelled();
                String entryName = uniqueName(FilenameSanitizer.sanitize(input.fileName(), "file"), usedNames);
                zos.putNextEntry(new ZipEntry(entryName));
                Files.copy(input.path(), zos);
                zos.closeEntry();

                if (includeManifest) {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("fileName", entryName);
                    item.put("mimeType", input.mimeType());
                    item.put("sizeBytes", Files.size(input.path()));
                    item.put("sha256", sha256(input.path()));
                    manifestEntries.add(item);
                }
            }
            if (includeManifest) {
                Map<String, Object> manifest = new LinkedHashMap<>();
                manifest.put("schema", "workpilot-provenance/1.0");
                manifest.put("tool", descriptor().name());
                manifest.put("toolVersion", toolVersion());
                manifest.put("generatedAt", Instant.now().toString());
                manifest.put("entries", manifestEntries);
                byte[] manifestBytes = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(manifest);
                String manifestName = uniqueName("manifest.json", usedNames);
                zos.putNextEntry(new ZipEntry(manifestName));
                zos.write(manifestBytes);
                zos.closeEntry();
            }
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("entryCount", usedNames.size());
        meta.put("manifestIncluded", includeManifest);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_ZIP, meta)), meta);
    }

    private String sha256(Path path) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(path)) {
            byte[] buf = new byte[16_384];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
        }
        return HexFormat.of().formatHex(md.digest());
    }

    private String uniqueName(String base, Set<String> used) {
        if (used.add(base)) {
            return base;
        }
        String stem = FilenameSanitizer.stripExtension(base);
        String ext = FilenameSanitizer.extractExtension(base);
        String suffix = ext.isEmpty() ? "" : "." + ext;
        int n = 2;
        while (!used.add(stem + "_" + n + suffix)) {
            n++;
        }
        return stem + "_" + n + suffix;
    }
}
