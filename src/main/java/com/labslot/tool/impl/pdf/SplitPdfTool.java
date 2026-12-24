package com.labslot.tool.impl.pdf;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileTypeDetector;
import com.labslot.file.FilenameSanitizer;
import com.labslot.tool.ToolDescriptor;
import com.labslot.tool.ToolExecutionContext;
import com.labslot.tool.ToolInput;
import com.labslot.tool.ToolOutput;
import com.labslot.tool.ToolResult;
import com.labslot.tool.WorkPilotTool;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.multipdf.Splitter;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.stereotype.Component;

@Component
public class SplitPdfTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "split_pdf",
            "PDF",
            "Split PDF",
            "Splits a PDF into individual page PDFs inside a ZIP archive, or extracts a specific page range.",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_PDF, FileTypeDetector.MIME_ZIP),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec(
                            "pageRange",
                            "string",
                            "Page range (optional)",
                            false,
                            "",
                            "Example: '1-3' or '2'. Leave blank to split every page into a ZIP."
                    ),
                    new ToolDescriptor.ParamSpec(
                            "outputFileName",
                            "string",
                            "Output file name",
                            false,
                            "split_pages.zip",
                            "Output ZIP (or PDF when extracting a single range)."
                    )
            ),
            "ZIP of individual pages, or a single extracted PDF for a page range"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1) {
            throw new BadRequestException("split_pdf accepts exactly 1 PDF file");
        }
        if (!FileTypeDetector.MIME_PDF.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("split_pdf only accepts PDF files");
        }
        Object rawRange = params.get("pageRange");
        if (rawRange != null && !rawRange.toString().isBlank()) {
            parseRange(rawRange.toString().trim(), Integer.MAX_VALUE);
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String baseName = FilenameSanitizer.stripExtension(input.fileName());
        String rangeText = context.stringParam("pageRange", null);

        try (PDDocument doc = Loader.loadPDF(input.path().toFile())) {
            int totalPages = doc.getNumberOfPages();
            if (rangeText != null) {
                int[] bounds = parseRange(rangeText, totalPages);
                String outName = context.outputNameParam(baseName + "_p" + bounds[0] + "-" + bounds[1] + ".pdf", ".pdf");
                Path outPath = context.workDir().resolve(outName);
                try (PDDocument extracted = new PDDocument()) {
                    for (int p = bounds[0]; p <= bounds[1]; p++) {
                        context.checkCancelled();
                        extracted.importPage(doc.getPage(p - 1));
                    }
                    extracted.save(outPath.toFile());
                }
                Map<String, Object> meta = new LinkedHashMap<>();
                meta.put("pageCount", bounds[1] - bounds[0] + 1);
                meta.put("sourcePageCount", totalPages);
                meta.put("sizeBytes", Files.size(outPath));
                return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
            }

            Splitter splitter = new Splitter();
            List<PDDocument> pages = splitter.split(doc);
            String outName = context.outputNameParam(baseName + "_pages.zip", ".zip");
            Path zipPath = context.workDir().resolve(outName);
            List<String> created = new ArrayList<>();
            try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zipPath))) {
                for (int i = 0; i < pages.size(); i++) {
                    context.checkCancelled();
                    try (PDDocument single = pages.get(i)) {
                        String entryName = baseName + "_page_" + (i + 1) + ".pdf";
                        Path tempPage = context.workDir().resolve(entryName);
                        single.save(tempPage.toFile());
                        zos.putNextEntry(new ZipEntry(entryName));
                        Files.copy(tempPage, zos);
                        zos.closeEntry();
                        Files.deleteIfExists(tempPage);
                        created.add(entryName);
                    }
                }
            }

            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("pageCount", pages.size());
            meta.put("entryCount", created.size());
            meta.put("sizeBytes", Files.size(zipPath));
            return ToolResult.of(List.of(new ToolOutput(zipPath, outName, FileTypeDetector.MIME_ZIP, meta)), meta);
        }
    }

    private int[] parseRange(String raw, int totalPages) {
        try {
            if (raw.contains("-")) {
                String[] parts = raw.split("-", 2);
                int start = Integer.parseInt(parts[0].trim());
                int end = Integer.parseInt(parts[1].trim());
                if (start < 1 || end < start || end > totalPages) {
                    throw new BadRequestException("Invalid pageRange '" + raw + "' (document has " + totalPages + " pages)");
                }
                return new int[]{start, end};
            }
            int single = Integer.parseInt(raw.trim());
            if (single < 1 || single > totalPages) {
                throw new BadRequestException("Invalid pageRange '" + raw + "' (document has " + totalPages + " pages)");
            }
            return new int[]{single, single};
        } catch (NumberFormatException ex) {
            throw new BadRequestException("pageRange must be a page number like '2' or range like '1-3'");
        }
    }
}
