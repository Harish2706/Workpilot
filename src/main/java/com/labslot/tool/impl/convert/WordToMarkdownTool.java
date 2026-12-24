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
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

@Component
public class WordToMarkdownTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "word_to_markdown",
            "CONVERT",
            "Word to Markdown",
            "Converts a Word (.docx) document into clean GitHub-Flavored Markdown preserving headings, lists, and tables.",
            List.of("docx"),
            List.of(FileTypeDetector.MIME_DOCX),
            List.of(FileTypeDetector.MIME_MD),
            1,
            1,
            List.of(),
            "GitHub-Flavored Markdown (.md) file"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_DOCX.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("word_to_markdown requires 1 .docx file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        StringBuilder md = new StringBuilder();

        try (InputStream in = Files.newInputStream(input.path());
             XWPFDocument doc = new XWPFDocument(in)) {
            for (IBodyElement el : doc.getBodyElements()) {
                context.checkCancelled();
                if (el instanceof XWPFParagraph p) {
                    String text = p.getText() != null ? p.getText().trim() : "";
                    if (text.isEmpty()) continue;
                    String style = p.getStyle() != null ? p.getStyle().toLowerCase() : "";
                    if (style.contains("heading1") || style.equals("title")) {
                        md.append("# ").append(text).append("\n\n");
                    } else if (style.contains("heading2") || style.equals("subtitle")) {
                        md.append("## ").append(text).append("\n\n");
                    } else if (style.contains("heading3")) {
                        md.append("### ").append(text).append("\n\n");
                    } else if (p.getNumID() != null) {
                        md.append("- ").append(text).append("\n");
                    } else {
                        md.append(text).append("\n\n");
                    }
                } else if (el instanceof XWPFTable table) {
                    List<XWPFTableRow> rows = table.getRows();
                    for (int r = 0; r < rows.size(); r++) {
                        List<String> cells = rows.get(r).getTableCells().stream()
                                .map(XWPFTableCell::getText)
                                .map(t -> t.replace("\n", " ").trim())
                                .toList();
                        md.append("| ").append(String.join(" | ", cells)).append(" |\n");
                        if (r == 0) {
                            md.append("| ").append(String.join(" | ", cells.stream().map(c -> "---").toList())).append(" |\n");
                        }
                    }
                    md.append("\n");
                }
            }
        }

        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + ".md",
                ".md"
        );
        Path outPath = context.workDir().resolve(outName);
        String result = md.toString().trim() + "\n";
        Files.writeString(outPath, result, StandardCharsets.UTF_8);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("characterCount", result.length());
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_MD, meta)), meta);
    }
}
