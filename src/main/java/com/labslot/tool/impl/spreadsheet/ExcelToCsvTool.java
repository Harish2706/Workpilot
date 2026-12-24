package com.labslot.tool.impl.spreadsheet;

import java.io.InputStream;
import java.io.Writer;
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
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

@Component
public class ExcelToCsvTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "excel_to_csv",
            "DATA",
            "Excel to CSV",
            "Exports a worksheet from an XLSX workbook into a UTF-8 CSV file.",
            List.of("xlsx"),
            List.of(FileTypeDetector.MIME_XLSX),
            List.of(FileTypeDetector.MIME_CSV),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("sheetName", "string", "Sheet name (optional)", false, "", "Leave blank to export the first sheet."),
                    new ToolDescriptor.ParamSpec("outputFileName", "string", "Output file name", false, "", "Optional CSV file name.")
            ),
            "UTF-8 CSV file"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_XLSX.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("excel_to_csv requires exactly 1 XLSX file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String targetSheet = context.stringParam("sheetName", null);
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + ".csv",
                ".csv"
        );
        Path outPath = context.workDir().resolve(outName);
        DataFormatter formatter = new DataFormatter();
        int rowCount = 0;

        try (InputStream in = Files.newInputStream(input.path());
             Workbook workbook = new XSSFWorkbook(in);
             Writer writer = Files.newBufferedWriter(outPath, StandardCharsets.UTF_8);
             CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT)) {
            Sheet sheet = targetSheet != null ? workbook.getSheet(targetSheet) : workbook.getSheetAt(0);
            if (sheet == null) {
                throw new BadRequestException("Worksheet not found: " + targetSheet);
            }
            for (Row row : sheet) {
                context.checkCancelled();
                int lastCol = Math.max(0, row.getLastCellNum());
                List<String> values = new ArrayList<>(lastCol);
                for (int c = 0; c < lastCol; c++) {
                    values.add(formatter.formatCellValue(row.getCell(c)));
                }
                printer.printRecord(values);
                rowCount++;
            }
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("rowCount", rowCount);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_CSV, meta)), meta);
    }
}
