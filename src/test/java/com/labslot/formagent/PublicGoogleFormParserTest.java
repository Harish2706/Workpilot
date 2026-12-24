package com.labslot.formagent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.labslot.common.BadRequestException;
import com.labslot.formagent.PublicGoogleFormParser.FormUnreadableException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PublicGoogleFormParserTest {

    private final PublicGoogleFormParser parser = new PublicGoogleFormParser(new ObjectMapper());

    @Test
    void acceptsValidHttpsDocsGoogleFormUrlsAndStripsQueryParams() {
        assertThat(parser.validateAndNormalizeUrl(
                "https://docs.google.com/forms/d/e/1FAIpQLScExample12345/viewform?usp=sf_link#top"))
                .isEqualTo("https://docs.google.com/forms/d/e/1FAIpQLScExample12345/viewform");

        assertThat(parser.validateAndNormalizeUrl(
                "https://docs.google.com/forms/d/1AbCdEfGhIjKlMnOpQrStUv/viewform"))
                .isEqualTo("https://docs.google.com/forms/d/1AbCdEfGhIjKlMnOpQrStUv/viewform");
    }

    @Test
    void rejectsSsrfNonGoogleHttpLocalhostPrivateIpsAndBadPaths() {
        String[] badUrls = {
                "",
                "http://docs.google.com/forms/d/e/1FAIpQLScExample12345/viewform",
                "https://evil-docs.google.com/forms/d/e/1FAIpQLScExample12345/viewform",
                "https://docs.google.com.evil.com/forms/d/e/1FAIpQLScExample12345/viewform",
                "https://127.0.0.1/forms/d/e/1FAIpQLScExample12345/viewform",
                "https://localhost/forms/d/e/1FAIpQLScExample12345/viewform",
                "https://169.254.169.254/latest/meta-data/",
                "https://user:pass@docs.google.com/forms/d/e/1FAIpQLScExample12345/viewform",
                "https://docs.google.com:8443/forms/d/e/1FAIpQLScExample12345/viewform",
                "https://docs.google.com/forms/d/e/1FAIpQLScExample12345/edit",
                "https://docs.google.com/spreadsheets/d/12345/edit",
                "not-a-url"
        };
        for (String bad : badUrls) {
            assertThatThrownBy(() -> parser.validateAndNormalizeUrl(bad))
                    .as("Should reject %s", bad)
                    .isInstanceOf(BadRequestException.class);
        }
    }

    @Test
    void parsesSampleFbPublicLoadDataHtmlFixture() {
        String html = """
                <html><body><script>
                var FB_PUBLIC_LOAD_DATA_ = [null,["Form description",[
                  [10,"Full Name",null,0,[[111111,null,1]]],
                  [20,"About Yourself",null,1,[[222222,null,0]]],
                  [30,"Department",null,2,[[333333,[["CSE",null,null,null,0],["ECE",null,null,null,0]],1]]],
                  [40,"Skills",null,4,[[444444,[["Java",null,null,null,0],["React",null,null,null,0]],0]]],
                  [50,"Section Break",null,8,null]
                ],null,null,null,null,null,null,"Internship Application"],null,"Internship Application"];
                </script></body></html>
                """;

        var parsed = parser.parseHtml(html);
        assertThat(parsed.title()).isEqualTo("Internship Application");
        assertThat(parsed.fields()).hasSize(4);

        var f0 = parsed.fields().get(0);
        assertThat(f0.label()).isEqualTo("Full Name");
        assertThat(f0.type()).isEqualTo("SHORT_TEXT");
        assertThat(f0.required()).isTrue();
        assertThat(f0.entryKey()).isEqualTo("entry.111111");

        var f2 = parsed.fields().get(2);
        assertThat(f2.type()).isEqualTo("MULTIPLE_CHOICE");
        assertThat(f2.options()).containsExactly("CSE", "ECE");

        var f3 = parsed.fields().get(3);
        assertThat(f3.type()).isEqualTo("CHECKBOX");
        assertThat(f3.isCheckbox()).isTrue();
        assertThat(f3.options()).containsExactly("Java", "React");
    }

    @Test
    void throwsFriendlyUnreadableWhenLoadDataMissing() {
        assertThatThrownBy(() -> parser.parseHtml("<html><body>Sign in to continue</body></html>"))
                .isInstanceOf(FormUnreadableException.class)
                .hasMessageContaining("Paste Questions");
    }

    @Test
    void parsesRealWorldCollegeSelectionFormFixture() {
        String html = """
                <script type="text/javascript">
                var FB_PUBLIC_LOAD_DATA_ = [null,["",[
                  [1,"NAME",null,0,[[1742813838,null,0]]],
                  [2,"REG NO",null,0,[[736230791,null,0]]],
                  [3,"MOBILE NUMBER",null,0,[[2016403889,null,0]]],
                  [4,"MAIL ID",null,0,[[1904798653,null,0]]],
                  [5,"GENDER",null,2,[[1385232946,[["Male",null,null,null,0],["Female",null,null,null,0]],0]]],
                  [6,"RESIDENTIAL STATUS",null,2,[[2007078660,[["Day scholar",null,null,null,0],["Hosteller",null,null,null,0]],0]]],
                  [7,"TRASPORTATION",null,2,[[810113596,[["Own Vehicle",null,null,null,0],["college transport",null,null,null,0]],0]]]
                ],null,null,null,null,null,null,"Pioneer wincon Energy systems Selection Process"],null,"Pioneer wincon Energy systems"];
                </script>
                """;

        var parsed = parser.parseHtml(html);
        assertThat(parsed.title()).isEqualTo("Pioneer wincon Energy systems Selection Process");
        assertThat(parsed.fields()).hasSize(7);
        assertThat(parsed.fields()).extracting(PublicGoogleFormParser.ParsedField::label)
                .containsExactly("NAME", "REG NO", "MOBILE NUMBER", "MAIL ID", "GENDER", "RESIDENTIAL STATUS", "TRASPORTATION");
        assertThat(parsed.fields().get(4).options()).containsExactly("Male", "Female");
        assertThat(parsed.fields().get(6).entryKey()).isEqualTo("entry.810113596");
    }
}
