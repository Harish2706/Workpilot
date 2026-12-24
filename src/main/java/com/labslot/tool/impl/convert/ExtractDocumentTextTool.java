package com.labslot.tool.impl.convert;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileTypeDetector;
import com.labslot.file.FilenameSanitizer;
import com.labslot.tool.ToolDescriptor;
import com.labslot.tool.ToolExecutionContext;
import com.labslot.tool.ToolInput;
import com.labslot.tool.ToolOutput;
import com.labslot.tool.ToolResult;
import com.labslot.tool.WorkPilotTool;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Component;

@Component
public class ExtractDocumentTextTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "extract_document_text",
            "CONVERT",
            "Extract Doc Text",
            "Extracts clean plain text from Word (.docx/.doc), TXT, or Markdown (.md) files.",
            List.of("docx", "doc", "txt", "md"),
            List.of(
                    FileTypeDetector.MIME_DOCX,
                    FileTypeDetector.MIME_DOC,
                    FileTypeDetector.MIME_TXT,
                    FileTypeDetector.MIME_MD
            ),
            List.of(FileTypeDetector.MIME_TXT),
            1,
            1,
            List.of(),
            "Extracted plain text (.txt) file"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.DOCUMENT_MIMES.contains(inputs.get(0).mimeType())) {
            throw new BadRequestException("extract_document_text requires 1 DOCX, DOC, TXT, or MD file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String text = switch (input.mimeType()) {
            case FileTypeDetector.MIME_DOCX -> {
                try (InputStream in = Files.newInputStream(input.path());
                     XWPFDocument doc = new XWPFDocument(in);
                     XWPFWordExtractor extractor = new XWPFWordExtractor(doc)) {
                    yield extractor.getText();
                }
            }
            case FileTypeDetector.MIME_DOC -> {
                try (InputStream in = Files.newInputStream(input.path());
                     HWPFDocument doc = new HWPFDocument(in);
                     WordExtractor extractor = new WordExtractor(doc)) {
                    yield extractor.getText();
                }
            }
            default -> Files.readString(input.path(), StandardCharsets.UTF_8);
        };

        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_text.txt",
                ".txt"
        );
        Path outPath = context.workDir().resolve(outName);
        Files.writeString(outPath, text != null ? text : "", StandardCharsets.UTF_8);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("characterCount", text != null ? text.length() : 0);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_TXT, meta)), meta);
    }
}
