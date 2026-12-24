package com.labslot.formagent;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.labslot.common.BadRequestException;
import org.springframework.stereotype.Service;

/**
 * Strictly guarded public Google Form parser.
 * - Accepts ONLY https://docs.google.com/forms/d/(e/)?<id>/viewform
 * - Disables arbitrary redirects & caps response body at 2 MB
 * - Never logs URLs/HTML or persists extracted content
 */
@Service
public class PublicGoogleFormParser {

    static final int MAX_BODY_BYTES = 2 * 1024 * 1024; // 2 MB cap
    private static final int MAX_URL_LENGTH = 2048;
    private static final int MAX_REDIRECTS = 2;
    private static final Duration TIMEOUT = Duration.ofSeconds(8);
    private static final String BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    private static final Pattern FORM_PATH_PATTERN =
            Pattern.compile("^/forms/d/(?:e/)?[A-Za-z0-9_-]{10,180}/viewform$");
    private static final String LOAD_DATA_MARKER = "FB_PUBLIC_LOAD_DATA_";

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public PublicGoogleFormParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /** Validates and strips query/fragment down to canonical https://docs.google.com/forms/d/.../viewform. */
    public String validateAndNormalizeUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new BadRequestException("Please paste a public Google Form link.");
        }
        String trimmed = rawUrl.trim();
        if (trimmed.length() > MAX_URL_LENGTH) {
            throw new BadRequestException("Google Form URL is too long.");
        }

        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Invalid Google Form URL format.");
        }

        String scheme = uri.getScheme();
        if (scheme == null || !"https".equalsIgnoreCase(scheme)) {
            throw new BadRequestException("Only https:// Google Form links are supported.");
        }
        if (uri.getRawUserInfo() != null) {
            throw new BadRequestException("Invalid Google Form URL.");
        }
        int port = uri.getPort();
        if (port != -1 && port != 443) {
            throw new BadRequestException("Only standard HTTPS Google Form links are supported.");
        }
        String host = uri.getHost();
        if (host == null || !"docs.google.com".equals(host.toLowerCase(Locale.ROOT))) {
            throw new BadRequestException("Only docs.google.com Google Form links are allowed.");
        }
        String path = uri.getRawPath();
        if (path == null || !FORM_PATH_PATTERN.matcher(path).matches()) {
            throw new BadRequestException(
                    "Link must be a public Google Form ending in /viewform (e.g. https://docs.google.com/forms/d/e/.../viewform).");
        }
        return "https://docs.google.com" + path;
    }

    public ParsedPublicForm fetchAndParse(String rawUrl) {
        String safeUrl = validateAndNormalizeUrl(rawUrl);
        String html = fetchHtmlSafely(safeUrl);
        return parseHtml(html);
    }

    private String fetchHtmlSafely(String startUrl) {
        String currentUrl = startUrl;
        for (int hops = 0; hops <= MAX_REDIRECTS; hops++) {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(currentUrl))
                    .timeout(TIMEOUT)
                    .header("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Encoding", "gzip")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .header("User-Agent", BROWSER_UA)
                    .GET()
                    .build();

            HttpResponse<InputStream> response;
            try {
                response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            } catch (HttpTimeoutException ex) {
                throw new FormFetchException(504,
                        "Google Forms timed out while loading this link. Try again or use Paste Questions.");
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new FormFetchException(504,
                        "Timed out reading this Google Form. Use Paste Questions instead.");
            } catch (IOException ex) {
                throw new FormFetchException(502,
                        "Could not reach Google Forms right now. Try again or use Paste Questions.");
            }

            try (InputStream rawStream = response.body()) {
                int code = response.statusCode();
                if (code >= 300 && code < 400) {
                    String location = response.headers().firstValue("Location").orElse("");
                    if (location.isBlank() || hops == MAX_REDIRECTS) {
                        throw new FormUnreadableException(
                                "This form requires sign-in or redirected away from Google Forms. Use Paste Questions instead.");
                    }
                    // Reject redirects to accounts.google.com or any non-docs.google.com target!
                    try {
                        URI resolved = URI.create(currentUrl).resolve(location);
                        currentUrl = validateAndNormalizeUrl(resolved.toString());
                    } catch (BadRequestException | IllegalArgumentException ex) {
                        throw new FormUnreadableException(
                                "This form appears to be private or requires Google sign-in. Use Paste Questions instead.");
                    }
                    continue;
                }
                if (code == 401 || code == 403 || code == 404) {
                    throw new FormUnreadableException(
                            "This Google Form is private, closed, or could not be found. Use Paste Questions instead.");
                }
                if (code >= 500) {
                    throw new FormFetchException(502,
                            "Google Forms returned an upstream error (" + code + "). Try again or use Paste Questions.");
                }
                if (code < 200 || code >= 300) {
                    throw new FormUnreadableException(
                            "Google Forms did not return a readable public page. Use Paste Questions instead.");
                }
                String contentEncoding = response.headers().firstValue("Content-Encoding").orElse("");
                if (contentEncoding.toLowerCase(Locale.ROOT).contains("gzip")) {
                    try (InputStream gzipIn = new GZIPInputStream(rawStream)) {
                        return readBoundedUtf8(gzipIn);
                    }
                }
                return readBoundedUtf8(rawStream);
            } catch (IOException ex) {
                throw new FormFetchException(502,
                        "Could not finish reading this Google Form. Use Paste Questions instead.");
            }
        }
        throw new FormUnreadableException("Could not read this Google Form. Use Paste Questions instead.");
    }

    private String readBoundedUtf8(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(Math.min(65_536, MAX_BODY_BYTES));
        byte[] buf = new byte[16_384];
        int total = 0;
        int read;
        while ((read = in.read(buf)) != -1) {
            total += read;
            if (total > MAX_BODY_BYTES) {
                throw new FormUnreadableException(
                        "This Google Form page is too large to parse safely. Use Paste Questions instead.");
            }
            bos.write(buf, 0, read);
        }
        return bos.toString(StandardCharsets.UTF_8);
    }

    /** Parses FB_PUBLIC_LOAD_DATA_ JSON array directly from HTML (unit-testable without network). */
    public ParsedPublicForm parseHtml(String html) {
        if (html == null || html.isBlank()) {
            throw new FormUnreadableException(
                    "No form data found. Use Paste Questions instead.");
        }
        String jsonArray = extractLoadDataJson(html);
        if (jsonArray == null) {
            throw new FormUnreadableException(
                    "This Google Form appears to be private or login-protected. Use Paste Questions instead.");
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(jsonArray);
        } catch (Exception ex) {
            throw new FormUnreadableException(
                    "Could not parse this Google Form structure. Use Paste Questions instead.");
        }

        if (root == null || !root.isArray() || root.size() < 2) {
            throw new FormUnreadableException(
                    "This Google Form has an unsupported structure. Use Paste Questions instead.");
        }

        JsonNode formMeta = root.get(1);
        if (formMeta == null || !formMeta.isArray()) {
            throw new FormUnreadableException(
                    "Could not locate questions in this Google Form. Use Paste Questions instead.");
        }

        String title = "";
        if (formMeta.size() > 8 && formMeta.get(8) != null && formMeta.get(8).isTextual()) {
            title = formMeta.get(8).asText().trim();
        } else if (root.size() > 3 && root.get(3) != null && root.get(3).isTextual()) {
            title = root.get(3).asText().trim();
        }

        JsonNode items = formMeta.size() > 1 ? formMeta.get(1) : null;
        if (items == null || !items.isArray() || items.isEmpty()) {
            throw new FormUnreadableException(
                    "No readable questions were found in this Google Form. Use Paste Questions instead.");
        }

        List<ParsedField> fields = new ArrayList<>();
        for (JsonNode item : items) {
            if (item == null || !item.isArray() || item.size() < 4) continue;
            String label = item.get(1) != null && item.get(1).isTextual() ? item.get(1).asText().trim() : "";
            int rawType = item.get(3) != null && item.get(3).isInt() ? item.get(3).asInt() : -1;
            String typeName = mapFieldType(rawType);
            if (typeName == null || label.isEmpty()) {
                continue; // skip section headers, images, page breaks
            }

            String entryKey = null;
            boolean required = false;
            List<String> options = new ArrayList<>();

            if (item.size() > 4 && item.get(4) != null && item.get(4).isArray() && !item.get(4).isEmpty()) {
                JsonNode meta = item.get(4).get(0);
                if (meta != null && meta.isArray()) {
                    if (meta.size() > 0 && meta.get(0) != null && meta.get(0).canConvertToLong()) {
                        entryKey = "entry." + meta.get(0).asLong();
                    }
                    if (meta.size() > 2 && meta.get(2) != null && meta.get(2).isInt()) {
                        required = meta.get(2).asInt() == 1;
                    }
                    if (meta.size() > 1 && meta.get(1) != null && meta.get(1).isArray()) {
                        for (JsonNode opt : meta.get(1)) {
                            if (opt != null && opt.isArray() && !opt.isEmpty()
                                    && opt.get(0) != null && opt.get(0).isTextual()) {
                                String optText = opt.get(0).asText().trim();
                                if (!optText.isEmpty()) options.add(optText);
                            }
                        }
                    }
                }
            }

            fields.add(new ParsedField(
                    entryKey != null ? entryKey : "q-" + (fields.size() + 1),
                    label,
                    typeName,
                    required,
                    options,
                    entryKey,
                    "CHECKBOX".equals(typeName)
            ));
        }

        if (fields.isEmpty()) {
            throw new FormUnreadableException(
                    "No answerable questions were found in this Google Form. Use Paste Questions instead.");
        }
        return new ParsedPublicForm(title, fields);
    }

    /** Balanced-bracket JSON array scanner — O(n), safe against ReDoS and trailing scripts. */
    private String extractLoadDataJson(String html) {
        int markerIdx = html.indexOf(LOAD_DATA_MARKER);
        if (markerIdx < 0) return null;

        int eqIdx = html.indexOf('=', markerIdx + LOAD_DATA_MARKER.length());
        if (eqIdx < 0) return null;

        int start = html.indexOf('[', eqIdx + 1);
        if (start < 0) return null;

        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < html.length(); i++) {
            char c = html.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
                if (depth == 0) {
                    return html.substring(start, i + 1);
                }
            }
        }
        return null;
    }

    private String mapFieldType(int rawType) {
        return switch (rawType) {
            case 0 -> "SHORT_TEXT";
            case 1 -> "PARAGRAPH";
            case 2 -> "MULTIPLE_CHOICE";
            case 3 -> "DROPDOWN";
            case 4 -> "CHECKBOX";
            case 5 -> "LINEAR_SCALE";
            case 9 -> "DATE";
            case 10 -> "TIME";
            default -> null; // skip section headers (8), images (6), videos (11), etc.
        };
    }

    public record ParsedField(
            String id,
            String label,
            String type,
            boolean required,
            List<String> options,
            String entryKey,
            boolean isCheckbox
    ) {
    }

    public record ParsedPublicForm(String title, List<ParsedField> fields) {
    }

    public static class FormUnreadableException extends RuntimeException {
        public FormUnreadableException(String message) {
            super(message);
        }
    }

    public static class FormFetchException extends RuntimeException {
        private final int statusCode;

        public FormFetchException(int statusCode, String message) {
            super(message);
            this.statusCode = statusCode;
        }

        public int statusCode() {
            return statusCode;
        }
    }
}
