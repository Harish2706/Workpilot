package com.labslot.tool.impl.pdf;

import java.io.OutputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

@Component
public class PdfToExcelTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "pdf_to_excel",
            "PDF",
            "PDF to Excel / CSV (Best-Effort)",
            "Extracts tabular rows from a text-based PDF into an Excel (.xlsx) workbook or CSV file using column-spacing heuristics.",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_XLSX, FileTypeDetector.MIME_CSV),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("format", "string", "Output Format", false, "xlsx", "Choose xlsx or csv.")
            ),
            "Extracted XLSX workbook or CSV file"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_PDF.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("pdf_to_excel requires exactly 1 PDF file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String fmt = context.stringParam("format", "xlsx").toLowerCase(Locale.ROOT);
        if (!"xlsx".equals(fmt) && !"csv".equals(fmt)) {
            throw new BadRequestException("format must be xlsx or csv");
        }

        List<List<String>> rows = new ArrayList<>();
        int pageCount;
        try (PDDocument pdf = Loader.loadPDF(input.path().toFile())) {
            pageCount = pdf.getNumberOfPages();
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String fullText = stripper.getText(pdf);
            if (fullText != null) {
                for (String rawLine : fullText.replace("\r\n", "\n").split("\n")) {
                    context.checkCancelled();
                    String line = rawLine.stripTrailing();
                    if (line.isBlank()) continue;
                    // Split on 2+ spaces, tabs, or pipes to approximate table columns
                    String[] cells = line.trim().split("\\t|\\s*\\|\\s*|\\s{2,}");
                    List<String> row = new ArrayList<>(cells.length);
                    for (String c : cells) {
                        row.add(c.trim());
                    }
                    rows.add(row);
                }
            }
        }

        String ext = "." + fmt;
        String outMime = "csv".equals(fmt) ? FileTypeDetector.MIME_CSV : FileTypeDetector.MIME_XLSX;
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_tables" + ext,
                ext
        );
        Path outPath = context.workDir().resolve(outName);

        if ("csv".equals(fmt)) {
            try (Writer writer = Files.newBufferedWriter(outPath, StandardCharsets.UTF_8);
                 CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT)) {
                for (List<String> row : rows) {
                    printer.printRecord(row);
                }
            }
        } else {
            try (XSSFWorkbook wb = new XSSFWorkbook();
                 OutputStream out = Files.newOutputStream(outPath)) {
                Sheet sheet = wb.createSheet("Extracted");
                for (int r = 0; r < rows.size(); r++) {
                    Row row = sheet.createRow(r);
                    List<String> vals = rows.get(r);
                    for (int c = 0; c < vals.size(); c++) {
                        row.createCell(c).setCellValue(vals.get(c));
                    }
                }
                wb.write(out);
            }
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("pageCount", pageCount);
        meta.put("rowCount", rows.size());
        meta.put("format", fmt);
        meta.put("mode", "best-effort-table");
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, outMime, meta)), meta);
    }
}
