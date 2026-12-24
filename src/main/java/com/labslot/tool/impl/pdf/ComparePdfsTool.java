package com.labslot.tool.impl.pdf;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileTypeDetector;
import com.labslot.tool.ToolDescriptor;
import com.labslot.tool.ToolExecutionContext;
import com.labslot.tool.ToolInput;
import com.labslot.tool.ToolOutput;
import com.labslot.tool.ToolResult;
import com.labslot.tool.WorkPilotTool;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

@Component
public class ComparePdfsTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "compare_pdfs",
            "PDF",
            "Compare PDFs",
            "Compares extracted text from two PDFs line by line and writes a clean difference report (.txt).",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_TXT),
            2,
            2,
            List.of(),
            "Line-by-line text diff report (.txt)"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 2) {
            throw new BadRequestException("compare_pdfs requires exactly 2 PDF files");
        }
        for (ToolInput in : inputs) {
            if (!FileTypeDetector.MIME_PDF.equals(in.mimeType())) {
                throw new BadRequestException("compare_pdfs only accepts PDF files: " + in.fileName());
            }
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput a = context.inputs().get(0);
        ToolInput b = context.inputs().get(1);

        List<String> linesA = extractLines(a.path());
        List<String> linesB = extractLines(b.path());
        int max = Math.max(linesA.size(), linesB.size());

        StringBuilder report = new StringBuilder();
        report.append("PDF Comparison Report\n");
        report.append("A: ").append(a.fileName()).append(" (").append(linesA.size()).append(" lines)\n");
        report.append("B: ").append(b.fileName()).append(" (").append(linesB.size()).append(" lines)\n");
        report.append("------------------------------------------------------------\n");

        int diffs = 0;
        for (int i = 0; i < max; i++) {
            String la = i < linesA.size() ? linesA.get(i) : "";
            String lb = i < linesB.size() ? linesB.get(i) : "";
            if (!la.equals(lb)) {
                diffs++;
                report.append("Line ").append(i + 1).append(":\n");
                report.append("  - A: ").append(la).append('\n');
                report.append("  + B: ").append(lb).append('\n');
            }
        }
        if (diffs == 0) {
            report.append("No text differences found.\n");
        }

        String outName = context.outputNameParam("pdf_diff.txt", ".txt");
        Path outPath = context.workDir().resolve(outName);
        Files.writeString(outPath, report.toString(), StandardCharsets.UTF_8);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("differencesFound", diffs);
        meta.put("linesA", linesA.size());
        meta.put("linesB", linesB.size());
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_TXT, meta)), meta);
    }

    private List<String> extractLines(Path pdfPath) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdfPath.toFile())) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String text = stripper.getText(doc);
            if (text == null || text.isBlank()) return List.of();
            return Arrays.stream(text.replace("\r\n", "\n").split("\n"))
                    .map(String::trim)
                    .toList();
        }
    }
}
