package com.labslot.drop;

import java.util.Locale;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileTypeDetector;

public enum DropFormat {
    TXT("txt", FileTypeDetector.MIME_TXT),
    MD("md", FileTypeDetector.MIME_MD),
    JSON("json", FileTypeDetector.MIME_JSON),
    CSV("csv", FileTypeDetector.MIME_CSV);

    private final String extension;
    private final String mimeType;

    DropFormat(String extension, String mimeType) {
        this.extension = extension;
        this.mimeType = mimeType;
    }

    public String extension() {
        return extension;
    }

    public String mimeType() {
        return mimeType;
    }

    public static DropFormat fromString(String raw) {
        if (raw == null || raw.isBlank()) {
            return TXT;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith(".")) {
            normalized = normalized.substring(1);
        }
        return switch (normalized) {
            case "txt", "text", "plain" -> TXT;
            case "md", "markdown" -> MD;
            case "json" -> JSON;
            case "csv" -> CSV;
            default -> throw new BadRequestException(
                    "Unsupported drop format '" + raw + "'. Allowed: txt, md, json, csv.");
        };
    }
}
