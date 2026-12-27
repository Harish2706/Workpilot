package com.labslot.planner;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileTypeDetector;
import com.labslot.file.FilenameSanitizer;
import com.labslot.file.UploadedFile;
import com.labslot.workflow.WorkflowPlan;
import com.labslot.workflow.WorkflowPlan.PlanInput;
import com.labslot.workflow.WorkflowPlan.PlanNode;
import com.labslot.workflow.WorkflowPlan.RetrySpec;
import org.springframework.stereotype.Component;

@Component
public class DeterministicPlanner implements WorkflowPlanner {

    private static final Pattern SIZE_LIMIT_PATTERN =
            Pattern.compile("(?:under|below|less than|<|<=|max(?:imum)?)\\s*(\\d+(?:\\.\\d+)?)\\s*(mb|kb|b)", Pattern.CASE_INSENSITIVE);
    private static final Pattern PAGE_RANGE_PATTERN =
            Pattern.compile("pages?\\s*(\\d+(?:\\s*-\\s*\\d+)?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern PAGE_ORDER_PATTERN =
            Pattern.compile("(?:reorder|rearrange|order|pages?|sequence)\\s*[:\\s]+(\\d+(?:\\s*,\\s*\\d+)*|reverse)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ROTATE_PATTERN =
            Pattern.compile("\\b(90|180|270)\\b");
    private static final Pattern NUP_PATTERN =
            Pattern.compile("\\b(2|4|6|9)\\s*(?:pages?\\s*(?:per|on)\\s*(?:sheet|page)|up|-up|per\\s+sheet)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DELETE_PAGES_PATTERN =
            Pattern.compile("(?:delete|remove|drop|cut|erase|trim)\\s+(?:the\\s+)?pages?\\s+([0-9][0-9\\s,\\-and]*)", Pattern.CASE_INSENSITIVE);
    private static final Pattern DELETE_LAST_N_PATTERN =
            Pattern.compile("(?:delete|remove|drop|cut|erase|trim)\\s+(?:the\\s+)?last\\s+(\\d+)\\s+pages?", Pattern.CASE_INSENSITIVE);
    private static final Pattern DELETE_FIRST_N_PATTERN =
            Pattern.compile("(?:delete|remove|drop|cut|erase|trim)\\s+(?:the\\s+)?first\\s+(\\d+)\\s+pages?", Pattern.CASE_INSENSITIVE);
    private static final Pattern DELETE_NUMERIC_LIST_PATTERN =
            Pattern.compile("(?:delete|remove|drop|cut|erase|trim)\\s+(?:the\\s+)?(\\d+(?:\\s*(?:-|,|and)\\s*\\d+)+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern DELETE_LAST_SINGLE_PATTERN =
            Pattern.compile("(?:delete|remove|drop|cut|erase|trim)\\s+(?:the\\s+)?(?:last|final|end)\\s+page|(?:delete|remove|drop|cut)\\s+(?:the\\s+)?last\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DELETE_FIRST_SINGLE_PATTERN =
            Pattern.compile("(?:delete|remove|drop|cut|erase|trim)\\s+(?:the\\s+)?first\\s+page|(?:delete|remove|drop|cut)\\s+(?:the\\s+)?first\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DELETE_SECOND_LAST_PATTERN =
            Pattern.compile("(?:delete|remove|drop|cut|erase|trim)\\s+(?:the\\s+)?second[-\\s]+last\\s+page", Pattern.CASE_INSENSITIVE);
    private static final Pattern KEEP_PAGES_PATTERN =
            Pattern.compile("(?:keep|extract)\\s+(?:only\\s+)?(?:the\\s+)?pages?\\s+([0-9][0-9\\s,\\-]*|first|last)", Pattern.CASE_INSENSITIVE);
    private static final Pattern INSERT_AFTER_PATTERN =
            Pattern.compile("(?:insert|add|append|place|put)\\b.{0,40}?\\bafter\\s+(?:the\\s+)?(last|first|page\\s*\\d+|\\d+|this\\s+page)", Pattern.CASE_INSENSITIVE);
    private static final Pattern WATERMARK_QUOTED_PATTERN =
            Pattern.compile("(?:watermark|stamp)\\s+(?:with\\s+|text\\s+)?[\"']([^\"']{1,48})[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern WATERMARK_WORD_PATTERN =
            Pattern.compile("(?:watermark|stamp)\\s+(?:as\\s+|with\\s+)?([A-Za-z0-9_-]{2,28})", Pattern.CASE_INSENSITIVE);
    private static final Pattern OPACITY_PATTERN =
            Pattern.compile("opacity\\s*[:=]?\\s*(0?\\.\\d+|\\d{1,3}%?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern FONT_SIZE_PATTERN =
            Pattern.compile("font\\s*(?:size)?\\s*[:=]?\\s*(\\d{1,3})", Pattern.CASE_INSENSITIVE);
    private static final Pattern CLAUSE_SPLIT_PATTERN =
            Pattern.compile("\\s*(?:,(?!\\s*\\d)|;|\\bthen\\b|\\bafter that\\b|\\band\\s+(?=(?:remove|delete|drop|cut|rotate|turn|watermark|stamp|compress|shrink|optimize|keep|extract|reorder|reverse|insert|add|append|merge|combine|page\\s*number|strip|clean)))\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern PASSWORD_PARAM_PATTERN =
            Pattern.compile("(?:password|pass|pwd)\\s*[:=]?\\s*[\"']?([^\\s\"']{4,64})[\"']?", Pattern.CASE_INSENSITIVE);
    private static final Pattern OUTPUT_NAME_PATTERN =
            Pattern.compile(
                    "(?:with\\s+(?:the\\s+)?name|named|name\\s+it|call\\s+it|save\\s+as|output\\s+(?:file\\s+)?(?:name|as)|rename\\s+(?:it\\s+)?to|file\\s*name)\\s*[:=]?\\s*[\"']?([a-zA-Z0-9][a-zA-Z0-9._ -]{0,60})[\"']?",
                    Pattern.CASE_INSENSITIVE
            );
    private static final Pattern LEADING_TRAILING_STOPWORDS =
            Pattern.compile("\\b(?:and|then|please|as|final|pdf|file|the|with|under|below|less)\\b.*$", Pattern.CASE_INSENSITIVE);

    @Override
    public WorkflowPlan plan(String prompt, List<UploadedFile> files) {
        if (prompt == null || prompt.isBlank()) {
            throw new BadRequestException("Tell WorkPilot what you want to do (e.g. 'Convert & merge all to PDF').");
        }
        if (files == null || files.isEmpty()) {
            throw new BadRequestException("Upload at least 1 file first so WorkPilot can plan your workflow.");
        }

        String text = prompt.toLowerCase(Locale.ROOT);
        if (containsAny(text, "video", "mp4", "audio", "mp3", "transcribe", "subtitle", "ffmpeg")) {
            throw new BadRequestException(
                    "Audio/video processing isn't enabled yet. Right now you can convert, merge, split, rotate, reorder, "
                            + "compress, deduplicate, and zip PDF, Word, Excel, PowerPoint, CSV, Images, and Markdown/Text files.");
        }
        if (containsAny(text, "ocr", "scanned text")) {
            throw new BadRequestException(
                    "OCR runs right in your browser (zero upload, no server limit). "
                            + "Open File Toolkit → OCR PDF (Browser-only) to extract text from scanned PDFs or images.");
        }
        if (containsAny(text, "crack password", "bypass password", "remove drm", "hack password", "without password")) {
            throw new BadRequestException(
                    "WorkPilot cannot bypass DRM or crack unknown passwords. Use Unlock PDF in File Toolkit only when you have the password.");
        }

        // Order files by how the user mentioned them in the prompt (falls back to upload/UI order).
        List<UploadedFile> orderedFiles = orderByPromptMention(text, files);
        String requestedOutputStem = extractOutputStem(prompt);

        List<String> pdfRefs = refsByMime(orderedFiles, FileTypeDetector.MIME_PDF);
        List<String> xlsxRefs = refsByMime(orderedFiles, FileTypeDetector.MIME_XLSX);
        List<String> csvRefs = refsByMimes(orderedFiles, FileTypeDetector.MIME_CSV, FileTypeDetector.MIME_TSV);
        List<String> zipRefs = refsByMime(orderedFiles, FileTypeDetector.MIME_ZIP);
        List<String> imageRefs = orderedFiles.stream()
                .filter(f -> FileTypeDetector.IMAGE_MIMES.contains(f.getDetectedMime()))
                .map(f -> "file:" + f.getId())
                .toList();
        List<String> allRefs = orderedFiles.stream().map(f -> "file:" + f.getId()).toList();
        List<PlanInput> inputs = orderedFiles.stream()
                .map(f -> new PlanInput("file:" + f.getId(), f.getFileExtension()))
                .toList();

        Long maxSizeBytes = extractMaxSizeBytes(text);
        boolean wantsMerge = containsAny(text, "merge", "combine", "join", "together", "append", "attach", "stitch", "into one", "put together");
        boolean wantsPdfTarget = containsAny(text, "pdf");
        boolean wantsRemoveBlank = containsAny(text, "remove blank", "drop blank", "delete blank", "blank pages");
        boolean wantsCompress = containsAny(text, "compress", "shrink", "smaller", "optimiz", "reduce size", "compact", "portal limit") || maxSizeBytes != null;
        boolean wantsTargetCompress = maxSizeBytes != null || containsAny(text, "portal limit", "target size", "exact size");

        // 1. Archive operations (explicit)
        if (zipRefs.size() == 1 && containsAny(text, "list", "contents", "inside", "show files")) {
            return single("List ZIP contents", inputs,
                    node("list-zip", "list_archive_contents", "List files inside " + orderedFiles.get(0).getOriginalName(),
                            List.of(), zipRefs, Map.of(), "ABORT_DEPENDENTS"),
                    List.of("step:list-zip.output[0]"));
        }
        if (zipRefs.size() == 1 && containsAny(text, "extract", "unzip", "unpack")) {
            return single("Extract ZIP archive", inputs,
                    node("extract-zip", "extract_zip", "Safely extract " + orderedFiles.get(0).getOriginalName(),
                            List.of(), zipRefs, Map.of(), "ABORT_DEPENDENTS"),
                    List.of("step:extract-zip.output[*]"));
        }
        if (containsAny(text, "zip", "archive", "bundle", "package")) {
            String zipName = outputNameOrDefault(requestedOutputStem, ".zip", "workpilot_bundle.zip");
            return single("Create ZIP archive", inputs,
                    node("zip-1", "create_zip", "Bundle " + orderedFiles.size() + " file(s) → " + zipName,
                            List.of(), allRefs, Map.of("outputFileName", zipName), "ABORT_DEPENDENTS"),
                    List.of("step:zip-1.output[0]"));
        }

        // 2. Excel-only merge (+ optional remove duplicates) when user didn't ask for PDF
        if (xlsxRefs.size() == orderedFiles.size() && xlsxRefs.size() >= 2 && wantsMerge && !wantsPdfTarget) {
            List<PlanNode> nodes = new ArrayList<>();
            boolean wantsDedup = containsAny(text, "duplicate", "dedup", "unique");
            String mergeOut = outputNameOrDefault(wantsDedup ? null : requestedOutputStem, ".xlsx", "merged.xlsx");
            nodes.add(node("merge-xlsx", "merge_excel", "Merge " + xlsxRefs.size() + " Excel workbooks → " + mergeOut,
                    List.of(), xlsxRefs, Map.of("outputFileName", mergeOut), "ABORT_DEPENDENTS"));
            String finalRef = "step:merge-xlsx.output[0]";
            if (wantsDedup) {
                String dedupOut = outputNameOrDefault(requestedOutputStem, ".xlsx", "merged_unique.xlsx");
                nodes.add(node("dedup-1", "remove_duplicates", "Remove duplicate rows → " + dedupOut,
                        List.of("merge-xlsx"), List.of(finalRef),
                        Map.of("outputFileName", dedupOut), "ABORT_DEPENDENTS"));
                finalRef = "step:dedup-1.output[0]";
            }
            return new WorkflowPlan(WorkflowPlan.CURRENT_VERSION, "Merge Excel workbooks",
                    "DETERMINISTIC", false, inputs, nodes, List.of(finalRef));
        }

        // 2b. Compare 2 PDFs or Stitch 2+ Images
        if (pdfRefs.size() == 2 && containsAny(text, "compare", "diff", "difference")) {
            return single("Compare 2 PDFs", inputs,
                    node("cmp-pdf-1", "compare_pdfs", "Compare text between both PDFs",
                            List.of(), pdfRefs, Map.of(), "ABORT_DEPENDENTS"),
                    List.of("step:cmp-pdf-1.output[0]"));
        }
        if (imageRefs.size() >= 2 && imageRefs.size() == orderedFiles.size() && containsAny(text, "stitch", "side by side", "stack", "collage")) {
            String dir = containsAny(text, "side by side", "horizontal") ? "horizontal" : "vertical";
            return single("Stitch images (" + dir + ")", inputs,
                    node("stitch-1", "stitch_images", "Stitch " + imageRefs.size() + " images (" + dir + ")",
                            List.of(), imageRefs, Map.of("direction", dir), "ABORT_DEPENDENTS"),
                    List.of("step:stitch-1.output[0]"));
        }

        // 2c. CSV <-> JSON
        if (csvRefs.size() == 1 && containsAny(text, "to json", "as json", "json")) {
            return single("CSV to JSON", inputs,
                    node("csv-json-1", "csv_to_json", "Convert CSV → JSON",
                            List.of(), csvRefs, Map.of(), "ABORT_DEPENDENTS"),
                    List.of("step:csv-json-1.output[0]"));
        }
        if (orderedFiles.size() == 1 && FileTypeDetector.MIME_JSON.equals(orderedFiles.get(0).getDetectedMime())
                && containsAny(text, "to csv", "as csv", "csv")) {
            return single("JSON to CSV", inputs,
                    node("json-csv-1", "json_to_csv", "Convert JSON → CSV",
                            List.of(), allRefs, Map.of(), "ABORT_DEPENDENTS"),
                    List.of("step:json-csv-1.output[0]"));
        }

        // 3. Insert / append one PDF after a specific page of another PDF
        if (pdfRefs.size() == 2 && containsAny(text, "after last", "after the last", "after page", "after first", "after the first", "after this page", "insert", "append")) {
            Matcher ins = INSERT_AFTER_PATTERN.matcher(text);
            if (ins.find() || containsAny(text, "after last", "after the last", "append")) {
                String after = "last";
                if (ins.find(0)) {
                    String raw = ins.group(1).toLowerCase(Locale.ROOT).replace("page", "").replaceAll("\\s+", "");
                    after = "thispage".equals(raw) ? "1" : raw;
                }
                String outName = outputNameOrDefault(requestedOutputStem, ".pdf", "inserted.pdf");
                String label = "Insert " + orderedFiles.get(1).getOriginalName() + " after page " + after;
                return single("Insert PDF pages", inputs,
                        node("insert-1", "insert_pdf", label,
                                List.of(), pdfRefs,
                                Map.of("afterPage", after, "outputFileName", outName),
                                "FAIL_WORKFLOW"),
                        List.of("step:insert-1.output[0]"));
            }
        }

        // 3a. Multi-clause OR single-clause natural-language PDF pipeline
        // Handles "remove the last page in this pdf", "remove last page, watermark DRAFT, and compress < 4MB", etc.
        if (pdfRefs.size() == 1 && pdfRefs.size() == orderedFiles.size()) {
            WorkflowPlan chained = tryBuildPdfIntentChain(prompt, text, orderedFiles.get(0), pdfRefs.get(0), inputs, maxSizeBytes, requestedOutputStem);
            if (chained != null) {
                return chained;
            }
        }

        // 3aa. Safe ambiguity guard when 2+ PDFs are uploaded and user asks a single-PDF edit without naming a file
        if (pdfRefs.size() >= 2 && !wantsMerge && !containsAny(text, "compare", "diff", "zip", "archive")
                && containsAny(text, "remove the last", "remove last", "delete last", "remove first", "delete first", "remove page", "delete page", "watermark", "rotate")) {
            String firstLabel = orderedFiles.get(0).getOriginalName();
            String secondLabel = orderedFiles.get(1).getOriginalName();
            return new WorkflowPlan(
                    WorkflowPlan.CURRENT_VERSION,
                    "Choose target PDF",
                    "DETERMINISTIC",
                    false,
                    inputs,
                    List.of(node("clarify-1", "delete_pdf_pages",
                            "Multiple PDFs uploaded — uncheck one or run on " + firstLabel,
                            List.of(), List.of(pdfRefs.get(0)), Map.of("pages", "last"), "ABORT_DEPENDENTS")),
                    List.of("step:clarify-1.output[0]"),
                    0.55,
                    List.of(new WorkflowPlan.MissingParam(
                            "clarify-1",
                            "targetFile",
                            "Which PDF should be edited?",
                            "string",
                            "Uncheck either '" + firstLabel + "' or '" + secondLabel + "' and run again."
                    ))
            );
        }

        // 3b. Universal Convert & Merge to PDF (handles ANY mix of PDF, Word, Excel, CSV, PowerPoint, Images, TXT/MD!)
        if (orderedFiles.size() >= 2 && wantsMerge && (wantsPdfTarget || allConvertibleToPdf(orderedFiles))) {
            return buildConvertAndMergeToPdfPlan(orderedFiles, inputs, wantsCompress, wantsTargetCompress, wantsRemoveBlank, maxSizeBytes, requestedOutputStem);
        }

        // 3b. Image batch / single-image tools
        if (imageRefs.size() == orderedFiles.size() && !imageRefs.isEmpty()) {
            if (imageRefs.size() >= 2 && containsAny(text, "batch", "all images", "bulk", "resize all", "compress all")) {
                Map<String, Object> bp = new LinkedHashMap<>();
                bp.put("format", containsAny(text, "png") ? "png" : "jpg");
                return single("Batch process images", inputs,
                        node("batch-img-1", "batch_image_process", "Process " + imageRefs.size() + " images → ZIP",
                                List.of(), imageRefs, bp, "ABORT_DEPENDENTS"),
                        List.of("step:batch-img-1.output[0]"));
            }
            if (imageRefs.size() == 1) {
                if (containsAny(text, "remove background", "remove white", "transparent signature", "transparent logo", "white bg")) {
                    return single("Remove white background", inputs,
                            node("bg-1", "remove_white_bg", "Make white background transparent",
                                    List.of(), imageRefs, Map.of("tolerance", 30), "ABORT_DEPENDENTS"),
                            List.of("step:bg-1.output[0]"));
                }
                if (containsAny(text, "blur", "pixelate", "redact", "hide id", "phone number")) {
                    return single("Blur / redact image", inputs,
                            node("blur-1", "blur_redact_image", "Pixelate sensitive region",
                                    List.of(), imageRefs, Map.of("regions", "10,10,40,15", "mode", "pixelate"), "ABORT_DEPENDENTS"),
                            List.of("step:blur-1.output[0]"));
                }
                if (containsAny(text, "crop", "square", "circle", "16:9", "4:5", "1:1")) {
                    String ratio = text.contains("circle") ? "circle" : (text.contains("16:9") ? "16:9" : (text.contains("4:5") ? "4:5" : "1:1"));
                    return single("Crop image (" + ratio + ")", inputs,
                            node("crop-1", "crop_image", "Crop image to " + ratio,
                                    List.of(), imageRefs, Map.of("ratio", ratio, "circle", String.valueOf("circle".equals(ratio))), "ABORT_DEPENDENTS"),
                            List.of("step:crop-1.output[0]"));
                }
                if (containsAny(text, "exif", "gps", "metadata", "clean photo")) {
                    return single("Remove image metadata", inputs,
                            node("img-meta-1", "remove_image_metadata", "Strip EXIF/GPS metadata",
                                    List.of(), imageRefs, Map.of(), "ABORT_DEPENDENTS"),
                            List.of("step:img-meta-1.output[0]"));
                }
                if (containsAny(text, "watermark", "stamp")) {
                    return single("Watermark image", inputs,
                            node("img-wm-1", "image_watermark", "Watermark image",
                                    List.of(), imageRefs, Map.of("text", "CONFIDENTIAL"), "ABORT_DEPENDENTS"),
                            List.of("step:img-wm-1.output[0]"));
                }
            }
        }

        // 3c. PDF-specific high-demand tools
        if (pdfRefs.size() == 1) {
            if (containsAny(text, "to word", "to docx", "as word")) {
                return single("PDF to Word", inputs,
                        node("pdf-docx-1", "pdf_to_word", "Convert PDF → Word (.docx)",
                                List.of(), pdfRefs, Map.of(), "ABORT_DEPENDENTS"),
                        List.of("step:pdf-docx-1.output[0]"));
            }
            if (containsAny(text, "to excel", "to xlsx", "table to csv", "to spreadsheet")) {
                String fmt = text.contains("csv") ? "csv" : "xlsx";
                return single("PDF to " + fmt.toUpperCase(), inputs,
                        node("pdf-xlsx-1", "pdf_to_excel", "Extract tables → " + fmt.toUpperCase(),
                                List.of(), pdfRefs, Map.of("format", fmt), "ABORT_DEPENDENTS"),
                        List.of("step:pdf-xlsx-1.output[0]"));
            }
            if (containsAny(text, "pages per sheet", "per page", "n-up", "nup", "handout")) {
                Matcher m = NUP_PATTERN.matcher(text);
                int perSheet = m.find() ? Integer.parseInt(m.group(1)) : 4;
                return single(perSheet + "-up print layout", inputs,
                        node("nup-1", "nup_pdf", "Arrange " + perSheet + " pages per sheet",
                                List.of(), pdfRefs, Map.of("pagesPerSheet", perSheet), "ABORT_DEPENDENTS"),
                        List.of("step:nup-1.output[0]"));
            }
            if (containsAny(text, "delete page", "remove page", "drop page") || wantsRemoveBlank) {
                Map<String, Object> dp = new LinkedHashMap<>();
                Matcher m = DELETE_PAGES_PATTERN.matcher(text);
                if (m.find()) {
                    dp.put("pages", m.group(1).replaceAll("\\band\\b", ",").replaceAll("\\s+", ""));
                }
                if (wantsRemoveBlank) {
                    dp.put("removeBlank", "true");
                }
                if (dp.isEmpty()) {
                    throw new BadRequestException("Specify which pages to delete (e.g. 'remove page 2 and 4') or say 'remove blank pages'.");
                }
                return single("Delete PDF pages", inputs,
                        node("del-pages-1", "delete_pdf_pages", "Remove selected/blank pages",
                                List.of(), pdfRefs, dp, "ABORT_DEPENDENTS"),
                        List.of("step:del-pages-1.output[0]"));
            }
            if (containsAny(text, "protect", "encrypt", "lock pdf", "add password")) {
                Matcher m = PASSWORD_PARAM_PATTERN.matcher(prompt);
                if (!m.find()) {
                    return new WorkflowPlan(
                            WorkflowPlan.CURRENT_VERSION,
                            "Protect PDF",
                            "DETERMINISTIC",
                            true,
                            inputs,
                            List.of(node("protect-1", "protect_pdf", "Encrypt PDF (AES-256)",
                                    List.of(), pdfRefs, Map.of(), "ABORT_DEPENDENTS")),
                            List.of("step:protect-1.output[0]"),
                            0.72,
                            List.of(new WorkflowPlan.MissingParam("protect-1", "password", "PDF Password", "password", "Min 4 characters"))
                    );
                }
                return single("Protect PDF", inputs,
                        node("protect-1", "protect_pdf", "Encrypt PDF (AES-256)",
                                List.of(), pdfRefs, Map.of("password", m.group(1)), "ABORT_DEPENDENTS"),
                        List.of("step:protect-1.output[0]"));
            }
            if (containsAny(text, "unlock", "remove password", "decrypt")) {
                Matcher m = PASSWORD_PARAM_PATTERN.matcher(prompt);
                if (!m.find()) {
                    return new WorkflowPlan(
                            WorkflowPlan.CURRENT_VERSION,
                            "Unlock PDF",
                            "DETERMINISTIC",
                            true,
                            inputs,
                            List.of(node("unlock-1", "unlock_pdf", "Remove PDF encryption",
                                    List.of(), pdfRefs, Map.of(), "ABORT_DEPENDENTS")),
                            List.of("step:unlock-1.output[0]"),
                            0.72,
                            List.of(new WorkflowPlan.MissingParam("unlock-1", "password", "Current PDF Password", "password", "Enter the password to unlock"))
                    );
                }
                return single("Unlock PDF", inputs,
                        node("unlock-1", "unlock_pdf", "Remove PDF encryption",
                                List.of(), pdfRefs, Map.of("password", m.group(1)), "ABORT_DEPENDENTS"),
                        List.of("step:unlock-1.output[0]"));
            }
            if (containsAny(text, "header", "footer")) {
                return single("Add header / footer", inputs,
                        node("hf-1", "pdf_header_footer", "Stamp header/footer on every page",
                                List.of(), pdfRefs, Map.of("footer", "WorkPilot"), "ABORT_DEPENDENTS"),
                        List.of("step:hf-1.output[0]"));
            }
            if (containsAny(text, "add date", "date stamp", "stamp date")) {
                return single("Stamp date on PDF", inputs,
                        node("date-1", "add_date_to_pdf", "Add date stamp to every page",
                                List.of(), pdfRefs, Map.of(), "ABORT_DEPENDENTS"),
                        List.of("step:date-1.output[0]"));
            }
            if (containsAny(text, "flatten", "lock form")) {
                return single("Flatten PDF form", inputs,
                        node("flat-1", "flatten_pdf_form", "Flatten fillable form fields",
                                List.of(), pdfRefs, Map.of(), "ABORT_DEPENDENTS"),
                        List.of("step:flat-1.output[0]"));
            }
            if (containsAny(text, "remove watermark")) {
                return single("Remove PDF watermark", inputs,
                        node("unwm-1", "remove_pdf_watermark", "Remove watermark annotations/layers",
                                List.of(), pdfRefs, Map.of(), "ABORT_DEPENDENTS"),
                        List.of("step:unwm-1.output[0]"));
            }
            if (containsAny(text, "strip metadata", "remove metadata", "clean metadata", "remove author", "remove xmp")) {
                return single("Remove PDF metadata", inputs,
                        node("pdf-meta-1", "remove_pdf_metadata", "Strip PDF author/XMP metadata",
                                List.of(), pdfRefs, Map.of(), "ABORT_DEPENDENTS"),
                        List.of("step:pdf-meta-1.output[0]"));
            }
            if (containsAny(text, "redact", "black out", "censor")) {
                throw new BadRequestException("Please open File Toolkit → Redact PDF to specify exact words or boxes to permanently black out.");
            }
        }

        // 3d. Word / Markdown / Office metadata tools
        if (orderedFiles.size() == 1) {
            String mime = orderedFiles.get(0).getDetectedMime();
            if (FileTypeDetector.MIME_DOCX.equals(mime) && containsAny(text, "to markdown", "to md", "markdown")) {
                return single("Word to Markdown", inputs,
                        node("docx-md-1", "word_to_markdown", "Convert .docx → Markdown",
                                List.of(), allRefs, Map.of(), "ABORT_DEPENDENTS"),
                        List.of("step:docx-md-1.output[0]"));
            }
            if ((FileTypeDetector.MIME_MD.equals(mime) || FileTypeDetector.MIME_TXT.equals(mime))
                    && containsAny(text, "styled pdf", "markdown to pdf", "md to pdf")) {
                return single("Markdown to PDF", inputs,
                        node("md-pdf-1", "markdown_to_pdf", "Render styled Markdown → PDF",
                                List.of(), allRefs, Map.of(), "ABORT_DEPENDENTS"),
                        List.of("step:md-pdf-1.output[0]"));
            }
            if ((FileTypeDetector.MIME_DOCX.equals(mime) || FileTypeDetector.MIME_XLSX.equals(mime) || FileTypeDetector.MIME_PPTX.equals(mime))
                    && containsAny(text, "metadata", "scrub author", "remove author", "comments", "clean docx")) {
                return single("Remove Office metadata", inputs,
                        node("off-meta-1", "remove_office_metadata", "Scrub Office author/company metadata",
                                List.of(), allRefs, Map.of(), "ABORT_DEPENDENTS"),
                        List.of("step:off-meta-1.output[0]"));
            }
        }

        // 4. PDF -> Images
        if (pdfRefs.size() == 1 && containsAny(text, "to image", "to png", "to jpg", "to jpeg", "as image", "pdf to photo")) {
            String fmt = containsAny(text, "jpg", "jpeg") ? "jpg" : "png";
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("format", fmt);
            if (requestedOutputStem != null) {
                params.put("outputFileName", outputNameOrDefault(requestedOutputStem, ".zip", "images.zip"));
            }
            return single("PDF to " + fmt.toUpperCase() + " images", inputs,
                    node("pdf-to-img-1", "pdf_to_images", "Render PDF pages as " + fmt.toUpperCase() + " images",
                            List.of(), pdfRefs, params, "ABORT_DEPENDENTS"),
                    List.of("step:pdf-to-img-1.output[0]"));
        }

        // 5. Multiple images -> single PDF (even without saying "merge")
        if (imageRefs.size() == orderedFiles.size() && wantsPdfTarget) {
            String pdfOut = outputNameOrDefault(requestedOutputStem, ".pdf", "images.pdf");
            return single("Convert images to PDF", inputs,
                    node("img-to-pdf-1", "images_to_pdf", "Fit " + imageRefs.size() + " image(s) → " + pdfOut,
                            List.of(), imageRefs, Map.of("outputFileName", pdfOut), "ABORT_DEPENDENTS"),
                    List.of("step:img-to-pdf-1.output[0]"));
        }

        // 6. Single non-PDF convertible file -> PDF (+ optional compress/size check)
        if (orderedFiles.size() == 1 && !FileTypeDetector.MIME_PDF.equals(orderedFiles.get(0).getDetectedMime())
                && canConvertToPdf(orderedFiles.get(0)) && wantsPdfTarget) {
            UploadedFile f = orderedFiles.get(0);
            String toolName = conversionToolFor(f);
            List<PlanNode> nodes = new ArrayList<>();
            String defaultPdf = FilenameSanitizer.stripExtension(f.getOriginalName()) + ".pdf";
            String pdfName = outputNameOrDefault(wantsCompress ? null : requestedOutputStem, ".pdf", defaultPdf);
            nodes.add(node("convert-1", toolName, "Convert " + f.getOriginalName() + " → " + pdfName,
                    List.of(), List.of("file:" + f.getId()), Map.of("outputFileName", pdfName), "ABORT_DEPENDENTS"));
            String finalRef = "step:convert-1.output[0]";
            String lastNode = "convert-1";
            if (wantsCompress) {
                Map<String, Object> cp = new LinkedHashMap<>();
                if (maxSizeBytes != null) cp.put("maxSizeBytes", maxSizeBytes);
                String compName = outputNameOrDefault(requestedOutputStem, ".pdf",
                        FilenameSanitizer.stripExtension(defaultPdf) + "_optimized.pdf");
                cp.put("outputFileName", compName);
                nodes.add(node("compress-1", "compress_pdf", "Optimize PDF (lossless) → " + compName,
                        List.of(lastNode), List.of(finalRef), cp, "ABORT_DEPENDENTS"));
                finalRef = "step:compress-1.output[0]";
                lastNode = "compress-1";
            }
            if (maxSizeBytes != null) {
                nodes.add(node("validate-out", "validate_pdf", "Verify final PDF size limit",
                        List.of(lastNode), List.of(finalRef), Map.of("maxSizeBytes", maxSizeBytes), "ABORT_DEPENDENTS"));
            }
            return new WorkflowPlan(WorkflowPlan.CURRENT_VERSION, "Convert " + f.getOriginalName() + " to PDF",
                    "DETERMINISTIC", false, inputs, nodes, List.of(finalRef));
        }

        // 7. Reorder PDF pages
        if (pdfRefs.size() == 1 && containsAny(text, "reorder", "reverse", "rearrange", "page order")) {
            String order = "reverse";
            Matcher m = PAGE_ORDER_PATTERN.matcher(text);
            if (m.find() && !m.group(1).isBlank()) {
                order = m.group(1).replace(" ", "");
            }
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("pageOrder", order);
            if (requestedOutputStem != null) {
                params.put("outputFileName", outputNameOrDefault(requestedOutputStem, ".pdf", "reordered.pdf"));
            }
            return single("Reorder PDF pages", inputs,
                    node("reorder-1", "reorder_pdf", "Reorder PDF pages (" + order + ")",
                            List.of(), pdfRefs, params, "ABORT_DEPENDENTS"),
                    List.of("step:reorder-1.output[0]"));
        }

        // 8. Compress / Optimize single PDF
        if (pdfRefs.size() == 1 && wantsCompress) {
            List<PlanNode> nodes = new ArrayList<>();
            Map<String, Object> params = new LinkedHashMap<>();
            String toolId = wantsTargetCompress ? "compress_pdf_target" : "compress_pdf";
            String label = wantsTargetCompress ? "Compress PDF to target size" : "Optimize PDF (lossless)";
            if (maxSizeBytes != null) {
                params.put("maxSizeBytes", maxSizeBytes);
                if (wantsTargetCompress) params.put("targetBytes", maxSizeBytes);
            }
            if (requestedOutputStem != null) {
                params.put("outputFileName", outputNameOrDefault(requestedOutputStem, ".pdf", "optimized.pdf"));
            }
            nodes.add(node("compress-1", toolId, label,
                    List.of(), pdfRefs, params, "ABORT_DEPENDENTS"));
            if (maxSizeBytes != null) {
                nodes.add(node("validate-out", "validate_pdf", "Verify output size limit",
                        List.of("compress-1"), List.of("step:compress-1.output[0]"),
                        Map.of("maxSizeBytes", maxSizeBytes), "ABORT_DEPENDENTS"));
            }
            return new WorkflowPlan(WorkflowPlan.CURRENT_VERSION, "Optimize PDF",
                    "DETERMINISTIC", false, inputs, nodes, List.of("step:compress-1.output[0]"));
        }

        // 9. Split PDF
        if (pdfRefs.size() == 1 && containsAny(text, "split", "extract page", "separate page")) {
            Map<String, Object> params = new LinkedHashMap<>();
            Matcher m = PAGE_RANGE_PATTERN.matcher(text);
            boolean hasRange = m.find();
            if (hasRange) params.put("pageRange", m.group(1).replace(" ", ""));
            if (requestedOutputStem != null) {
                params.put("outputFileName", outputNameOrDefault(requestedOutputStem, hasRange ? ".pdf" : ".zip",
                        hasRange ? "extracted.pdf" : "split_pages.zip"));
            }
            return single("Split PDF", inputs,
                    node("split-1", "split_pdf", "Split " + orderedFiles.get(0).getOriginalName(),
                            List.of(), pdfRefs, params, "ABORT_DEPENDENTS"),
                    List.of("step:split-1.output[0]"));
        }

        // 10. Rotate PDF
        if (pdfRefs.size() == 1 && containsAny(text, "rotate", "turn", "flip", "upside down")) {
            Matcher m = ROTATE_PATTERN.matcher(text);
            int degrees = m.find() ? Integer.parseInt(m.group(1)) : (text.contains("upside down") ? 180 : 90);
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("degrees", degrees);
            if (requestedOutputStem != null) {
                params.put("outputFileName", outputNameOrDefault(requestedOutputStem, ".pdf", "rotated.pdf"));
            }
            return single("Rotate PDF (" + degrees + "°)", inputs,
                    node("rotate-1", "rotate_pdf", "Rotate PDF by " + degrees + "°",
                            List.of(), pdfRefs, params, "ABORT_DEPENDENTS"),
                    List.of("step:rotate-1.output[0]"));
        }

        // 11. Extract PDF text
        if (pdfRefs.size() == 1 && containsAny(text, "extract text", "text from pdf", "pdf to text", "read text")) {
            Map<String, Object> params = new LinkedHashMap<>();
            if (requestedOutputStem != null) {
                params.put("outputFileName", outputNameOrDefault(requestedOutputStem, ".txt", "extracted.txt"));
            }
            return single("Extract PDF text", inputs,
                    node("extract-text-1", "extract_pdf_text", "Extract text from PDF",
                            List.of(), pdfRefs, params, "ABORT_DEPENDENTS"),
                    List.of("step:extract-text-1.output[0]"));
        }

        // 12. Validate PDF
        if (!pdfRefs.isEmpty() && containsAny(text, "validate", "check", "verify", "inspect")) {
            Map<String, Object> params = new LinkedHashMap<>();
            if (maxSizeBytes != null) params.put("maxSizeBytes", maxSizeBytes);
            return single("Validate PDF", inputs,
                    node("validate-1", "validate_pdf", "Validate " + pdfRefs.size() + " PDF file(s)",
                            List.of(), pdfRefs, params, "ABORT_DEPENDENTS"),
                    List.of());
        }

        // 13. CSV/TSV to Excel (+ optional clean/dedup)
        if (csvRefs.size() == 1 && containsAny(text, "excel", "xlsx")) {
            List<PlanNode> nodes = new ArrayList<>();
            String curRef = csvRefs.get(0);
            List<String> deps = List.of();
            if (containsAny(text, "clean", "tidy", "normalize")) {
                nodes.add(node("clean-1", "clean_csv_excel", "Clean CSV rows & headers",
                        List.of(), List.of(curRef), Map.of("normalizeHeaders", "true", "deduplicate", "true"), "ABORT_DEPENDENTS"));
                curRef = "step:clean-1.output[0]";
                deps = List.of("clean-1");
            } else if (containsAny(text, "duplicate", "dedup", "unique")) {
                nodes.add(node("dedup-1", "remove_duplicates", "Remove duplicate rows",
                        List.of(), List.of(curRef), Map.of(), "ABORT_DEPENDENTS"));
                curRef = "step:dedup-1.output[0]";
                deps = List.of("dedup-1");
            }
            Map<String, Object> params = new LinkedHashMap<>();
            if (requestedOutputStem != null) {
                params.put("outputFileName", outputNameOrDefault(requestedOutputStem, ".xlsx", "converted.xlsx"));
            }
            nodes.add(node("to-xlsx", "csv_to_excel", "Convert CSV to Excel (.xlsx)",
                    deps, List.of(curRef), params, "ABORT_DEPENDENTS"));
            return new WorkflowPlan(WorkflowPlan.CURRENT_VERSION, "Convert CSV to Excel",
                    "DETERMINISTIC", false, inputs, nodes, List.of("step:to-xlsx.output[0]"));
        }

        // 13b. Clean CSV / Excel standalone
        if ((csvRefs.size() == 1 || xlsxRefs.size() == 1) && containsAny(text, "clean", "tidy", "normalize header", "empty row")) {
            List<String> target = !xlsxRefs.isEmpty() ? xlsxRefs : csvRefs;
            return single("Clean spreadsheet", inputs,
                    node("clean-1", "clean_csv_excel", "Trim, normalize headers, drop blanks & duplicates",
                            List.of(), target, Map.of("normalizeHeaders", "true", "deduplicate", "true"), "ABORT_DEPENDENTS"),
                    List.of("step:clean-1.output[0]"));
        }

        // 14. Excel to CSV
        if (xlsxRefs.size() == 1 && containsAny(text, "csv")) {
            Map<String, Object> params = new LinkedHashMap<>();
            if (requestedOutputStem != null) {
                params.put("outputFileName", outputNameOrDefault(requestedOutputStem, ".csv", "converted.csv"));
            }
            return single("Convert Excel to CSV", inputs,
                    node("to-csv", "excel_to_csv", "Convert Excel to CSV",
                            List.of(), xlsxRefs, params, "ABORT_DEPENDENTS"),
                    List.of("step:to-csv.output[0]"));
        }

        // 15. Remove duplicates (CSV or XLSX)
        if ((csvRefs.size() == 1 || xlsxRefs.size() == 1) && containsAny(text, "duplicate", "dedup", "unique")) {
            List<String> target = !xlsxRefs.isEmpty() ? xlsxRefs : csvRefs;
            String ext = !xlsxRefs.isEmpty() ? ".xlsx" : ".csv";
            Map<String, Object> params = new LinkedHashMap<>();
            if (requestedOutputStem != null) {
                params.put("outputFileName", outputNameOrDefault(requestedOutputStem, ext, "deduped" + ext));
            }
            return single("Remove duplicate rows", inputs,
                    node("dedup-1", "remove_duplicates", "Remove duplicate rows",
                            List.of(), target, params, "ABORT_DEPENDENTS"),
                    List.of("step:dedup-1.output[0]"));
        }

        String uploadedSummary = orderedFiles.stream()
                .map(f -> f.getOriginalName() + " (." + f.getFileExtension() + ")")
                .reduce((a, b) -> a + ", " + b)
                .orElse("none");
        throw new BadRequestException(
                "Could not plan a workflow for: " + uploadedSummary + ". "
                        + "Try e.g.: 'Convert & merge all to PDF', 'Convert to PDF', 'PDF to images', "
                        + "'Compress PDF under 4 MB', 'Reorder pages 3,1,2', 'CSV to Excel', or 'Zip these files'.");
    }

    private WorkflowPlan tryBuildPdfIntentChain(
            String originalPrompt,
            String lowerText,
            UploadedFile pdfFile,
            String pdfRef,
            List<PlanInput> inputs,
            Long globalMaxBytes,
            String requestedOutputStem
    ) {
        // Defer explicit single-purpose security/conversion requests to dedicated handlers below.
        if (containsAny(lowerText, "to word", "to docx", "to excel", "to xlsx", "to csv", "to image", "to png", "to jpg", "protect", "encrypt", "unlock", "redact", "black out", "extract text", "pdf to text", "n-up", "nup", "pages per sheet", "flatten", "remove watermark", "compare")) {
            return null;
        }

        String[] rawClauses = CLAUSE_SPLIT_PATTERN.split(originalPrompt);
        List<PlanNode> nodes = new ArrayList<>();
        String curRef = pdfRef;
        String prevNodeId = null;
        int stepIdx = 1;

        for (String rawClause : rawClauses) {
            String clause = rawClause.trim();
            if (clause.isEmpty()) continue;
            String lc = clause.toLowerCase(Locale.ROOT);

            // A. Delete pages (symbolic "last", "first", "last:N", numeric ranges, blank pages)
            String deleteSpec = extractDeleteSpec(lc);
            boolean clauseBlank = containsAny(lc, "remove blank", "drop blank", "delete blank", "blank page");
            if (deleteSpec != null || clauseBlank) {
                Map<String, Object> params = new LinkedHashMap<>();
                if (deleteSpec != null) params.put("pages", deleteSpec);
                if (clauseBlank) params.put("removeBlank", "true");
                String label = clauseBlank && deleteSpec == null
                        ? "Remove blank pages"
                        : "Remove page(s): " + friendlyPageSpec(deleteSpec);
                String nid = "del-" + stepIdx++;
                nodes.add(node(nid, "delete_pdf_pages", label,
                        prevNodeId == null ? List.of() : List.of(prevNodeId),
                        List.of(curRef), params, "FAIL_WORKFLOW"));
                curRef = "step:" + nid + ".output[0]";
                prevNodeId = nid;
                continue;
            }

            // B. Keep / extract specific page or range
            Matcher keepMatcher = KEEP_PAGES_PATTERN.matcher(lc);
            if (keepMatcher.find() && !containsAny(lc, "remove", "delete")) {
                String range = keepMatcher.group(1).replaceAll("\\s+", "");
                String nid = "keep-" + stepIdx++;
                nodes.add(node(nid, "split_pdf", "Extract page(s): " + range,
                        prevNodeId == null ? List.of() : List.of(prevNodeId),
                        List.of(curRef), Map.of("pageRange", range), "FAIL_WORKFLOW"));
                curRef = "step:" + nid + ".output[0]";
                prevNodeId = nid;
                continue;
            }

            // C. Rotate (clockwise / counter-clockwise + optional page targeting)
            if (containsAny(lc, "rotate", "turn", "upside down")) {
                int deg = 90;
                Matcher rm = ROTATE_PATTERN.matcher(lc);
                if (rm.find()) {
                    deg = Integer.parseInt(rm.group(1));
                } else if (lc.contains("upside down")) {
                    deg = 180;
                }
                if (containsAny(lc, "counter", "anti-clock", "anticlock", "left")) {
                    deg = (360 - deg) % 360;
                    if (deg == 0) deg = 270;
                }
                Map<String, Object> rp = new LinkedHashMap<>();
                rp.put("degrees", deg);
                String pageTarget = extractTargetPagesSpec(lc);
                if (pageTarget != null) {
                    rp.put("pages", pageTarget);
                }
                String label = "Rotate " + (pageTarget != null ? "page(s) " + friendlyPageSpec(pageTarget) + " " : "") + deg + "°";
                String nid = "rot-" + stepIdx++;
                nodes.add(node(nid, "rotate_pdf", label,
                        prevNodeId == null ? List.of() : List.of(prevNodeId),
                        List.of(curRef), rp, "FAIL_WORKFLOW"));
                curRef = "step:" + nid + ".output[0]";
                prevNodeId = nid;
                continue;
            }

            // D. Watermark (text, position, opacity, fontSize, rotation, page range)
            if (containsAny(lc, "watermark", "stamp")) {
                String wmText = extractWatermarkText(clause);
                Map<String, Object> wp = new LinkedHashMap<>();
                wp.put("text", wmText);
                String pos = containsAny(lc, "bottom") ? "bottom"
                        : containsAny(lc, "top") ? "top"
                        : containsAny(lc, "center", "horizontal") ? "center"
                        : "diagonal";
                wp.put("position", pos);
                Matcher opM = OPACITY_PATTERN.matcher(lc);
                if (opM.find()) {
                    String raw = opM.group(1);
                    float val = raw.endsWith("%")
                            ? Float.parseFloat(raw.substring(0, raw.length() - 1)) / 100f
                            : Float.parseFloat(raw);
                    wp.put("opacity", Math.max(0.05f, Math.min(0.90f, val)));
                }
                Matcher fsM = FONT_SIZE_PATTERN.matcher(lc);
                if (fsM.find()) {
                    wp.put("fontSize", Integer.parseInt(fsM.group(1)));
                }
                String pageTarget = extractTargetPagesSpec(lc);
                if (pageTarget != null) {
                    wp.put("pages", pageTarget);
                }
                String nid = "wm-" + stepIdx++;
                nodes.add(node(nid, "watermark_pdf", "Watermark \"" + wmText + "\"" + (pageTarget != null ? " (p. " + friendlyPageSpec(pageTarget) + ")" : ""),
                        prevNodeId == null ? List.of() : List.of(prevNodeId),
                        List.of(curRef), wp, "FAIL_WORKFLOW"));
                curRef = "step:" + nid + ".output[0]";
                prevNodeId = nid;
                continue;
            }

            // E. Reorder / reverse
            if (containsAny(lc, "reorder", "rearrange", "reverse")) {
                String order = "reverse";
                Matcher om = PAGE_ORDER_PATTERN.matcher(lc);
                if (om.find() && !om.group(1).isBlank()) {
                    order = om.group(1).replace(" ", "");
                }
                String nid = "reorder-" + stepIdx++;
                nodes.add(node(nid, "reorder_pdf", "Reorder pages (" + order + ")",
                        prevNodeId == null ? List.of() : List.of(prevNodeId),
                        List.of(curRef), Map.of("pageOrder", order), "FAIL_WORKFLOW"));
                curRef = "step:" + nid + ".output[0]";
                prevNodeId = nid;
                continue;
            }

            // F. Page numbers
            if (containsAny(lc, "page number", "number pages", "paginate")) {
                String nid = "pnum-" + stepIdx++;
                nodes.add(node(nid, "page_numbers_pdf", "Add page numbers",
                        prevNodeId == null ? List.of() : List.of(prevNodeId),
                        List.of(curRef), Map.of(), "FAIL_WORKFLOW"));
                curRef = "step:" + nid + ".output[0]";
                prevNodeId = nid;
                continue;
            }

            // G. Compress / target size
            if (containsAny(lc, "compress", "shrink", "smaller", "optimiz", "reduce size", "compact", "under ", "below ", "<")) {
                Long clauseBytes = extractMaxSizeBytes(lc);
                Long target = clauseBytes != null ? clauseBytes : globalMaxBytes;
                Map<String, Object> cp = new LinkedHashMap<>();
                String toolId = target != null ? "compress_pdf_target" : "compress_pdf";
                if (target != null) {
                    cp.put("maxSizeBytes", target);
                    cp.put("targetBytes", target);
                }
                String label = target != null
                        ? "Compress under " + humanSize(target)
                        : "Optimize PDF (lossless)";
                String nid = "comp-" + stepIdx++;
                nodes.add(node(nid, toolId, label,
                        prevNodeId == null ? List.of() : List.of(prevNodeId),
                        List.of(curRef), cp, "FAIL_WORKFLOW"));
                curRef = "step:" + nid + ".output[0]";
                prevNodeId = nid;
            }
        }

        if (nodes.isEmpty()) {
            return null;
        }

        if (requestedOutputStem != null) {
            PlanNode last = nodes.get(nodes.size() - 1);
            Map<String, Object> updatedParams = new LinkedHashMap<>(last.params());
            updatedParams.put("outputFileName", outputNameOrDefault(requestedOutputStem, ".pdf", "output.pdf"));
            nodes.set(nodes.size() - 1, new PlanNode(
                    last.id(), last.tool(), last.label(), last.dependsOn(),
                    last.inputRefs(), updatedParams, last.retry(), last.timeoutSeconds(), last.onFailure()
            ));
        }

        String title = nodes.size() == 1
                ? nodes.get(0).label()
                : nodes.size() + "-step PDF workflow (" + pdfFile.getOriginalName() + ")";
        return new WorkflowPlan(
                WorkflowPlan.CURRENT_VERSION,
                title,
                "DETERMINISTIC",
                false,
                inputs,
                nodes,
                List.of(curRef),
                nodes.size() == 1 ? 0.94 : 0.90,
                List.of()
        );
    }

    private String extractDeleteSpec(String lc) {
        Matcher lastN = DELETE_LAST_N_PATTERN.matcher(lc);
        if (lastN.find()) return "last:" + lastN.group(1);

        Matcher firstN = DELETE_FIRST_N_PATTERN.matcher(lc);
        if (firstN.find()) return "first:" + firstN.group(1);

        if (DELETE_SECOND_LAST_PATTERN.matcher(lc).find()) return "last-1";
        if (DELETE_LAST_SINGLE_PATTERN.matcher(lc).find()) return "last";
        if (DELETE_FIRST_SINGLE_PATTERN.matcher(lc).find()) return "first";

        Matcher explicit = DELETE_PAGES_PATTERN.matcher(lc);
        if (explicit.find()) {
            return explicit.group(1).replaceAll("\\band\\b", ",").replaceAll("\\s+", "");
        }

        Matcher numericList = DELETE_NUMERIC_LIST_PATTERN.matcher(lc);
        if (numericList.find()) {
            return numericList.group(1).replaceAll("\\band\\b", ",").replaceAll("\\s+", "");
        }
        return null;
    }

    private String extractTargetPagesSpec(String lc) {
        if (containsAny(lc, "last page", "on last", "final page")) return "last";
        if (containsAny(lc, "first page", "on first")) return "first";
        Matcher m = PAGE_RANGE_PATTERN.matcher(lc);
        if (m.find()) return m.group(1).replaceAll("\\s+", "");
        return null;
    }

    private String extractWatermarkText(String clause) {
        Matcher quoted = WATERMARK_QUOTED_PATTERN.matcher(clause);
        if (quoted.find()) return quoted.group(1).trim();
        Matcher word = WATERMARK_WORD_PATTERN.matcher(clause);
        if (word.find()) {
            String candidate = word.group(1).trim();
            if (!List.of("pdf", "this", "the", "page", "pages", "all", "text", "on", "at").contains(candidate.toLowerCase(Locale.ROOT))) {
                return candidate.toUpperCase(Locale.ROOT);
            }
        }
        return "CONFIDENTIAL";
    }

    private String friendlyPageSpec(String spec) {
        if (spec == null || spec.isBlank()) return "";
        if ("last".equals(spec)) return "last page";
        if ("first".equals(spec)) return "first page";
        if ("last-1".equals(spec)) return "second-to-last page";
        if (spec.startsWith("last:")) return "last " + spec.substring(5) + " pages";
        if (spec.startsWith("first:")) return "first " + spec.substring(6) + " pages";
        return spec;
    }

    private String humanSize(long bytes) {
        if (bytes >= 1024L * 1024L) {
            double mb = bytes / (1024.0 * 1024.0);
            return (mb == Math.rint(mb) ? String.valueOf((long) mb) : String.format(Locale.ROOT, "%.1f", mb)) + " MB";
        }
        return Math.max(1, bytes / 1024L) + " KB";
    }

    private WorkflowPlan buildConvertAndMergeToPdfPlan(
            List<UploadedFile> files,
            List<PlanInput> inputs,
            boolean wantsCompress,
            boolean wantsTargetCompress,
            boolean wantsRemoveBlank,
            Long maxSizeBytes,
            String requestedOutputStem
    ) {
        List<PlanNode> nodes = new ArrayList<>();
        List<String> mergeInputRefs = new ArrayList<>();
        List<String> mergeDeps = new ArrayList<>();
        int convertIndex = 1;

        for (UploadedFile file : files) {
            if (FileTypeDetector.MIME_PDF.equals(file.getDetectedMime())) {
                mergeInputRefs.add("file:" + file.getId());
                continue;
            }
            if (!canConvertToPdf(file)) {
                throw new BadRequestException(
                        "Cannot auto-convert '" + file.getOriginalName() + "' (." + file.getFileExtension()
                                + ") to PDF. Remove or uncheck it, or bundle everything into a ZIP instead.");
            }
            String nodeId = "convert-" + convertIndex++;
            String toolName = conversionToolFor(file);
            String outName = FilenameSanitizer.stripExtension(file.getOriginalName()) + ".pdf";
            nodes.add(node(nodeId, toolName, "Convert " + file.getOriginalName() + " → PDF",
                    List.of(), List.of("file:" + file.getId()), Map.of("outputFileName", outName), "FAIL_WORKFLOW"));
            mergeDeps.add(nodeId);
            mergeInputRefs.add("step:" + nodeId + ".output[0]");
        }

        String finalPdfName = outputNameOrDefault(requestedOutputStem, ".pdf", "combined.pdf");
        String mergeOutName = (wantsCompress || wantsRemoveBlank) ? "combined.pdf" : finalPdfName;
        String mergeLabel = mergeDeps.isEmpty()
                ? "Merge " + files.size() + " PDF files → " + mergeOutName
                : "Merge " + files.size() + " files in order → " + mergeOutName;
        nodes.add(node("merge-1", "merge_pdf", mergeLabel,
                mergeDeps, mergeInputRefs, Map.of("outputFileName", mergeOutName), "FAIL_WORKFLOW"));

        String finalRef = "step:merge-1.output[0]";
        String lastNode = "merge-1";
        if (wantsRemoveBlank) {
            nodes.add(node("clean-blank-1", "delete_pdf_pages", "Remove blank pages",
                    List.of(lastNode), List.of(finalRef), Map.of("removeBlank", "true"), "FAIL_WORKFLOW"));
            finalRef = "step:clean-blank-1.output[0]";
            lastNode = "clean-blank-1";
        }
        if (wantsCompress) {
            Map<String, Object> compParams = new LinkedHashMap<>();
            if (maxSizeBytes != null) {
                compParams.put("maxSizeBytes", maxSizeBytes);
                if (wantsTargetCompress) compParams.put("targetBytes", maxSizeBytes);
            }
            String compName = outputNameOrDefault(requestedOutputStem, ".pdf", "combined_optimized.pdf");
            compParams.put("outputFileName", compName);
            String compTool = wantsTargetCompress ? "compress_pdf_target" : "compress_pdf";
            String compLabel = wantsTargetCompress
                    ? "Compress PDF to target → " + compName
                    : "Optimize PDF (lossless) → " + compName;
            nodes.add(node("compress-1", compTool, compLabel,
                    List.of(lastNode), List.of(finalRef), compParams, "FAIL_WORKFLOW"));
            finalRef = "step:compress-1.output[0]";
            lastNode = "compress-1";
        }
        if (maxSizeBytes != null) {
            nodes.add(node("validate-out", "validate_pdf", "Verify final PDF size limit",
                    List.of(lastNode), List.of(finalRef),
                    Map.of("maxSizeBytes", maxSizeBytes), "ABORT_DEPENDENTS"));
        }

        String title = requestedOutputStem != null
                ? "Build " + finalPdfName
                : (mergeDeps.isEmpty() ? "Merge " + files.size() + " PDFs" : "Convert & Merge " + files.size() + " files → PDF");
        return new WorkflowPlan(WorkflowPlan.CURRENT_VERSION, title,
                "DETERMINISTIC", false, inputs, nodes, List.of(finalRef));
    }

    private List<UploadedFile> orderByPromptMention(String lowerPrompt, List<UploadedFile> files) {
        if (files.size() < 2) {
            return files;
        }
        record Indexed(UploadedFile file, int mentionPos, int originalIdx) {}
        List<Indexed> ranked = new ArrayList<>();
        boolean anyMentioned = false;
        for (int i = 0; i < files.size(); i++) {
            UploadedFile f = files.get(i);
            int pos = findMentionIndex(lowerPrompt, f);
            if (pos >= 0) {
                anyMentioned = true;
            }
            ranked.add(new Indexed(f, pos >= 0 ? pos : Integer.MAX_VALUE, i));
        }
        if (!anyMentioned) {
            return files;
        }
        ranked.sort((a, b) -> {
            int cmp = Integer.compare(a.mentionPos(), b.mentionPos());
            return cmp != 0 ? cmp : Integer.compare(a.originalIdx(), b.originalIdx());
        });
        return ranked.stream().map(Indexed::file).toList();
    }

    private int findMentionIndex(String lowerPrompt, UploadedFile file) {
        String full = file.getOriginalName().toLowerCase(Locale.ROOT);
        int idx = lowerPrompt.indexOf(full);
        if (idx >= 0) return idx;

        String stem = FilenameSanitizer.stripExtension(full).replace('_', ' ').replace('-', ' ').trim();
        if (stem.length() >= 3) {
            idx = lowerPrompt.indexOf(stem);
            if (idx >= 0) return idx;
            String compactStem = stem.replace(" ", "");
            idx = lowerPrompt.indexOf(compactStem);
            if (idx >= 0) return idx;
        }

        // Fall back to semantic type keyword only when useful
        String mime = file.getDetectedMime();
        if (FileTypeDetector.SPREADSHEET_MIMES.contains(mime)) {
            int pos = firstIndexOf(lowerPrompt, "excel", "spreadsheet", "xlsx", "xls", "csv");
            if (pos >= 0) return pos;
        } else if (FileTypeDetector.DOCUMENT_MIMES.contains(mime)) {
            int pos = firstIndexOf(lowerPrompt, "word", "docx", "doc ", "markdown", "notes");
            if (pos >= 0) return pos;
        } else if (FileTypeDetector.PRESENTATION_MIMES.contains(mime)) {
            int pos = firstIndexOf(lowerPrompt, "powerpoint", "pptx", "ppt", "slides", "deck");
            if (pos >= 0) return pos;
        } else if (FileTypeDetector.IMAGE_MIMES.contains(mime)) {
            int pos = firstIndexOf(lowerPrompt, "image", "photo", "picture", "png", "jpg", "webp");
            if (pos >= 0) return pos;
        }
        return -1;
    }

    private int firstIndexOf(String text, String... terms) {
        int best = Integer.MAX_VALUE;
        for (String term : terms) {
            int pos = text.indexOf(term);
            if (pos >= 0 && pos < best) {
                best = pos;
            }
        }
        return best == Integer.MAX_VALUE ? -1 : best;
    }

    private String extractOutputStem(String prompt) {
        Matcher m = OUTPUT_NAME_PATTERN.matcher(prompt);
        if (!m.find()) {
            return null;
        }
        String candidate = m.group(1).trim();
        candidate = LEADING_TRAILING_STOPWORDS.matcher(candidate).replaceAll("").trim();
        candidate = candidate.replaceAll("[.,;:]+$", "").trim();
        if (candidate.isEmpty()) {
            return null;
        }
        String sanitized = FilenameSanitizer.sanitize(candidate, "");
        if (sanitized.isBlank()) {
            return null;
        }
        return FilenameSanitizer.stripExtension(sanitized);
    }

    private String outputNameOrDefault(String stem, String extension, String fallback) {
        if (stem == null || stem.isBlank()) {
            return fallback;
        }
        String ext = extension.startsWith(".") ? extension : "." + extension;
        return FilenameSanitizer.sanitize(stem + ext, fallback);
    }

    private boolean allConvertibleToPdf(List<UploadedFile> files) {
        return files.stream().allMatch(f -> FileTypeDetector.MIME_PDF.equals(f.getDetectedMime()) || canConvertToPdf(f));
    }

    private boolean canConvertToPdf(UploadedFile file) {
        String mime = file.getDetectedMime();
        return FileTypeDetector.SPREADSHEET_MIMES.contains(mime)
                || FileTypeDetector.DOCUMENT_MIMES.contains(mime)
                || FileTypeDetector.PRESENTATION_MIMES.contains(mime)
                || FileTypeDetector.IMAGE_MIMES.contains(mime);
    }

    private String conversionToolFor(UploadedFile file) {
        String mime = file.getDetectedMime();
        if (FileTypeDetector.SPREADSHEET_MIMES.contains(mime)) return "spreadsheet_to_pdf";
        if (FileTypeDetector.DOCUMENT_MIMES.contains(mime)) return "document_to_pdf";
        if (FileTypeDetector.PRESENTATION_MIMES.contains(mime)) return "presentation_to_pdf";
        if (FileTypeDetector.IMAGE_MIMES.contains(mime)) return "images_to_pdf";
        throw new BadRequestException("No PDF converter available for " + file.getOriginalName());
    }

    private WorkflowPlan single(String title, List<PlanInput> inputs, PlanNode node, List<String> finalOutputs) {
        return new WorkflowPlan(WorkflowPlan.CURRENT_VERSION, title, "DETERMINISTIC", false, inputs, List.of(node), finalOutputs);
    }

    private PlanNode node(String id, String tool, String label, List<String> dependsOn,
                          List<String> inputRefs, Map<String, Object> params, String onFailure) {
        return new PlanNode(id, tool, label, dependsOn, inputRefs, params, new RetrySpec(1, 500), 60, onFailure);
    }

    private List<String> refsByMime(List<UploadedFile> files, String mime) {
        return files.stream().filter(f -> mime.equals(f.getDetectedMime())).map(f -> "file:" + f.getId()).toList();
    }

    private List<String> refsByMimes(List<UploadedFile> files, String m1, String m2) {
        return files.stream()
                .filter(f -> m1.equals(f.getDetectedMime()) || m2.equals(f.getDetectedMime()))
                .map(f -> "file:" + f.getId())
                .toList();
    }

    private boolean containsAny(String text, String... keywords) {
        for (String kw : keywords) {
            if (text.contains(kw)) return true;
        }
        return false;
    }

    private Long extractMaxSizeBytes(String text) {
        Matcher m = SIZE_LIMIT_PATTERN.matcher(text);
        if (!m.find()) return null;
        double value = Double.parseDouble(m.group(1));
        String unit = m.group(2).toLowerCase(Locale.ROOT);
        return switch (unit) {
            case "mb" -> Math.round(value * 1024 * 1024);
            case "kb" -> Math.round(value * 1024);
            default -> Math.round(value);
        };
    }
}
