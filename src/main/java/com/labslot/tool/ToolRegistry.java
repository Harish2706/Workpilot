package com.labslot.tool;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.labslot.common.BadRequestException;
import org.springframework.stereotype.Component;

@Component
public class ToolRegistry {

    /**
     * Single source of truth ordering every backend tool from most-used everyday
     * tasks to specialized operations. Exposed via ToolDescriptor.popularityRank
     * and reflected directly in GET /api/tools.
     */
    private static final List<String> POPULARITY_ORDER = List.of(
            // Top everyday PDF
            "merge_pdf",
            "insert_pdf",
            "compress_pdf_target",
            "compress_pdf",
            "images_to_pdf",
            "split_pdf",
            "delete_pdf_pages",
            "pdf_to_word",
            "pdf_to_images",
            "document_to_pdf",
            "spreadsheet_to_pdf",
            "protect_pdf",
            "unlock_pdf",
            "rotate_pdf",
            "reorder_pdf",
            "nup_pdf",
            "page_numbers_pdf",
            "watermark_pdf",
            "embed_signature_pdf",
            "pdf_header_footer",
            "add_date_to_pdf",
            "flatten_pdf_form",
            "compare_pdfs",
            "remove_pdf_watermark",
            "pdf_to_excel",
            "extract_pdf_text",
            "redact_pdf",
            "remove_pdf_metadata",
            "validate_pdf",
            // Images
            "resize_image",
            "compress_image",
            "convert_image",
            "crop_image",
            "remove_white_bg",
            "extract_signature",
            "blur_redact_image",
            "stitch_images",
            "batch_image_process",
            "image_watermark",
            "remove_image_metadata",
            "rotate_image",
            // Spreadsheets & CSV
            "clean_csv_excel",
            "merge_excel",
            "remove_duplicates",
            "csv_to_excel",
            "excel_to_csv",
            "csv_to_json",
            "json_to_csv",
            "split_csv_columns",
            "merge_csv_columns",
            // Word, Text & Slides
            "markdown_to_pdf",
            "html_to_pdf",
            "word_to_markdown",
            "extract_document_text",
            "presentation_to_pdf",
            "remove_office_metadata",
            // Archives
            "create_zip",
            "extract_zip",
            "list_archive_contents"
    );

    private final Map<String, WorkPilotTool> tools;
    private final List<ToolDescriptor> sortedDescriptors;

    public ToolRegistry(List<WorkPilotTool> discoveredTools) {
        Map<String, WorkPilotTool> map = new LinkedHashMap<>();
        discoveredTools.stream()
                .sorted(Comparator
                        .comparingInt((WorkPilotTool t) -> rankOf(t.descriptor().name()))
                        .thenComparing(t -> t.descriptor().name()))
                .forEach(tool -> map.put(tool.descriptor().name(), tool));
        this.tools = Map.copyOf(map);
        this.sortedDescriptors = map.values().stream()
                .map(t -> t.descriptor().withPopularityRank(rankOf(t.descriptor().name())))
                .toList();
    }

    public static int rankOf(String toolName) {
        int idx = POPULARITY_ORDER.indexOf(toolName);
        return idx >= 0 ? idx + 1 : 999;
    }

    public Optional<WorkPilotTool> find(String name) {
        return Optional.ofNullable(tools.get(name));
    }

    public WorkPilotTool getRequired(String name) {
        WorkPilotTool tool = tools.get(name);
        if (tool == null) {
            throw new BadRequestException("Unknown or unsupported tool: " + name);
        }
        return tool;
    }

    public List<ToolDescriptor> listDescriptors() {
        return sortedDescriptors;
    }

    public boolean exists(String name) {
        return tools.containsKey(name);
    }
}
