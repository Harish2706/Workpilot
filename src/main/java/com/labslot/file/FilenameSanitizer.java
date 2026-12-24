package com.labslot.file;

import java.nio.file.Path;

public final class FilenameSanitizer {

    private FilenameSanitizer() {
    }

    public static String sanitize(String rawName, String fallback) {
        if (rawName == null || rawName.isBlank()) {
            return fallback;
        }
        String normalized = rawName.replace('\\', '/');
        String base = Path.of(normalized).getFileName() != null
                ? Path.of(normalized).getFileName().toString()
                : fallback;
        String cleaned = base.replaceAll("[^a-zA-Z0-9._-]", "_");
        while (cleaned.contains("..")) {
            cleaned = cleaned.replace("..", ".");
        }
        cleaned = cleaned.replaceAll("^\\.+", "");
        if (cleaned.isBlank()) {
            return fallback;
        }
        if (cleaned.length() > 180) {
            int dot = cleaned.lastIndexOf('.');
            if (dot > 0 && cleaned.length() - dot <= 12) {
                String ext = cleaned.substring(dot);
                cleaned = cleaned.substring(0, 180 - ext.length()) + ext;
            } else {
                cleaned = cleaned.substring(0, 180);
            }
        }
        return cleaned;
    }

    public static String extractExtension(String filename) {
        if (filename == null) {
            return "";
        }
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return "";
        }
        return filename.substring(dot + 1).toLowerCase();
    }

    public static String stripExtension(String filename) {
        if (filename == null) {
            return "output";
        }
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }
}
