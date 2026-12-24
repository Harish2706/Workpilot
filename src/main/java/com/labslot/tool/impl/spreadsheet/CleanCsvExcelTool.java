package com.labslot.tool.impl.spreadsheet;

import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
public class CleanCsvExcelTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "clean_csv_excel",
            "DATA",
            "Clean CSV / Excel",
            "Trims whitespace, normalizes header names, drops empty rows, and removes duplicates in one pass.",
            List.of("csv", "xlsx"),
            List.of(FileTypeDetector.MIME_CSV, FileTypeDetector.MIME_XLSX),
            List.of(FileTypeDetector.MIME_CSV, FileTypeDetector.MIME_XLSX),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("normalizeHeaders", "string", "Normalize Headers? (true/false)", false, "true", "Lowercase snake_case header names."),
                    new ToolDescriptor.ParamSpec("deduplicate", "string", "Remove Duplicates? (true/false)", false, "true", "Drop exact duplicate rows.")
            ),
            "Cleaned CSV or XLSX file matching input format"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1) {
            throw new BadRequestException("clean_csv_excel requires 1 CSV or XLSX file");
        }
        String mime = inputs.get(0).mimeType();
        if (!FileTypeDetector.MIME_CSV.equals(mime) && !FileTypeDetector.MIME_XLSX.equals(mime)) {
            throw new BadRequestException("clean_csv_excel only accepts CSV or XLSX files");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        boolean isCsv = FileTypeDetector.MIME_CSV.equals(input.mimeType());
        boolean normHeaders = Boolean.parseBoolean(context.stringParam("normalizeHeaders", "true"));
        boolean dedup = Boolean.parseBoolean(context.stringParam("deduplicate", "true"));

        List<List<String>> raw = readRows(input.path(), isCsv);
        if (raw.isEmpty()) {
            throw new BadRequestException("Input file has no rows");
        }

        List<String> header = raw.get(0).stream()
                .map(c -> normHeaders ? normalizeHeader(c) : c.trim())
                .toList();

        List<List<String>> cleaned = new ArrayList<>();
        cleaned.add(header);
        Set<String> seen = new HashSet<>();
        int emptyDropped = 0;
        int dupesDropped = 0;

        for (int i = 1; i < raw.size(); i++) {
            List<String> row = raw.get(i).stream().map(c -> c.trim().replaceAll("\\s+", " ")).toList();
            boolean allEmpty = row.stream().allMatch(String::isEmpty);
            if (allEmpty) {
                emptyDropped++;
                continue;
            }
            if (dedup) {
                String sig = String.join("\u001F", row).toLowerCase(Locale.ROOT);
                if (!seen.add(sig)) {
                    dupesDropped++;
                    continue;
                }
            }
            cleaned.add(row);
        }

        String ext = isCsv ? ".csv" : ".xlsx";
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_cleaned" + ext,
                ext
        );
        Path outPath = context.workDir().resolve(outName);
        writeRows(outPath, cleaned, isCsv);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("originalRowCount", raw.size() - 1);
        meta.put("cleanedRowCount", cleaned.size() - 1);
        meta.put("emptyRowsDropped", emptyDropped);
        meta.put("duplicatesDropped", dupesDropped);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, input.mimeType(), meta)), meta);
    }

    private String normalizeHeader(String h) {
        String s = h.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
        return s.isEmpty() ? "column" : s;
    }

    static List<List<String>> readRows(Path path, boolean isCsv) throws Exception {
        List<List<String>> rows = new ArrayList<>();
        if (isCsv) {
            try (Reader r = Files.newBufferedReader(path, StandardCharsets.UTF_8);
                 CSVParser parser = CSVFormat.DEFAULT.parse(r)) {
                for (CSVRecord rec : parser) {
                    List<String> row = new ArrayList<>(rec.size());
                    rec.forEach(row::add);
                    rows.add(row);
                }
            }
        } else {
            DataFormatter fmt = new DataFormatter();
            try (InputStream in = Files.newInputStream(path);
                 Workbook wb = new XSSFWorkbook(in)) {
                Sheet sheet = wb.getSheetAt(0);
                for (Row row : sheet) {
                    int last = Math.max(0, row.getLastCellNum());
                    List<String> vals = new ArrayList<>(last);
                    for (int c = 0; c < last; c++) {
                        vals.add(fmt.formatCellValue(row.getCell(c)));
                    }
                    rows.add(vals);
                }
            }
        }
        return rows;
    }

    static void writeRows(Path path, List<List<String>> rows, boolean isCsv) throws Exception {
        if (isCsv) {
            try (Writer w = Files.newBufferedWriter(path, StandardCharsets.UTF_8);
                 CSVPrinter p = new CSVPrinter(w, CSVFormat.DEFAULT)) {
                for (List<String> row : rows) p.printRecord(row);
            }
        } else {
            try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(path)) {
                Sheet sheet = wb.createSheet("Cleaned");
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
}
