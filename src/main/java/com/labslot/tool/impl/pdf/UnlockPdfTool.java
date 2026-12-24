package com.labslot.tool.impl.pdf;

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
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.springframework.stereotype.Component;

@Component
public class UnlockPdfTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "unlock_pdf",
            "PDF",
            "Unlock PDF",
            "Removes password encryption from a PDF when you supply the valid password. Cannot crack unknown passwords.",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("password", "password", "Current Password", true, "", "The existing password for this PDF.")
            ),
            "Unlocked PDF file"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_PDF.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("unlock_pdf requires exactly 1 PDF file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String password = context.stringParam("password", "");
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_unlocked.pdf",
                ".pdf"
        );
        Path outPath = context.workDir().resolve(outName);
        int pageCount;

        try (PDDocument doc = Loader.loadPDF(input.path().toFile(), password)) {
            doc.setAllSecurityToBeRemoved(true);
            pageCount = doc.getNumberOfPages();
            doc.save(outPath.toFile());
        } catch (InvalidPasswordException ex) {
            throw new BadRequestException("Incorrect password for this PDF. WorkPilot does not bypass unknown passwords.");
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("pageCount", pageCount);
        meta.put("unlocked", true);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
    }
}
