package com.labslot.tool.impl.pdf;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.labslot.common.BadRequestException;

/**
 * Resolves 1-indexed numeric and symbolic PDF page expressions at execution time
 * against the actual loaded document's page count.
 *
 * Supported tokens (comma-separated):
 *  - "all"
 *  - "first" / "1"
 *  - "last" (final page)
 *  - "last-1", "last-2" (single offset from end)
 *  - "last:2" (final 2 pages)
 *  - "first:2" (first 2 pages)
 *  - "2-4", "2-last", "first-3"
 *  - "1,3,5-7,last"
 */
public final class PageRangeResolver {

    private static final Pattern LAST_COUNT = Pattern.compile("^last\\s*:\\s*(\\d+)$");
    private static final Pattern FIRST_COUNT = Pattern.compile("^first\\s*:\\s*(\\d+)$");
    private static final Pattern LAST_OFFSET = Pattern.compile("^last\\s*-\\s*(\\d+)$");

    private PageRangeResolver() {
    }

    public static Set<Integer> resolve(String rawSpec, int totalPages) {
        if (totalPages < 1) {
            throw new BadRequestException("PDF has no pages");
        }
        Set<Integer> result = new LinkedHashSet<>();
        if (rawSpec == null || rawSpec.isBlank()) {
            return result;
        }
        String spec = rawSpec.trim().toLowerCase(Locale.ROOT)
                .replaceAll("\\band\\b", ",")
                .replaceAll("\\s+", "");

        if ("all".equals(spec) || "*".equals(spec)) {
            for (int p = 1; p <= totalPages; p++) {
                result.add(p);
            }
            return result;
        }

        for (String token : spec.split(",")) {
            if (token.isEmpty()) continue;

            Matcher lastCount = LAST_COUNT.matcher(token);
            if (lastCount.matches()) {
                int count = Integer.parseInt(lastCount.group(1));
                if (count < 1 || count > totalPages) {
                    throw new BadRequestException(
                            "Cannot select last " + count + " pages of a " + totalPages + "-page PDF");
                }
                for (int p = totalPages - count + 1; p <= totalPages; p++) {
                    result.add(p);
                }
                continue;
            }

            Matcher firstCount = FIRST_COUNT.matcher(token);
            if (firstCount.matches()) {
                int count = Integer.parseInt(firstCount.group(1));
                if (count < 1 || count > totalPages) {
                    throw new BadRequestException(
                            "Cannot select first " + count + " pages of a " + totalPages + "-page PDF");
                }
                for (int p = 1; p <= count; p++) {
                    result.add(p);
                }
                continue;
            }

            Matcher lastOffset = LAST_OFFSET.matcher(token);
            if (lastOffset.matches()) {
                int offset = Integer.parseInt(lastOffset.group(1));
                int resolved = totalPages - offset;
                if (resolved < 1 || resolved > totalPages) {
                    throw new BadRequestException(
                            "Page expression '" + token + "' is out of range for a " + totalPages + "-page PDF");
                }
                result.add(resolved);
                continue;
            }

            if (token.contains("-")) {
                String[] parts = token.split("-", 2);
                int start = resolveSingle(parts[0], totalPages);
                int end = resolveSingle(parts[1], totalPages);
                if (start < 1 || end > totalPages || start > end) {
                    throw new BadRequestException(
                            "Invalid page range '" + token + "' for " + totalPages + "-page PDF");
                }
                for (int p = start; p <= end; p++) {
                    result.add(p);
                }
                continue;
            }

            int single = resolveSingle(token, totalPages);
            if (single < 1 || single > totalPages) {
                throw new BadRequestException(
                        "Page " + single + " is out of range (1–" + totalPages + ")");
            }
            result.add(single);
        }

        return result;
    }

    public static int resolveSingle(String token, int totalPages) {
        if (token == null || token.isBlank()) {
            throw new BadRequestException("Empty page token");
        }
        String clean = token.trim().toLowerCase(Locale.ROOT);
        if ("last".equals(clean) || "end".equals(clean)) {
            return totalPages;
        }
        if ("first".equals(clean) || "start".equals(clean)) {
            return 1;
        }
        if ("secondlast".equals(clean) || "penultimate".equals(clean)) {
            if (totalPages < 2) {
                throw new BadRequestException("PDF only has 1 page — cannot resolve 'second last'");
            }
            return totalPages - 1;
        }
        Matcher offset = LAST_OFFSET.matcher(clean);
        if (offset.matches()) {
            int val = totalPages - Integer.parseInt(offset.group(1));
            if (val < 1 || val > totalPages) {
                throw new BadRequestException("Page '" + token + "' is out of range (1–" + totalPages + ")");
            }
            return val;
        }
        try {
            return Integer.parseInt(clean);
        } catch (NumberFormatException ex) {
            throw new BadRequestException(
                    "Unrecognized page reference '" + token + "'. Use numbers (e.g. 2, 2-4), 'first', or 'last'.");
        }
    }

    public static int resolveInsertAfter(String rawAfterPage, int baseTotalPages) {
        if (rawAfterPage == null || rawAfterPage.isBlank()) {
            return baseTotalPages;
        }
        String clean = rawAfterPage.trim().toLowerCase(Locale.ROOT);
        if ("last".equals(clean) || "end".equals(clean) || "after_last".equals(clean)) {
            return baseTotalPages;
        }
        if ("before_first".equals(clean) || "0".equals(clean)) {
            return 0;
        }
        if ("first".equals(clean)) {
            return Math.min(1, baseTotalPages);
        }
        int page = resolveSingle(clean, baseTotalPages);
        return Math.max(0, Math.min(baseTotalPages, page));
    }

    public static List<Integer> sortedAsc(Set<Integer> pages) {
        return pages.stream().sorted().toList();
    }
}
