package com.labslot.formagent;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileTypeDetector;
import com.labslot.file.UploadedFile;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Component;

@Component
public class FormTextExtractor {

    private static final int MAX_TEXT_CHARS = 120_000;

    public String extractText(Path path, UploadedFile file) {
        String mime = file.getDetectedMime();
        try {
            String raw = switch (mime) {
                case FileTypeDetector.MIME_PDF -> extractPdf(path);
                case FileTypeDetector.MIME_DOCX -> extractDocx(path);
                case FileTypeDetector.MIME_DOC -> extractDoc(path);
                case FileTypeDetector.MIME_TXT,
                     FileTypeDetector.MIME_MD,
                     FileTypeDetector.MIME_CSV,
                     FileTypeDetector.MIME_TSV,
                     FileTypeDetector.MIME_JSON -> Files.readString(path, StandardCharsets.UTF_8);
                default -> throw new BadRequestException(
                        "Unsupported source document for Form Agent: " + file.getOriginalName()
                                + ". Use PDF, DOCX, DOC, TXT, MD, CSV, or JSON.");
            };
            if (raw == null) {
                return "";
            }
            return raw.length() > MAX_TEXT_CHARS ? raw.substring(0, MAX_TEXT_CHARS) : raw;
        } catch (BadRequestException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new BadRequestException("Could not read text from '" + file.getOriginalName() + "'");
        }
    }

    private String extractPdf(Path path) throws IOException {
        try (PDDocument doc = Loader.loadPDF(path.toFile())) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            return stripper.getText(doc);
        }
    }

    private String extractDocx(Path path) throws IOException {
        try (InputStream in = Files.newInputStream(path);
             XWPFDocument doc = new XWPFDocument(in);
             XWPFWordExtractor extractor = new XWPFWordExtractor(doc)) {
            return extractor.getText();
        }
    }

    private String extractDoc(Path path) throws IOException {
        try (InputStream in = Files.newInputStream(path);
             HWPFDocument doc = new HWPFDocument(in);
             WordExtractor extractor = new WordExtractor(doc)) {
            return extractor.getText();
        }
    }
}
