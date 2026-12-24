package com.labslot.common;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/**
 * Lightweight, non-blocking PII & secret tripwire scanner.
 * Runs before Quick Drop creation or bundle sharing to warn users without blocking them.
 */
@Component
public class PiiTripwireScanner {

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern PHONE = Pattern.compile("(?:\\+?\\d{1,3}[\\s-]?)?(?:\\(?\\d{3,5}\\)?[\\s-]?)?\\d{3,5}[\\s-]?\\d{4,5}");
    private static final Pattern API_KEY = Pattern.compile("\\b(?:sk-[A-Za-z0-9_-]{16,}|ghp_[A-Za-z0-9]{20,}|AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_-]{20,})\\b");
    private static final Pattern JWT = Pattern.compile("\\beyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\b");
    private static final Pattern CARD_LIKE = Pattern.compile("\\b(?:\\d{4}[\\s-]?){3}\\d{4}\\b");

    public List<String> scanText(String text) {
        List<String> warnings = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return warnings;
        }
        String sample = text.length() > 60_000 ? text.substring(0, 60_000) : text;

        if (API_KEY.matcher(sample).find()) {
            warnings.add("Possible API key / access token detected — consider adding a passphrase or burn-after-read.");
        }
        if (JWT.matcher(sample).find()) {
            warnings.add("Possible JWT auth token detected — avoid sharing live session tokens unencrypted.");
        }
        if (CARD_LIKE.matcher(sample).find()) {
            warnings.add("Card-like 16-digit number detected — double-check before sharing.");
        }
        if (EMAIL.matcher(sample).find()) {
            warnings.add("Email address detected — add a passphrase if sharing sensitive contact info.");
        }
        var pm = PHONE.matcher(sample);
        while (pm.find()) {
            String digits = pm.group().replaceAll("\\D", "");
            if (digits.length() >= 10 && digits.length() <= 13) {
                warnings.add("Phone number detected — confirm you intend to share it.");
                break;
            }
        }
        return warnings;
    }

    public List<String> scanFilename(String fileName) {
        List<String> warnings = new ArrayList<>();
        if (fileName == null) return warnings;
        String lower = fileName.toLowerCase();
        if (lower.contains("passport") || lower.contains("aadhaar") || lower.contains("ssn")
                || lower.contains("secret") || lower.contains(".env") || lower.contains("id_rsa")) {
            warnings.add("Filename suggests sensitive credentials or ID ('" + fileName
                    + "'). Consider setting a passphrase and burn-after-read.");
        }
        return warnings;
    }
}
