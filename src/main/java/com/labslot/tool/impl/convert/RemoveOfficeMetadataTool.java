package com.labslot.tool.impl.convert;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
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
import org.apache.poi.ooxml.POIXMLProperties;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Component;

@Component
public class RemoveOfficeMetadataTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "remove_office_metadata",
            "CONVERT",
            "Remove Office Metadata",
            "Scrubs author, company, title, subject, keywords, and revision metadata from .docx, .xlsx, and .pptx files.",
            List.of("docx", "xlsx", "pptx"),
            List.of(FileTypeDetector.MIME_DOCX, FileTypeDetector.MIME_XLSX, FileTypeDetector.MIME_PPTX),
            List.of(FileTypeDetector.MIME_DOCX, FileTypeDetector.MIME_XLSX, FileTypeDetector.MIME_PPTX),
            1,
            1,
            List.of(),
            "Scrubbed Office file matching input format"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1) {
            throw new BadRequestException("remove_office_metadata requires 1 DOCX, XLSX, or PPTX file");
        }
        String mime = inputs.get(0).mimeType();
        if (!FileTypeDetector.MIME_DOCX.equals(mime)
                && !FileTypeDetector.MIME_XLSX.equals(mime)
                && !FileTypeDetector.MIME_PPTX.equals(mime)) {
            throw new BadRequestException("remove_office_metadata only accepts .docx, .xlsx, or .pptx files");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String ext = FilenameSanitizer.extractExtension(input.fileName());
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_clean." + ext,
                "." + ext
        );
        Path outPath = context.workDir().resolve(outName);

        switch (input.mimeType()) {
            case FileTypeDetector.MIME_DOCX -> {
                try (InputStream in = Files.newInputStream(input.path());
                     XWPFDocument doc = new XWPFDocument(in);
                     OutputStream out = Files.newOutputStream(outPath)) {
                    scrubProperties(doc.getProperties());
                    doc.write(out);
                }
            }
            case FileTypeDetector.MIME_XLSX -> {
                try (InputStream in = Files.newInputStream(input.path());
                     XSSFWorkbook wb = new XSSFWorkbook(in);
                     OutputStream out = Files.newOutputStream(outPath)) {
                    scrubProperties(wb.getProperties());
                    wb.write(out);
                }
            }
            case FileTypeDetector.MIME_PPTX -> {
                try (InputStream in = Files.newInputStream(input.path());
                     XMLSlideShow ppt = new XMLSlideShow(in);
                     OutputStream out = Files.newOutputStream(outPath)) {
                    scrubProperties(ppt.getProperties());
                    ppt.write(out);
                }
            }
            default -> throw new BadRequestException("Unsupported file type");
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("metadataRemoved", true);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, input.mimeType(), meta)), meta);
    }

    private void scrubProperties(POIXMLProperties props) {
        if (props == null) return;
        POIXMLProperties.CoreProperties core = props.getCoreProperties();
        if (core != null) {
            core.setCreator("");
            core.setLastModifiedByUser("");
            core.setTitle("");
            core.setSubjectProperty("");
            core.setDescription("");
            core.setKeywords("");
            core.setCategory("");
        }
        POIXMLProperties.ExtendedProperties ext = props.getExtendedProperties();
        if (ext != null && ext.getUnderlyingProperties() != null) {
            ext.getUnderlyingProperties().setCompany("");
            ext.getUnderlyingProperties().setManager("");
        }
    }
}
