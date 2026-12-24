package com.labslot.tool.impl.spreadsheet;

import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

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
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.CSVRecord;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

@Component
public class RemoveDuplicatesTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "remove_duplicates",
            "DATA",
            "Remove Duplicates",
            "Removes duplicate rows from a CSV or XLSX file (by all columns or specific header names), preserving first occurrence order.",
            List.of("csv", "xlsx"),
            List.of(FileTypeDetector.MIME_CSV, FileTypeDetector.MIME_XLSX),
            List.of(FileTypeDetector.MIME_CSV, FileTypeDetector.MIME_XLSX),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("keyColumns", "string", "Key columns (optional)", false, "", "Comma-separated column names to deduplicate on. Leave blank to match entire rows."),
                    new ToolDescriptor.ParamSpec("outputFileName", "string", "Output file name", false, "", "Optional output file name.")
            ),
            "Deduplicated CSV or XLSX file matching the input format"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1) {
            throw new BadRequestException("remove_duplicates requires exactly 1 CSV or XLSX file");
        }
        String mime = inputs.get(0).mimeType();
        if (!FileTypeDetector.MIME_CSV.equals(mime) && !FileTypeDetector.MIME_XLSX.equals(mime)) {
            throw new BadRequestException("remove_duplicates only accepts CSV or XLSX files");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        boolean isCsv = FileTypeDetector.MIME_CSV.equals(input.mimeType());
        List<List<String>> rows = isCsv ? readCsv(input.path()) : readXlsx(input.path());
        if (rows.isEmpty()) {
            throw new BadRequestException("Input file contains no rows");
        }

        List<String> header = rows.get(0);
        String keyColsRaw = context.stringParam("keyColumns", null);
        List<Integer> keyIndices = resolveKeyIndices(header, keyColsRaw);

        Set<String> seen = new HashSet<>();
        List<List<String>> kept = new ArrayList<>();
        kept.add(header);
        int removed = 0;

        for (int i = 1; i < rows.size(); i++) {
            context.checkCancelled();
            List<String> row = rows.get(i);
            String signature = buildSignature(row, keyIndices);
            if (seen.add(signature)) {
                kept.add(row);
            } else {
                removed++;
            }
        }

        String ext = isCsv ? ".csv" : ".xlsx";
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_deduped" + ext,
                ext
        );
        Path outPath = context.workDir().resolve(outName);
        if (isCsv) {
            writeCsv(outPath, kept);
        } else {
            writeXlsx(outPath, kept);
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("originalRowCount", rows.size() - 1);
        meta.put("uniqueRowCount", kept.size() - 1);
        meta.put("removedDuplicates", removed);
        meta.put("keyColumns", keyColsRaw != null ? keyColsRaw : "ALL_COLUMNS");
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, input.mimeType(), meta)), meta);
    }

    private List<Integer> resolveKeyIndices(List<String> header, String keyColsRaw) {
        if (keyColsRaw == null) {
            return List.of();
        }
        List<String> requested = Arrays.stream(keyColsRaw.split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .toList();
        List<Integer> indices = new ArrayList<>();
        for (String col : requested) {
            int found = -1;
            for (int i = 0; i < header.size(); i++) {
                if (header.get(i).trim().toLowerCase(Locale.ROOT).equals(col)) {
                    found = i;
                    break;
                }
            }
            if (found < 0) {
                throw new BadRequestException("Key column not found in header: '" + col + "'");
            }
            indices.add(found);
        }
        return indices;
    }

    private String buildSignature(List<String> row, List<Integer> keyIndices) {
        StringBuilder sb = new StringBuilder();
        if (keyIndices.isEmpty()) {
            for (String cell : row) {
                sb.append(cell.trim().toLowerCase(Locale.ROOT)).append('\u001F');
            }
        } else {
            for (int idx : keyIndices) {
                String cell = idx < row.size() ? row.get(idx) : "";
                sb.append(cell.trim().toLowerCase(Locale.ROOT)).append('\u001F');
            }
        }
        return sb.toString();
    }

    private List<List<String>> readCsv(Path path) throws Exception {
        List<List<String>> rows = new ArrayList<>();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8);
             CSVParser parser = CSVFormat.DEFAULT.parse(reader)) {
            for (CSVRecord record : parser) {
                List<String> row = new ArrayList<>(record.size());
                record.forEach(row::add);
                rows.add(row);
            }
        }
        return rows;
    }

    private List<List<String>> readXlsx(Path path) throws Exception {
        List<List<String>> rows = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();
        try (InputStream in = Files.newInputStream(path);
             Workbook workbook = new XSSFWorkbook(in)) {
            Sheet sheet = workbook.getSheetAt(0);
            for (Row row : sheet) {
                int lastCol = Math.max(0, row.getLastCellNum());
                List<String> vals = new ArrayList<>(lastCol);
                for (int c = 0; c < lastCol; c++) {
                    vals.add(formatter.formatCellValue(row.getCell(c)));
                }
                rows.add(vals);
            }
        }
        return rows;
    }

    private void writeCsv(Path path, List<List<String>> rows) throws Exception {
        try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8);
             CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT)) {
            for (List<String> row : rows) {
                printer.printRecord(row);
            }
        }
    }

    private void writeXlsx(Path path, List<List<String>> rows) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook();
             OutputStream out = Files.newOutputStream(path)) {
            Sheet sheet = wb.createSheet("Deduplicated");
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
}
