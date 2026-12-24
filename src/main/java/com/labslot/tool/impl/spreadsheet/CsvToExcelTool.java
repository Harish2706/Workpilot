package com.labslot.tool.impl.spreadsheet;

import java.io.OutputStream;
import java.io.Reader;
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
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

@Component
public class CsvToExcelTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "csv_to_excel",
            "DATA",
            "CSV to Excel",
            "Converts a UTF-8 CSV or TSV file into a formatted XLSX workbook.",
            List.of("csv", "tsv"),
            List.of(FileTypeDetector.MIME_CSV, FileTypeDetector.MIME_TSV),
            List.of(FileTypeDetector.MIME_XLSX),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("sheetName", "string", "Sheet name", false, "Data", "Name of the worksheet."),
                    new ToolDescriptor.ParamSpec("outputFileName", "string", "Output file name", false, "", "Optional XLSX file name.")
            ),
            "Excel workbook (.xlsx)"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1) {
            throw new BadRequestException("csv_to_excel requires exactly 1 CSV or TSV file");
        }
        String mime = inputs.get(0).mimeType();
        if (!FileTypeDetector.MIME_CSV.equals(mime) && !FileTypeDetector.MIME_TSV.equals(mime)) {
            throw new BadRequestException("csv_to_excel only accepts CSV/TSV files");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        boolean isTsv = FileTypeDetector.MIME_TSV.equals(input.mimeType());
        CSVFormat format = isTsv ? CSVFormat.TDF : CSVFormat.DEFAULT;
        String sheetName = sanitizeSheetName(context.stringParam("sheetName", "Data"));
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + ".xlsx",
                ".xlsx"
        );
        Path outPath = context.workDir().resolve(outName);

        int rowCount = 0;
        int colCount = 0;
        try (Reader reader = Files.newBufferedReader(input.path(), StandardCharsets.UTF_8);
             CSVParser parser = format.parse(reader);
             XSSFWorkbook workbook = new XSSFWorkbook();
             OutputStream out = Files.newOutputStream(outPath)) {
            Sheet sheet = workbook.createSheet(sheetName);
            for (CSVRecord record : parser) {
                context.checkCancelled();
                Row row = sheet.createRow(rowCount++);
                int size = record.size();
                if (size > colCount) {
                    colCount = size;
                }
                for (int c = 0; c < size; c++) {
                    row.createCell(c).setCellValue(record.get(c));
                }
            }
            workbook.write(out);
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("sheetName", sheetName);
        meta.put("rowCount", rowCount);
        meta.put("columnCount", colCount);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_XLSX, meta)), meta);
    }

    static String sanitizeSheetName(String raw) {
        String cleaned = raw.replaceAll("[\\\\/?*\\[\\]:]", "_").trim();
        if (cleaned.isEmpty()) {
            return "Data";
        }
        return cleaned.length() > 31 ? cleaned.substring(0, 31) : cleaned;
    }
}
