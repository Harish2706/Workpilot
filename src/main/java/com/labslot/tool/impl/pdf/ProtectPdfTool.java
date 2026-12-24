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
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.springframework.stereotype.Component;

@Component
public class ProtectPdfTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "protect_pdf",
            "PDF",
            "Protect PDF",
            "Encrypts a PDF with AES-256 password protection. Passwords are never saved or logged.",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("password", "password", "Password", true, "", "Password required to open the PDF (min 4 chars).")
            ),
            "AES-256 encrypted PDF file"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_PDF.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("protect_pdf requires exactly 1 PDF file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String password = context.stringParam("password", null);
        if (password == null || password.length() < 4) {
            throw new BadRequestException("Please provide a password of at least 4 characters");
        }
        String ownerPassword = context.stringParam("ownerPassword", password);
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_protected.pdf",
                ".pdf"
        );
        Path outPath = context.workDir().resolve(outName);
        int pageCount;

        try (PDDocument doc = Loader.loadPDF(input.path().toFile())) {
            AccessPermission ap = new AccessPermission();
            StandardProtectionPolicy policy = new StandardProtectionPolicy(ownerPassword, password, ap);
            policy.setEncryptionKeyLength(256);
            doc.protect(policy);
            pageCount = doc.getNumberOfPages();
            doc.save(outPath.toFile());
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("pageCount", pageCount);
        meta.put("encryption", "AES-256");
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
    }
}
