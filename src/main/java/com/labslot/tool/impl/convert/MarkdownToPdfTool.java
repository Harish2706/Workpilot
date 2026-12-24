package com.labslot.tool.impl.convert;

import java.awt.Color;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Component;

@Component
public class MarkdownToPdfTool implements WorkPilotTool {

    private static final float MARGIN = 48f;

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "markdown_to_pdf",
            "CONVERT",
            "Markdown to PDF",
            "Renders Markdown (.md) or plain text (.txt) with clean headings, bullets, code lines, and pagination into a PDF.",
            List.of("md", "txt"),
            List.of(FileTypeDetector.MIME_MD, FileTypeDetector.MIME_TXT),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("outputFileName", "string", "Output PDF name", false, "", "Optional output file name.")
            ),
            "Styled paginated PDF"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1) {
            throw new BadRequestException("markdown_to_pdf requires 1 MD or TXT file");
        }
        String mime = inputs.get(0).mimeType();
        if (!FileTypeDetector.MIME_MD.equals(mime) && !FileTypeDetector.MIME_TXT.equals(mime)) {
            throw new BadRequestException("markdown_to_pdf only accepts Markdown (.md) or TXT files");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String raw = Files.readString(input.path(), StandardCharsets.UTF_8);
        String[] lines = raw.replace("\r\n", "\n").split("\n", -1);

        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + ".pdf",
                ".pdf"
        );
        Path outPath = context.workDir().resolve(outName);
        int pageCount;

        PDType1Font bodyFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        PDType1Font boldFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        PDType1Font monoFont = new PDType1Font(Standard14Fonts.FontName.COURIER);

        try (PDDocument doc = new PDDocument()) {
            PDRectangle size = PDRectangle.A4;
            float usableW = size.getWidth() - 2 * MARGIN;
            float y = size.getHeight() - MARGIN;
            PDPage page = new PDPage(size);
            doc.addPage(page);
            PDPageContentStream cs = new PDPageContentStream(doc, page);
            boolean inCodeBlock = false;

            try {
                for (String rawLine : lines) {
                    context.checkCancelled();
                    if (rawLine.trim().startsWith("```")) {
                        inCodeBlock = !inCodeBlock;
                        y -= 6f;
                        continue;
                    }

                    PDType1Font font = bodyFont;
                    float fontSize = 10.5f;
                    float leading = 15f;
                    Color color = new Color(25, 25, 25);
                    String text = rawLine;
                    float indent = 0f;

                    if (inCodeBlock) {
                        font = monoFont;
                        fontSize = 9.2f;
                        leading = 13f;
                        color = new Color(55, 55, 55);
                        indent = 12f;
                    } else if (text.startsWith("# ")) {
                        font = boldFont;
                        fontSize = 19f;
                        leading = 26f;
                        text = text.substring(2).trim();
                        y -= 4f;
                    } else if (text.startsWith("## ")) {
                        font = boldFont;
                        fontSize = 14.5f;
                        leading = 21f;
                        text = text.substring(3).trim();
                        y -= 3f;
                    } else if (text.startsWith("### ")) {
                        font = boldFont;
                        fontSize = 12f;
                        leading = 18f;
                        text = text.substring(4).trim();
                    } else if (text.startsWith("- ") || text.startsWith("* ")) {
                        text = "* " + text.substring(2).trim();
                        indent = 12f;
                    } else if (text.startsWith("> ")) {
                        text = "| " + text.substring(2).trim();
                        color = new Color(85, 85, 85);
                        indent = 12f;
                    }

                    // Strip simple inline markdown markers for clean WinAnsi rendering
                    if (!inCodeBlock) {
                        text = text.replace("**", "").replace("__", "").replace("`", "");
                    }
                    String safe = sanitizeWinAnsi(text);

                    List<String> wrapped = wrap(safe, font, fontSize, usableW - indent);
                    for (String segment : wrapped) {
                        if (y < MARGIN + leading) {
                            cs.close();
                            page = new PDPage(size);
                            doc.addPage(page);
                            cs = new PDPageContentStream(doc, page);
                            y = size.getHeight() - MARGIN;
                        }
                        if (!segment.isEmpty()) {
                            cs.beginText();
                            cs.setNonStrokingColor(color);
                            cs.setFont(font, fontSize);
                            cs.newLineAtOffset(MARGIN + indent, y);
                            cs.showText(segment);
                            cs.endText();
                        }
                        y -= leading;
                    }
                }
            } finally {
                cs.close();
            }
            pageCount = doc.getNumberOfPages();
            doc.save(outPath.toFile());
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("pageCount", pageCount);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
    }

    private List<String> wrap(String text, PDType1Font font, float fontSize, float maxWidth) throws Exception {
        if (text.isEmpty()) return List.of("");
        List<String> result = new ArrayList<>();
        String[] words = text.split(" ");
        StringBuilder current = new StringBuilder();
        for (String w : words) {
            String candidate = current.isEmpty() ? w : current + " " + w;
            float width = font.getStringWidth(candidate) / 1000f * fontSize;
            if (width > maxWidth && !current.isEmpty()) {
                result.add(current.toString());
                current = new StringBuilder(w);
            } else {
                current = new StringBuilder(candidate);
            }
        }
        if (!current.isEmpty()) result.add(current.toString());
        return result;
    }

    private String sanitizeWinAnsi(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            if (c >= 0x20 && c <= 0x7E) {
                sb.append(c);
            } else if (c == '\t') {
                sb.append("    ");
            } else if (c >= 0xA0 && c <= 0xFF) {
                sb.append(c);
            } else {
                sb.append(' ');
            }
        }
        return sb.toString();
    }
}
