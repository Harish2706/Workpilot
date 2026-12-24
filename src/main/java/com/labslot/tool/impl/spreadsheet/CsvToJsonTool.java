package com.labslot.tool.impl.spreadsheet;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.stereotype.Component;

@Component
public class CsvToJsonTool implements WorkPilotTool {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "csv_to_json",
            "DATA",
            "CSV to JSON",
            "Converts a header-row CSV file into a clean pretty-printed JSON array.",
            List.of("csv"),
            List.of(FileTypeDetector.MIME_CSV),
            List.of(FileTypeDetector.MIME_JSON),
            1,
            1,
            List.of(),
            "Pretty-printed JSON array (.json)"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_CSV.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("csv_to_json requires 1 CSV file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        List<Map<String, String>> rows = new ArrayList<>();
        CSVFormat fmt = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build();
        try (Reader reader = Files.newBufferedReader(input.path(), StandardCharsets.UTF_8);
             CSVParser parser = fmt.parse(reader)) {
            List<String> headers = parser.getHeaderNames();
            for (CSVRecord rec : parser) {
                Map<String, String> obj = new LinkedHashMap<>();
                for (String h : headers) {
                    obj.put(h, rec.isMapped(h) ? rec.get(h) : "");
                }
                rows.add(obj);
            }
        }

        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + ".json",
                ".json"
        );
        Path outPath = context.workDir().resolve(outName);
        String json = MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(rows);
        Files.writeString(outPath, json, StandardCharsets.UTF_8);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("rowCount", rows.size());
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_JSON, meta)), meta);
    }
}
