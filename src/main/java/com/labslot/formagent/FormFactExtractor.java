package com.labslot.formagent;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.labslot.formagent.FormAgentDtos.FactMatch;
import org.springframework.stereotype.Component;

@Component
public class FormFactExtractor {

    public static final String EXACT = "EXACT";
    public static final String SUGGESTED = "SUGGESTED";
    public static final String MISSING = "MISSING";

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern PHONE_PATTERN =
            Pattern.compile("(?:\\+?\\d{1,3}[\\s-]?)?(?:\\(?\\d{3,5}\\)?[\\s-]?)?\\d{3,5}[\\s-]?\\d{4,5}");
    private static final Pattern GITHUB_PATTERN =
            Pattern.compile("(?:https?://)?(?:www\\.)?github\\.com/[A-Za-z0-9_-]+(?:/[A-Za-z0-9._-]+)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern LINKEDIN_PATTERN =
            Pattern.compile("(?:https?://)?(?:www\\.)?linkedin\\.com/in/[A-Za-z0-9._%-]+/?", Pattern.CASE_INSENSITIVE);
    private static final Pattern CGPA_PATTERN =
            Pattern.compile("(?:cgpa|gpa|sgpa)\\s*[:=-]?\\s*(\\d+(?:\\.\\d{1,2})?)(?:\\s*/\\s*(?:10|4)(?:\\.0)?)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern ROLL_PATTERN =
            Pattern.compile("(?:roll\\s*(?:no|number)?|reg(?:ister|istration)?\\s*(?:no|number)?|usn|student\\s*id|id\\s*no)\\s*[:=-]?\\s*([A-Z0-9][A-Z0-9\\-/]{4,20})", Pattern.CASE_INSENSITIVE);
    private static final Pattern DEGREE_PATTERN =
            Pattern.compile("\\b((?:B\\.?Tech|M\\.?Tech|B\\.?E\\.?|M\\.?E\\.?|B\\.?Sc|M\\.?Sc|BCA|MCA|BBA|MBA|B\\.?Com|Ph\\.?D|Bachelor(?:'s)?|Master(?:'s)?)[^\\n,;|]{0,45})", Pattern.CASE_INSENSITIVE);
    private static final Pattern COLLEGE_PATTERN =
            Pattern.compile("([A-Z][A-Za-z0-9&.,'()\\- ]{3,70}\\b(?:University|College|Institute of Technology|Institute|Academy|School of Engineering)\\b[^\\n,;|]{0,30})");
    private static final Pattern GRAD_YEAR_PATTERN =
            Pattern.compile("(?:graduation|batch|class of|pass(?:ing)?\\s*out|expected|year)\\s*[:=-]?\\s*(20\\d{2})|\\b(202[4-9]|203[0-5])\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern LABELED_NAME_PATTERN =
            Pattern.compile("(?:full\\s*name|candidate\\s*name|student\\s*name|name)\\s*[:=-]\\s*([A-Za-z][A-Za-z .'-]{2,55})", Pattern.CASE_INSENSITIVE);
    private static final Pattern LABELED_ADDRESS_PATTERN =
            Pattern.compile("(?:address|location|city|residence)\\s*[:=-]\\s*([^\\n]{6,120})", Pattern.CASE_INSENSITIVE);
    private static final Pattern LABELED_SKILLS_PATTERN =
            Pattern.compile("(?:technical\\s*skills|skills|technologies|stack)\\s*[:=-]\\s*([^\\n]{3,220})", Pattern.CASE_INSENSITIVE);

    public Map<String, FactMatch> extractFacts(String text) {
        Map<String, FactMatch> facts = new LinkedHashMap<>();
        if (text == null || text.isBlank()) {
            return facts;
        }
        String normalized = text.replace("\r\n", "\n");
        String[] lines = normalized.split("\n");

        putRegex(facts, "email", EMAIL_PATTERN, normalized, 0, EXACT);
        putPhone(facts, normalized);
        putRegex(facts, "github", GITHUB_PATTERN, normalized, 0, EXACT);
        putRegex(facts, "linkedin", LINKEDIN_PATTERN, normalized, 0, EXACT);
        putRegex(facts, "cgpa", CGPA_PATTERN, normalized, 1, EXACT);
        putRegex(facts, "rollNo", ROLL_PATTERN, normalized, 1, EXACT);
        putRegex(facts, "degree", DEGREE_PATTERN, normalized, 1, SUGGESTED);
        putRegex(facts, "college", COLLEGE_PATTERN, normalized, 1, SUGGESTED);
        putGradYear(facts, normalized);
        putName(facts, normalized, lines);
        putRegex(facts, "address", LABELED_ADDRESS_PATTERN, normalized, 1, SUGGESTED);
        putSkills(facts, normalized, lines);

        return facts;
    }

    public FactMatch matchQuestion(String label, String datePart, Map<String, FactMatch> facts) {
        if (label == null || label.isBlank()) {
            return missing();
        }
        String q = label.toLowerCase(Locale.ROOT);
        String key = resolveFieldKey(q);
        if (key == null) {
            return missing();
        }
        FactMatch found = facts.get(key);
        if (found == null || found.value() == null || found.value().isBlank()) {
            return missing();
        }
        if ("gradYear".equals(key) && datePart != null && !datePart.isBlank()) {
            if ("year".equalsIgnoreCase(datePart)) {
                return found;
            }
            return new FactMatch("", MISSING, "Only graduation year was found");
        }
        return found;
    }

    private String resolveFieldKey(String q) {
        if (containsAny(q, "email", "e-mail", "mail id", "gmail")) return "email";
        if (containsAny(q, "phone", "mobile", "contact", "whatsapp", "tel", "cell")) return "phone";
        if (containsAny(q, "github", "git hub", "repo")) return "github";
        if (containsAny(q, "linkedin", "linked in")) return "linkedin";
        if (containsAny(q, "roll", "register", "reg no", "reg.", "usn", "student id", "enrollment", "enrolment")) return "rollNo";
        if (containsAny(q, "cgpa", "gpa", "sgpa", "grade", "marks", "score")) return "cgpa";
        if (containsAny(q, "degree", "program", "branch", "course", "major", "qualification")) return "degree";
        if (containsAny(q, "college", "university", "institution", "institute", "school", "campus")) return "college";
        if (containsAny(q, "graduation", "grad year", "passing year", "batch", "year of pass", "expected year", "yop")) return "gradYear";
        if (containsAny(q, "skill", "tech stack", "technologies", "programming", "languages known", "tools")) return "skills";
        if (containsAny(q, "address", "residence", "hometown", "location", "city", "postal")) return "address";
        if (containsAny(q, "full name", "your name", "candidate name", "student name", "applicant name", "name")) return "fullName";
        return null;
    }

    private void putRegex(Map<String, FactMatch> out, String key, Pattern pattern, String text, int group, String confidence) {
        Matcher m = pattern.matcher(text);
        if (m.find()) {
            String value = (group > 0 ? m.group(group) : m.group()).trim();
            if (!value.isEmpty()) {
                out.put(key, new FactMatch(value, confidence, snippetAround(text, m.start(), m.end())));
            }
        }
    }

    private void putPhone(Map<String, FactMatch> out, String text) {
        Matcher m = PHONE_PATTERN.matcher(text);
        while (m.find()) {
            String raw = m.group().trim();
            String digits = raw.replaceAll("\\D", "");
            if (digits.length() >= 10 && digits.length() <= 13) {
                out.put("phone", new FactMatch(raw, EXACT, snippetAround(text, m.start(), m.end())));
                return;
            }
        }
    }

    private void putGradYear(Map<String, FactMatch> out, String text) {
        Matcher m = GRAD_YEAR_PATTERN.matcher(text);
        if (m.find()) {
            String yr = m.group(1) != null ? m.group(1) : m.group(2);
            String conf = m.group(1) != null ? EXACT : SUGGESTED;
            out.put("gradYear", new FactMatch(yr, conf, snippetAround(text, m.start(), m.end())));
        }
    }

    private void putName(Map<String, FactMatch> out, String text, String[] lines) {
        Matcher m = LABELED_NAME_PATTERN.matcher(text);
        if (m.find()) {
            String val = m.group(1).trim();
            if (val.length() >= 2) {
                out.put("fullName", new FactMatch(val, EXACT, snippetAround(text, m.start(), m.end())));
                return;
            }
        }
        // Resume heuristic: first non-empty line containing 2-4 title/upper-case name tokens
        for (int i = 0; i < Math.min(4, lines.length); i++) {
            String line = lines[i].trim();
            if (line.isEmpty() || line.contains("@") || line.matches(".*\\d{4,}.*")) continue;
            if (line.matches("[A-Za-z][A-Za-z .'-]{2,45}")) {
                String[] parts = line.split("\\s+");
                if (parts.length >= 1 && parts.length <= 4) {
                    out.put("fullName", new FactMatch(line, SUGGESTED, line));
                    return;
                }
            }
        }
    }

    private void putSkills(Map<String, FactMatch> out, String text, String[] lines) {
        Matcher m = LABELED_SKILLS_PATTERN.matcher(text);
        if (m.find()) {
            out.put("skills", new FactMatch(m.group(1).trim(), EXACT, snippetAround(text, m.start(), m.end())));
            return;
        }
        for (int i = 0; i < lines.length - 1; i++) {
            String header = lines[i].trim().toLowerCase(Locale.ROOT);
            if (header.equals("skills") || header.equals("technical skills") || header.equals("key skills")) {
                String next = lines[i + 1].trim();
                if (!next.isEmpty()) {
                    out.put("skills", new FactMatch(next, SUGGESTED, lines[i].trim() + " → " + next));
                    return;
                }
            }
        }
    }

    private String snippetAround(String text, int start, int end) {
        int s = Math.max(0, start - 20);
        int e = Math.min(text.length(), end + 20);
        return text.substring(s, e).replace('\n', ' ').replaceAll("\\s+", " ").trim();
    }

    private boolean containsAny(String q, String... terms) {
        return Arrays.stream(terms).anyMatch(q::contains);
    }

    private FactMatch missing() {
        return new FactMatch("", MISSING, "");
    }
}
