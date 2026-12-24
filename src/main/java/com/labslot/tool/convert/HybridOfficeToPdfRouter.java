package com.labslot.tool.convert;

import java.nio.file.Path;

import com.labslot.tool.ToolExecutionContext;
import com.labslot.tool.ToolInput;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class HybridOfficeToPdfRouter {

    private static final Logger log = LoggerFactory.getLogger(HybridOfficeToPdfRouter.class);

    private final LibreOfficeToPdfConverter libreOffice;
    private final PureJavaOfficeToPdfConverter pureJava;
    private final String mode;

    public HybridOfficeToPdfRouter(
            LibreOfficeToPdfConverter libreOffice,
            PureJavaOfficeToPdfConverter pureJava,
            @Value("${app.office.engine:auto}") String mode) {
        this.libreOffice = libreOffice;
        this.pureJava = pureJava;
        this.mode = mode == null ? "auto" : mode.trim().toLowerCase();
    }

    public String activeEngineName() {
        return switch (mode) {
            case "libreoffice" -> libreOffice.engineName();
            case "java" -> pureJava.engineName();
            default -> libreOffice.isAvailable() ? libreOffice.engineName() : pureJava.engineName();
        };
    }

    public String convert(ToolInput input, Path outputPdf, ToolExecutionContext context) throws Exception {
        if ("libreoffice".equals(mode)) {
            libreOffice.convert(input, outputPdf, context);
            return libreOffice.engineName();
        }
        if ("java".equals(mode)) {
            pureJava.convert(input, outputPdf, context);
            return pureJava.engineName();
        }

        if (libreOffice.isAvailable()) {
            try {
                libreOffice.convert(input, outputPdf, context);
                return libreOffice.engineName();
            } catch (Exception ex) {
                log.warn("LibreOffice conversion failed for {}; falling back to pure-Java renderer: {}",
                        input.fileName(), ex.getMessage());
            }
        }
        pureJava.convert(input, outputPdf, context);
        return pureJava.engineName();
    }
}
