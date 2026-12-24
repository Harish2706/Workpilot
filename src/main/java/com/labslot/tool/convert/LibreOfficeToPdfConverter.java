package com.labslot.tool.convert;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import com.labslot.common.BadRequestException;
import com.labslot.tool.ToolExecutionContext;
import com.labslot.tool.ToolInput;
import org.apache.commons.io.FileUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class LibreOfficeToPdfConverter implements OfficeToPdfConverter {

    private static final Logger log = LoggerFactory.getLogger(LibreOfficeToPdfConverter.class);

    private final String binary;
    private final int timeoutSeconds;
    private final Semaphore lock = new Semaphore(1);
    private volatile Boolean availableCache;

    public LibreOfficeToPdfConverter(
            @Value("${app.office.libreoffice-bin:soffice}") String binary,
            @Value("${app.office.timeout-seconds:60}") int timeoutSeconds
    ) {
        this.binary = binary;
        this.timeoutSeconds = timeoutSeconds;
    }

    @Override
    public String engineName() {
        return "libreoffice";
    }

    @Override
    public boolean isAvailable() {
        Boolean cached = availableCache;
        if (cached != null) {
            return cached;
        }
        boolean found = probeBinary();
        availableCache = found;
        return found;
    }

    @Override
    public void convert(ToolInput input, Path outputPdf, ToolExecutionContext context) throws Exception {
        if (!isAvailable()) {
            throw new BadRequestException("LibreOffice binary '" + binary + "' is not installed on this host.");
        }
        if (!lock.tryAcquire(timeoutSeconds, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Office conversion queue timed out waiting for LibreOffice.");
        }
        Path profileDir = context.workDir().resolve("lo-profile-" + System.nanoTime());
        Path outDir = context.workDir().resolve("lo-out-" + System.nanoTime());
        try {
            Files.createDirectories(profileDir);
            Files.createDirectories(outDir);
            String profileUri = profileDir.toUri().toString();
            List<String> command = List.of(
                    binary,
                    "--headless",
                    "--nologo",
                    "--nofirststartwizard",
                    "-env:UserInstallation=" + profileUri,
                    "--convert-to", "pdf",
                    "--outdir", outDir.toAbsolutePath().toString(),
                    input.path().toAbsolutePath().toString()
            );
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.redirectErrorStream(true);
            Process proc = pb.start();
            boolean finished = proc.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                proc.destroyForcibly();
                throw new IllegalStateException("LibreOffice conversion timed out after " + timeoutSeconds + "s for " + input.fileName());
            }
            if (proc.exitValue() != 0) {
                String out = new String(proc.getInputStream().readAllBytes());
                log.warn("LibreOffice failed (exit {}): {}", proc.exitValue(), out);
                throw new IllegalStateException("LibreOffice failed to convert '" + input.fileName() + "' (exit " + proc.exitValue() + ")");
            }
            Path produced;
            try (var stream = Files.list(outDir)) {
                produced = stream
                        .filter(p -> p.toString().toLowerCase().endsWith(".pdf"))
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("LibreOffice did not produce a PDF for '" + input.fileName() + "'"));
            }
            Files.copy(produced, outputPdf, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } finally {
            FileUtils.deleteQuietly(profileDir.toFile());
            FileUtils.deleteQuietly(outDir.toFile());
            lock.release();
        }
    }

    private boolean probeBinary() {
        try {
            Process proc = new ProcessBuilder(binary, "--version")
                    .redirectErrorStream(true)
                    .start();
            boolean finished = proc.waitFor(5, TimeUnit.SECONDS);
            if (!finished) {
                proc.destroyForcibly();
                return false;
            }
            return proc.exitValue() == 0;
        } catch (Exception ex) {
            return false;
        }
    }
}
