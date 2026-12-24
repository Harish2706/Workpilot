package com.labslot.file;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.imageio.ImageIO;

import com.labslot.common.BadRequestException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.poi.hslf.usermodel.HSLFSlideShow;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Component;

@Component
public class FileTypeDetector {

    public static final String MIME_PDF = "application/pdf";
    public static final String MIME_DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    public static final String MIME_DOC = "application/msword";
    public static final String MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    public static final String MIME_XLS = "application/vnd.ms-excel";
    public static final String MIME_PPTX = "application/vnd.openxmlformats-officedocument.presentationml.presentation";
    public static final String MIME_PPT = "application/vnd.ms-powerpoint";
    public static final String MIME_CSV = "text/csv";
    public static final String MIME_TSV = "text/tab-separated-values";
    public static final String MIME_TXT = "text/plain";
    public static final String MIME_MD = "text/markdown";
    public static final String MIME_JSON = "application/json";
    public static final String MIME_ZIP = "application/zip";
    public static final String MIME_PNG = "image/png";
    public static final String MIME_JPEG = "image/jpeg";
    public static final String MIME_WEBP = "image/webp";

    public static final Set<String> SUPPORTED_EXTENSIONS = Set.of(
            "pdf",
            "docx", "doc",
            "xlsx", "xls",
            "pptx", "ppt",
            "csv", "tsv",
            "png", "jpg", "jpeg", "webp",
            "txt", "md", "json",
            "zip"
    );

    public static final Set<String> IMAGE_MIMES = Set.of(MIME_PNG, MIME_JPEG, MIME_WEBP);
    public static final Set<String> SPREADSHEET_MIMES = Set.of(MIME_XLSX, MIME_XLS, MIME_CSV, MIME_TSV);
    public static final Set<String> DOCUMENT_MIMES = Set.of(MIME_DOCX, MIME_DOC, MIME_TXT, MIME_MD);
    public static final Set<String> PRESENTATION_MIMES = Set.of(MIME_PPTX, MIME_PPT);

