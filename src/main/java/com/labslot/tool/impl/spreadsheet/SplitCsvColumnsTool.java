package com.labslot.tool.impl.spreadsheet;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileTypeDetector;
import com.labslot.file.FilenameSanitizer;
import com.labslot.tool.ToolDescriptor;
import com.labslot.tool.ToolExecutionContext;
import com.labslot.tool.ToolInput;
import com.labslot.tool.ToolOutput;
import com.labslot.tool.ToolResult;
import com.labslot.tool.WorkPilotTool;
import org.springframework.stereotype.Component;

@Component
public class SplitCsvColumnsTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "split_csv_columns",
            "DATA",
            "Split CSV Column",
            "Splits one column in a CSV or XLSX file into two columns using a delimiter (e.g. Full Name → First + Last).",
            List.of("csv", "xlsx"),
            List.of(FileTypeDetector.MIME_CSV, FileTypeDetector.MIME_XLSX),
            List.of(FileTypeDetector.MIME_CSV, FileTypeDetector.MIME_XLSX),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("column", "string", "Column Name", true, "", "Exact header name to split."),
                    new ToolDescriptor.ParamSpec("delimiter", "string", "Delimiter", false, " ", "Character/text to split on (defaults to space).")
            ),
            "CSV or XLSX with split columns"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1) {
            throw new BadRequestException("split_csv_columns requires 1 CSV or XLSX file");
        }
        String mime = inputs.get(0).mimeType();
        if (!FileTypeDetector.MIME_CSV.equals(mime) && !FileTypeDetector.MIME_XLSX.equals(mime)) {
            throw new BadRequestException("split_csv_columns only accepts CSV or XLSX files");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        boolean isCsv = FileTypeDetector.MIME_CSV.equals(input.mimeType());
        String colName = context.stringParam("column", null);
        if (colName == null) {
            throw new BadRequestException("Specify the column header name to split");
        }
        String delimiter = context.stringParam("delimiter", " ");
        if (delimiter.isEmpty()) delimiter = " ";

        List<List<String>> rows = CleanCsvExcelTool.readRows(input.path(), isCsv);
        if (rows.isEmpty()) {
            throw new BadRequestException("Input file is empty");
        }
        List<String> header = rows.get(0);
        int colIdx = -1;
        for (int i = 0; i < header.size(); i++) {
            if (header.get(i).trim().equalsIgnoreCase(colName)) {
                colIdx = i;
                break;
            }
        }
        if (colIdx < 0) {
            throw new BadRequestException("Column '" + colName + "' not found in header");
        }

        String orig = header.get(colIdx).trim();
        List<List<String>> outRows = new ArrayList<>();
        List<String> newHeader = new ArrayList<>(header);
        newHeader.add(orig + "_part1");
        newHeader.add(orig + "_part2");
        outRows.add(newHeader);

        Pattern pat = Pattern.compile(Pattern.quote(delimiter));
        for (int i = 1; i < rows.size(); i++) {
            List<String> row = new ArrayList<>(rows.get(i));
            String val = colIdx < row.size() ? row.get(colIdx) : "";
            String[] parts = pat.split(val, 2);
            row.add(parts[0].trim());
            row.add(parts.length > 1 ? parts[1].trim() : "");
            outRows.add(row);
        }

        String ext = isCsv ? ".csv" : ".xlsx";
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_split" + ext,
                ext
        );
        Path outPath = context.workDir().resolve(outName);
        CleanCsvExcelTool.writeRows(outPath, outRows, isCsv);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("columnSplit", orig);
        meta.put("rowCount", outRows.size() - 1);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, input.mimeType(), meta)), meta);
    }
}
