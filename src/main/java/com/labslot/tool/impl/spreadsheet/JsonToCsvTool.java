package com.labslot.tool.impl.spreadsheet;

import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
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
import org.apache.commons.csv.CSVPrinter;
import org.springframework.stereotype.Component;

@Component
public class JsonToCsvTool implements WorkPilotTool {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "json_to_csv",
            "DATA",
            "JSON to CSV",
            "Converts a JSON array of objects into a clean CSV spreadsheet.",
            List.of("json"),
            List.of(FileTypeDetector.MIME_JSON),
            List.of(FileTypeDetector.MIME_CSV),
            1,
            1,
            List.of(),
            "Converted CSV file (.csv)"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_JSON.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("json_to_csv requires 1 JSON file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        JsonNode root = MAPPER.readTree(Files.readString(input.path(), StandardCharsets.UTF_8));
        if (!root.isArray() || root.isEmpty()) {
            throw new BadRequestException("JSON file must contain a non-empty array of objects");
        }

        Set<String> headerSet = new LinkedHashSet<>();
        for (JsonNode item : root) {
            if (!item.isObject()) {
                throw new BadRequestException("Each item in the JSON array must be an object");
            }
            item.fieldNames().forEachRemaining(headerSet::add);
        }
        List<String> headers = new ArrayList<>(headerSet);

        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + ".csv",
                ".csv"
        );
        Path outPath = context.workDir().resolve(outName);

        try (Writer writer = Files.newBufferedWriter(outPath, StandardCharsets.UTF_8);
             CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT)) {
            printer.printRecord(headers);
            for (JsonNode item : root) {
                List<String> row = new ArrayList<>(headers.size());
                for (String h : headers) {
                    JsonNode val = item.get(h);
                    row.add(val == null || val.isNull() ? "" : val.isValueNode() ? val.asText() : val.toString());
                }
                printer.printRecord(row);
            }
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("rowCount", root.size());
        meta.put("columnCount", headers.size());
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_CSV, meta)), meta);
    }
}