    private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] ZIP_LOCAL_MAGIC = {0x50, 0x4B, 0x03, 0x04};
    private static final byte[] ZIP_EMPTY_MAGIC = {0x50, 0x4B, 0x05, 0x06};
    private static final byte[] OLE2_MAGIC = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1};
    private static final byte[] PNG_MAGIC = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] JPEG_MAGIC = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] RIFF_MAGIC = "RIFF".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] WEBP_TAG = "WEBP".getBytes(StandardCharsets.US_ASCII);

    public DetectedFile inspect(Path file, String originalName) {
        String ext = FilenameSanitizer.extractExtension(originalName);
        if (!SUPPORTED_EXTENSIONS.contains(ext)) {
            throw new BadRequestException(
                    "Unsupported file type '." + (ext.isEmpty() ? "unknown" : ext)
                            + "'. Supported: PDF, Word (.docx/.doc), Excel (.xlsx/.xls), CSV/TSV, "
                            + "PowerPoint (.pptx/.ppt), Images (.png/.jpg/.jpeg/.webp), Text/Markdown (.txt/.md), and ZIP.");
        }

        byte[] header = readHeader(file, 1024);
        if (header.length == 0) {
            throw new BadRequestException("File '" + originalName + "' is empty. Please upload a non-empty file.");
        }

        return switch (ext) {
            case "pdf" -> inspectPdf(file, originalName, header);
            case "docx" -> inspectDocx(file, originalName, header);
            case "doc" -> inspectDoc(file, originalName, header);
            case "xlsx" -> inspectXlsx(file, originalName, header);
            case "xls" -> inspectXls(file, originalName, header);
            case "pptx" -> inspectPptx(file, originalName, header);
            case "ppt" -> inspectPpt(file, originalName, header);
            case "png" -> inspectImage(file, originalName, ext, MIME_PNG, header);
            case "jpg", "jpeg" -> inspectImage(file, originalName, ext, MIME_JPEG, header);
            case "webp" -> inspectImage(file, originalName, ext, MIME_WEBP, header);
            case "zip" -> inspectZip(file, originalName, header);
            case "csv" -> inspectText(file, originalName, ext, MIME_CSV, header);
            case "tsv" -> inspectText(file, originalName, ext, MIME_TSV, header);
            case "md" -> inspectText(file, originalName, ext, MIME_MD, header);
            case "json" -> inspectText(file, originalName, ext, MIME_JSON, header);
            case "txt" -> inspectText(file, originalName, ext, MIME_TXT, header);
            default -> throw new BadRequestException("Unsupported file type: " + originalName);
        };
    }

    private DetectedFile inspectPdf(Path file, String name, byte[] header) {
        if (!startsWith(header, PDF_MAGIC)) {
            throw new BadRequestException("File '" + name + "' is not a valid PDF (header mismatch).");
        }
        try (PDDocument doc = Loader.loadPDF(file.toFile())) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("pageCount", doc.getNumberOfPages());
            meta.put("encrypted", doc.isEncrypted());
            return new DetectedFile(MIME_PDF, "pdf", meta);
        } catch (IOException ex) {
            throw new BadRequestException("File '" + name + "' is a corrupted or password-protected PDF.");
        }
    }

    private DetectedFile inspectDocx(Path file, String name, byte[] header) {
        if (!startsWith(header, ZIP_LOCAL_MAGIC)) {
            throw new BadRequestException("File '" + name + "' is not a valid Word (.docx) document.");
        }
        try (InputStream in = Files.newInputStream(file);
             XWPFDocument doc = new XWPFDocument(in)) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("paragraphCount", doc.getParagraphs().size());
            meta.put("tableCount", doc.getTables().size());
            return new DetectedFile(MIME_DOCX, "docx", meta);
        } catch (Exception ex) {
            throw new BadRequestException("File '" + name + "' could not be read as a valid Word (.docx) document.");
        }
    }

    private DetectedFile inspectDoc(Path file, String name, byte[] header) {
        if (!startsWith(header, OLE2_MAGIC)) {
            throw new BadRequestException("File '" + name + "' is not a valid legacy Word (.doc) document.");
        }
        try (InputStream in = Files.newInputStream(file);
             HWPFDocument doc = new HWPFDocument(in)) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("paragraphCount", doc.getRange().numParagraphs());
            return new DetectedFile(MIME_DOC, "doc", meta);
        } catch (Exception ex) {
            throw new BadRequestException("File '" + name + "' could not be read as a valid .doc document.");
        }
    }

    private DetectedFile inspectXlsx(Path file, String name, byte[] header) {
        if (!startsWith(header, ZIP_LOCAL_MAGIC)) {
            throw new BadRequestException("File '" + name + "' is not a valid XLSX workbook.");
        }
        try (InputStream in = Files.newInputStream(file);
             Workbook workbook = new XSSFWorkbook(in)) {
            return extractWorkbookMeta(workbook, MIME_XLSX, "xlsx");
        } catch (Exception ex) {
            throw new BadRequestException("File '" + name + "' could not be read as a valid XLSX workbook.");
        }
    }

    private DetectedFile inspectXls(Path file, String name, byte[] header) {
        if (!startsWith(header, OLE2_MAGIC)) {
            throw new BadRequestException("File '" + name + "' is not a valid legacy Excel (.xls) workbook.");
        }
        try (InputStream in = Files.newInputStream(file);
             Workbook workbook = new HSSFWorkbook(in)) {
            return extractWorkbookMeta(workbook, MIME_XLS, "xls");
        } catch (Exception ex) {
            throw new BadRequestException("File '" + name + "' could not be read as a valid .xls workbook.");
        }
    }

    private DetectedFile extractWorkbookMeta(Workbook workbook, String mime, String ext) {
        List<String> sheets = new ArrayList<>();
        int totalRows = 0;
        for (int i = 0; i < workbook.getNumberOfSheets(); i++) {
            var sheet = workbook.getSheetAt(i);
            sheets.add(sheet.getSheetName());
            totalRows += sheet.getPhysicalNumberOfRows();
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("sheetCount", sheets.size());
        meta.put("sheetNames", sheets);
        meta.put("rowCount", totalRows);
        return new DetectedFile(mime, ext, meta);
    }

    private DetectedFile inspectPptx(Path file, String name, byte[] header) {
        if (!startsWith(header, ZIP_LOCAL_MAGIC)) {
            throw new BadRequestException("File '" + name + "' is not a valid PowerPoint (.pptx) file.");
        }
        try (InputStream in = Files.newInputStream(file);
             XMLSlideShow show = new XMLSlideShow(in)) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("slideCount", show.getSlides().size());
            return new DetectedFile(MIME_PPTX, "pptx", meta);
        } catch (Exception ex) {
            throw new BadRequestException("File '" + name + "' could not be read as a valid .pptx presentation.");
        }
    }

    private DetectedFile inspectPpt(Path file, String name, byte[] header) {
        if (!startsWith(header, OLE2_MAGIC)) {
            throw new BadRequestException("File '" + name + "' is not a valid legacy PowerPoint (.ppt) file.");
        }
        try (InputStream in = Files.newInputStream(file);
             HSLFSlideShow show = new HSLFSlideShow(in)) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("slideCount", show.getSlides().size());
            return new DetectedFile(MIME_PPT, "ppt", meta);
        } catch (Exception ex) {
            throw new BadRequestException("File '" + name + "' could not be read as a valid .ppt presentation.");
        }
    }

    private DetectedFile inspectImage(Path file, String name, String ext, String mime, byte[] header) {
        boolean validMagic = switch (mime) {
            case MIME_PNG -> startsWith(header, PNG_MAGIC);
            case MIME_JPEG -> startsWith(header, JPEG_MAGIC);
            case MIME_WEBP -> header.length >= 12 && startsWith(header, RIFF_MAGIC)
                    && matchesAt(header, 8, WEBP_TAG);
            default -> false;
        };
        if (!validMagic) {
            throw new BadRequestException("File '" + name + "' does not have a valid " + ext.toUpperCase() + " image header.");
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        try {
            BufferedImage img = ImageIO.read(file.toFile());
            if (img == null) {
                throw new BadRequestException("File '" + name + "' could not be decoded as a valid image.");
            }
            meta.put("width", img.getWidth());
            meta.put("height", img.getHeight());
        } catch (BadRequestException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new BadRequestException("File '" + name + "' could not be decoded as a valid image.");
        }
        return new DetectedFile(mime, ext, meta);
    }

    private DetectedFile inspectZip(Path file, String name, byte[] header) {
        if (!startsWith(header, ZIP_LOCAL_MAGIC) && !startsWith(header, ZIP_EMPTY_MAGIC)) {
            throw new BadRequestException("File '" + name + "' is not a valid ZIP archive.");
        }
        int entryCount = 0;
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(file))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    entryCount++;
                }
                if (entryCount > 5000) {
                    throw new BadRequestException("ZIP archive contains too many entries (max 5000).");
                }
                zis.closeEntry();
            }
        } catch (BadRequestException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new BadRequestException("File '" + name + "' is a corrupted ZIP archive.");
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("entryCount", entryCount);
        return new DetectedFile(MIME_ZIP, "zip", meta);
    }

    private DetectedFile inspectText(Path file, String name, String ext, String mime, byte[] header) {
        for (byte b : header) {
            if (b == 0) {
                throw new BadRequestException("File '" + name + "' appears to be binary, not valid " + ext.toUpperCase() + ".");
            }
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            long lines = 0;
            while (reader.readLine() != null && lines < 500_000) {
                lines++;
            }
            meta.put("lineCount", lines);
        } catch (IOException ex) {
            throw new BadRequestException("File '" + name + "' is not valid UTF-8 " + ext.toUpperCase() + ".");
        }
        return new DetectedFile(mime, ext, meta);
    }

    private byte[] readHeader(Path file, int maxBytes) {
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[maxBytes];
            int read = in.read(buffer);
            return read <= 0 ? new byte[0] : Arrays.copyOf(buffer, read);
        } catch (IOException ex) {
            throw new BadRequestException("Unable to inspect uploaded file.");
        }
    }

    private boolean startsWith(byte[] data, byte[] prefix) {
        return matchesAt(data, 0, prefix);
    }

    private boolean matchesAt(byte[] data, int offset, byte[] prefix) {
        if (data.length < offset + prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[offset + i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    public record DetectedFile(String mimeType, String extension, Map<String, Object> metadata) {
    }
}
