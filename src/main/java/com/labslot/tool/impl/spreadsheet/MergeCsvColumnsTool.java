package com.labslot.tool.impl.spreadsheet;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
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
import org.springframework.stereotype.Component;

@Component
public class MergeCsvColumnsTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "merge_csv_columns",
            "DATA",
            "Merge CSV Columns",
            "Joins 2 or more columns into one combined column (e.g. First + Last → Full Name).",
            List.of("csv", "xlsx"),
            List.of(FileTypeDetector.MIME_CSV, FileTypeDetector.MIME_XLSX),
            List.of(FileTypeDetector.MIME_CSV, FileTypeDetector.MIME_XLSX),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("columns", "string", "Columns (comma-separated)", true, "", "Header names to join, e.g. first_name,last_name"),
                    new ToolDescriptor.ParamSpec("separator", "string", "Separator", false, " ", "Text inserted between values (defaults to space)."),
                    new ToolDescriptor.ParamSpec("targetName", "string", "New Column Name", false, "merged", "Header name for the new combined column.")
            ),
            "CSV or XLSX with merged column"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1) {
            throw new BadRequestException("merge_csv_columns requires 1 CSV or XLSX file");
        }
        String mime = inputs.get(0).mimeType();
        if (!FileTypeDetector.MIME_CSV.equals(mime) && !FileTypeDetector.MIME_XLSX.equals(mime)) {
            throw new BadRequestException("merge_csv_columns only accepts CSV or XLSX files");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        boolean isCsv = FileTypeDetector.MIME_CSV.equals(input.mimeType());
        List<String> requested = Arrays.stream(context.stringParam("columns", "").split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        if (requested.size() < 2) {
            throw new BadRequestException("Provide at least 2 column names separated by commas");
        }
        String sep = context.params().containsKey("separator")
                ? String.valueOf(context.params().get("separator"))
                : " ";
        String targetName = context.stringParam("targetName", "merged");

        List<List<String>> rows = CleanCsvExcelTool.readRows(input.path(), isCsv);
        if (rows.isEmpty()) {
            throw new BadRequestException("Input file is empty");
        }
        List<String> header = rows.get(0);
        List<Integer> indices = new ArrayList<>();
        for (String req : requested) {
            int idx = -1;
            for (int i = 0; i < header.size(); i++) {
                if (header.get(i).trim().equalsIgnoreCase(req)) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0) {
                throw new BadRequestException("Column '" + req + "' not found in header");
            }
            indices.add(idx);
        }

        List<List<String>> outRows = new ArrayList<>();
        List<String> newHeader = new ArrayList<>(header);
        newHeader.add(targetName);
        outRows.add(newHeader);

        for (int i = 1; i < rows.size(); i++) {
            List<String> row = new ArrayList<>(rows.get(i));
            List<String> parts = new ArrayList<>();
            for (int idx : indices) {
                String v = idx < row.size() ? row.get(idx).trim() : "";
                if (!v.isEmpty()) parts.add(v);
            }
            row.add(String.join(sep, parts));
            outRows.add(row);
        }

        String ext = isCsv ? ".csv" : ".xlsx";
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_merged_cols" + ext,
                ext
        );
        Path outPath = context.workDir().resolve(outName);
        CleanCsvExcelTool.writeRows(outPath, outRows, isCsv);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("targetColumn", targetName);
        meta.put("rowCount", outRows.size() - 1);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, input.mimeType(), meta)), meta);
    }
}
