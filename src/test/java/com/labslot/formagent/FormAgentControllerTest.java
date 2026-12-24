package com.labslot.formagent;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.labslot.common.BadRequestException;
import com.labslot.common.CorsConfig;
import com.labslot.common.GlobalExceptionHandler;
import com.labslot.formagent.FormAgentDtos.ExtractResponse;
import com.labslot.formagent.FormAgentDtos.FactMatch;
import com.labslot.formagent.FormAgentDtos.MatchResponse;
import com.labslot.formagent.FormAgentDtos.SuggestionItem;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(FormAgentController.class)
@Import({CorsConfig.class, GlobalExceptionHandler.class})
class FormAgentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private FormAgentService service;

    @Test
    void extractReturnsFactsWithWorkspaceHeader() throws Exception {
        UUID ws = UUID.randomUUID();
        when(service.extract(eq(ws), eq(List.of(1L)), any())).thenReturn(new ExtractResponse(
                Map.of("email", new FactMatch("alice@college.edu", "EXACT", "Email: alice@college.edu")),
                24,
                List.of("resume.pdf")
        ));

        mockMvc.perform(post("/api/form-agent/extract")
                        .header("X-Workspace-Id", ws.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fileIds\":[1]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.facts.email.value").value("alice@college.edu"))
                .andExpect(jsonPath("$.facts.email.confidence").value("EXACT"))
                .andExpect(jsonPath("$.filesProcessed[0]").value("resume.pdf"));
    }

    @Test
    void matchReturnsSuggestionsAndValidatesEmptyRequest() throws Exception {
        UUID ws = UUID.randomUUID();
        when(service.match(eq(ws), any())).thenReturn(new MatchResponse(
                List.of(new SuggestionItem(
                        "q-1", "Email", "entry.100", "alice@college.edu",
                        "EXACT", "Email: alice@college.edu", false, null
                )),
                false,
                "Rules-first extraction"
        ));

        mockMvc.perform(post("/api/form-agent/match")
                        .header("X-Workspace-Id", ws.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fileIds": [1],
                                  "questions": [{"id": "q-1", "label": "Email", "entryKey": "entry.100", "isCheckbox": false}],
                                  "useAiHook": false
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestions[0].value").value("alice@college.edu"))
                .andExpect(jsonPath("$.aiHookInvoked").value(false));

        when(service.extract(eq(ws), eq(List.of()), any()))
                .thenThrow(new BadRequestException("Upload at least one source document or paste source text."));

        mockMvc.perform(post("/api/form-agent/extract")
                        .header("X-Workspace-Id", ws.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fileIds\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void extractAcceptsPastedSourceTextWithoutFiles() throws Exception {
        UUID ws = UUID.randomUUID();
        when(service.extract(eq(ws), any(), eq("Email: bob@college.edu"))).thenReturn(new ExtractResponse(
                Map.of("email", new FactMatch("bob@college.edu", "EXACT", "Email: bob@college.edu")),
                22,
                List.of("Pasted text")
        ));

        mockMvc.perform(post("/api/form-agent/extract")
                        .header("X-Workspace-Id", ws.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceText\":\"Email: bob@college.edu\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.facts.email.value").value("bob@college.edu"))
                .andExpect(jsonPath("$.filesProcessed[0]").value("Pasted text"));
    }

    @Test
    void missingWorkspaceHeaderReturns400() throws Exception {
        mockMvc.perform(post("/api/form-agent/extract")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fileIds\":[1]}"))
                .andExpect(status().isBadRequest());
    }
}
