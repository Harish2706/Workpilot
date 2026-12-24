package com.labslot.formagent;

import java.util.List;

import com.labslot.common.CorsConfig;
import com.labslot.common.GlobalExceptionHandler;
import com.labslot.common.RequestRateLimiter;
import com.labslot.formagent.PublicGoogleFormParser.FormUnreadableException;
import com.labslot.formagent.PublicGoogleFormParser.ParsedField;
import com.labslot.formagent.PublicGoogleFormParser.ParsedPublicForm;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PublicFormController.class)
@Import({CorsConfig.class, GlobalExceptionHandler.class})
class PublicFormControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PublicGoogleFormParser parser;

    @MockitoBean
    private RequestRateLimiter rateLimiter;

    @Test
    void returnsParsedFieldsAnd422OnPrivateForm() throws Exception {
        doNothing().when(rateLimiter).checkKey(anyString(), anyInt(), anyString());

        when(parser.fetchAndParse("https://docs.google.com/forms/d/e/1FAIpQLScExample12345/viewform"))
                .thenReturn(new ParsedPublicForm(
                        "Lab Signup",
                        List.of(new ParsedField("entry.1", "Full Name", "SHORT_TEXT", true, List.of(), "entry.1", false))
                ));

        mockMvc.perform(post("/api/forms/parse-public")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://docs.google.com/forms/d/e/1FAIpQLScExample12345/viewform\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Lab Signup"))
                .andExpect(jsonPath("$.fields[0].label").value("Full Name"));

        when(parser.fetchAndParse("https://docs.google.com/forms/d/e/1FAIpQLScPrivateForm/viewform"))
                .thenThrow(new FormUnreadableException("This form is private. Use Paste Questions instead."));

        mockMvc.perform(post("/api/forms/parse-public")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://docs.google.com/forms/d/e/1FAIpQLScPrivateForm/viewform\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value("This form is private. Use Paste Questions instead."));
    }
}
