package com.labslot.tool.impl.archive;

import java.nio.charset.StandardCharsets;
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
public class ListArchiveContentsTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "list_archive_contents",
            "ARCHIVE",
            "List Archive Contents",
            "Inspects a ZIP archive and outputs a plain-text manifest of contained files and sizes.",
            List.of("zip"),
            List.of(FileTypeDetector.MIME_ZIP),
            List.of(FileTypeDetector.MIME_TXT),
            1,
            1,
            List.of(),
            "Plain-text manifest (.txt) listing entries and sizes"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_ZIP.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("list_archive_contents requires exactly 1 ZIP archive");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        List<String> lines = new ArrayList<>();
        lines.add("Archive: " + input.fileName());
        lines.add("---");
        int count = 0;

        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(input.path()))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    count++;
                    String sizeText = entry.getSize() >= 0 ? entry.getSize() + " bytes" : "unknown size";
                    lines.add(entry.getName() + " (" + sizeText + ")");
                }
                if (count >= 5000) {
                    lines.add("... truncated at 5000 entries");
                    break;
                }
                zis.closeEntry();
            }
        }

        String outName = FilenameSanitizer.stripExtension(input.fileName()) + "_contents.txt";
        Path outPath = context.workDir().resolve(outName);
        Files.writeString(outPath, String.join("\n", lines) + "\n", StandardCharsets.UTF_8);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("entryCount", count);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_TXT, meta)), meta);
    }
}
