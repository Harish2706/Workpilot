package com.labslot.tool.impl.spreadsheet;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

@Component
public class MergeExcelTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "merge_excel",
            "DATA",
            "Merge Excel Files",
            "Merges 2 or more XLSX workbooks into a single workbook (combines rows on one sheet when headers match, otherwise keeps separate sheets).",
            List.of("xlsx"),
            List.of(FileTypeDetector.MIME_XLSX),
            List.of(FileTypeDetector.MIME_XLSX),
            2,
            10,
            List.of(
                    new ToolDescriptor.ParamSpec("outputFileName", "string", "Output file name", false, "merged.xlsx", "Output XLSX file name.")
            ),
            "Single merged XLSX workbook"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() < 2) {
            throw new BadRequestException("merge_excel requires at least 2 XLSX files");
        }
        for (ToolInput input : inputs) {
            if (!FileTypeDetector.MIME_XLSX.equals(input.mimeType())) {
                throw new BadRequestException("merge_excel only accepts XLSX files, got: " + input.fileName());
            }
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        String outName = context.outputNameParam("merged.xlsx", ".xlsx");
        Path outPath = context.workDir().resolve(outName);
        DataFormatter formatter = new DataFormatter();
        List<String> warnings = new ArrayList<>();

        int totalDataRows = 0;
        boolean combinedSingleSheet = true;
        List<String> expectedHeader = null;

        // First pass: check if first sheets share identical headers
        for (ToolInput input : context.inputs()) {
            try (InputStream in = Files.newInputStream(input.path());
                 Workbook wb = new XSSFWorkbook(in)) {
                Sheet sheet = wb.getSheetAt(0);
                List<String> header = readRow(sheet.getRow(sheet.getFirstRowNum()), formatter);
                if (expectedHeader == null) {
                    expectedHeader = header;
                } else if (!expectedHeader.equals(header)) {
                    combinedSingleSheet = false;
                    break;
                }
            }
        }

        try (XSSFWorkbook outputWb = new XSSFWorkbook();
             OutputStream out = Files.newOutputStream(outPath)) {
            if (combinedSingleSheet && expectedHeader != null && !expectedHeader.isEmpty()) {
                Sheet mergedSheet = outputWb.createSheet("Merged");
                int targetRowIdx = 0;
                Row headerRow = mergedSheet.createRow(targetRowIdx++);
                for (int c = 0; c < expectedHeader.size(); c++) {
                    headerRow.createCell(c).setCellValue(expectedHeader.get(c));
                }
                for (ToolInput input : context.inputs()) {
                    context.checkCancelled();
                    try (InputStream in = Files.newInputStream(input.path());
                         Workbook wb = new XSSFWorkbook(in)) {
                        Sheet sheet = wb.getSheetAt(0);
                        int firstRow = sheet.getFirstRowNum();
                        for (Row row : sheet) {
                            if (row.getRowNum() == firstRow) {
                                continue;
                            }
                            List<String> vals = readRow(row, formatter);
                            if (vals.stream().allMatch(String::isEmpty)) {
                                continue;
                            }
                            Row target = mergedSheet.createRow(targetRowIdx++);
                            for (int c = 0; c < vals.size(); c++) {
                                target.createCell(c).setCellValue(vals.get(c));
                            }
                            totalDataRows++;
                        }
                    }
                }
            } else {
                warnings.add("Headers differed across workbooks; merged as separate sheets instead of combining rows.");
                int sheetIdx = 1;
                for (ToolInput input : context.inputs()) {
                    context.checkCancelled();
                    try (InputStream in = Files.newInputStream(input.path());
                         Workbook wb = new XSSFWorkbook(in)) {
                        for (int s = 0; s < wb.getNumberOfSheets(); s++) {
                            Sheet src = wb.getSheetAt(s);
                            String name = CsvToExcelTool.sanitizeSheetName("S" + sheetIdx++ + "_" + src.getSheetName());
                            Sheet dst = outputWb.createSheet(name);
                            int rIdx = 0;
                            for (Row row : src) {
                                List<String> vals = readRow(row, formatter);
                                Row target = dst.createRow(rIdx++);
                                for (int c = 0; c < vals.size(); c++) {
                                    target.createCell(c).setCellValue(vals.get(c));
                                }
                                totalDataRows++;
                            }
                        }
                    }
                }
            }
            outputWb.write(out);
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("mode", combinedSingleSheet ? "COMBINED_ROWS" : "SEPARATE_SHEETS");
        meta.put("sourceCount", context.inputs().size());
        meta.put("rowCount", totalDataRows);
        meta.put("sizeBytes", Files.size(outPath));
        return new ToolResult(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_XLSX, meta)), meta, warnings);
    }

    private List<String> readRow(Row row, DataFormatter formatter) {
        if (row == null) {
            return List.of();
        }
        int lastCol = Math.max(0, row.getLastCellNum());
        List<String> values = new ArrayList<>(lastCol);
        for (int c = 0; c < lastCol; c++) {
            values.add(formatter.formatCellValue(row.getCell(c)));
        }
        return values;
    }
}
