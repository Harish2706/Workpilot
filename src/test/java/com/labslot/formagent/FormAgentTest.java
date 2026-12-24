package com.labslot.formagent;

import java.util.Map;

import com.labslot.formagent.FormAgentDtos.FactMatch;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FormAgentTest {

    private final FormFactExtractor extractor = new FormFactExtractor();

    private static final String SAMPLE_RESUME = """
            Harish Kumar
            Email: harish.kumar@college.edu
            Phone: +91 98765 43210
            Roll No: 22CS1045
            GitHub: https://github.com/harish2706
            LinkedIn: https://linkedin.com/in/harish-kumar
            Degree: B.Tech Computer Science and Engineering
            Anna University College of Engineering
            Graduation Year: 2026
            CGPA: 8.92 / 10
            Address: 14 Gandhi Nagar, Chennai, Tamil Nadu
            Technical Skills: Java, Spring Boot, React, TypeScript, PostgreSQL
            """;

    @Test
    void extractsAllTwelveStructuredFactsWithConfidenceAndSnippets() {
        Map<String, FactMatch> facts = extractor.extractFacts(SAMPLE_RESUME);

        assertEquals("Harish Kumar", facts.get("fullName").value());
        assertEquals("harish.kumar@college.edu", facts.get("email").value());
        assertEquals(FormFactExtractor.EXACT, facts.get("email").confidence());
        assertEquals("+91 98765 43210", facts.get("phone").value());
        assertEquals("22CS1045", facts.get("rollNo").value());
        assertEquals("https://github.com/harish2706", facts.get("github").value());
        assertEquals("https://linkedin.com/in/harish-kumar", facts.get("linkedin").value());
        assertTrue(facts.get("degree").value().contains("B.Tech"));
        assertEquals(FormFactExtractor.SUGGESTED, facts.get("degree").confidence());
        assertTrue(facts.get("college").value().contains("University"));
        assertEquals("2026", facts.get("gradYear").value());
        assertEquals(FormFactExtractor.EXACT, facts.get("gradYear").confidence());
        assertEquals("8.92", facts.get("cgpa").value());
        assertTrue(facts.get("address").value().contains("Chennai"));
        assertTrue(facts.get("skills").value().contains("Spring Boot"));

        for (FactMatch match : facts.values()) {
            assertFalse(match.sourceSnippet().isBlank(), "Every extracted fact should include a source snippet");
        }
    }

    @Test
    void matchesAliasesAndDatePartsAndReturnsMissingForUnknownQuestions() {
        Map<String, FactMatch> facts = extractor.extractFacts(SAMPLE_RESUME);

        assertEquals("harish.kumar@college.edu",
                extractor.matchQuestion("Official Mail ID", null, facts).value());
        assertEquals("22CS1045",
                extractor.matchQuestion("USN / Register Number", null, facts).value());
        assertEquals("8.92",
                extractor.matchQuestion("Current GPA", null, facts).value());
        assertEquals("2026",
                extractor.matchQuestion("Graduation Date", "year", facts).value());

        FactMatch monthPart = extractor.matchQuestion("Graduation Date", "month", facts);
        assertEquals(FormFactExtractor.MISSING, monthPart.confidence());
        assertEquals("", monthPart.value());

        FactMatch unrelated = extractor.matchQuestion("Why do you want to join our team?", null, facts);
        assertEquals(FormFactExtractor.MISSING, unrelated.confidence());
        assertEquals("", unrelated.value());
    }

    @Test
    void handlesEmptyTextAndLabeledName() {
        assertTrue(extractor.extractFacts("   ").isEmpty());

        String text = "Candidate Name: Priya Nair\nSkills\nPython, SQL, FastAPI\nClass of 2027";
        Map<String, FactMatch> facts = extractor.extractFacts(text);
        assertEquals("Priya Nair", facts.get("fullName").value());
        assertEquals(FormFactExtractor.EXACT, facts.get("fullName").confidence());
        assertEquals("Python, SQL, FastAPI", facts.get("skills").value());
        assertEquals(FormFactExtractor.SUGGESTED, facts.get("skills").confidence());
        assertEquals("2027", facts.get("gradYear").value());
    }
}
