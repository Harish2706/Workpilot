package com.labslot.feedback;

import java.time.Instant;
import java.util.List;

import com.labslot.common.CorsConfig;
import com.labslot.common.GlobalExceptionHandler;
import com.labslot.feedback.FeedbackDtos.FeedbackItemResponse;
import com.labslot.feedback.FeedbackDtos.SubmitFeedbackResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(FeedbackController.class)
@Import({CorsConfig.class, GlobalExceptionHandler.class})
class FeedbackControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private FeedbackService feedbackService;

    @Test
    void postReturns201ReceivedWithoutEchoingComment() throws Exception {
        when(feedbackService.submit(any(), any())).thenReturn(new SubmitFeedbackResponse("received"));

        mockMvc.perform(post("/api/feedback")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"message\":\"Love the Apple Music dark mode!\",\"website\":\"\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("received"))
                .andExpect(jsonPath("$.id").doesNotExist())
                .andExpect(jsonPath("$.message").doesNotExist());
    }

    @Test
    void getReturns404WhenDisabled403WhenWrongKeyAnd200WhenOwnerKeyMatches() throws Exception {
        when(feedbackService.isAdminEndpointEnabled()).thenReturn(false);
        mockMvc.perform(get("/api/feedback"))
                .andExpect(status().isNotFound());

        when(feedbackService.isAdminEndpointEnabled()).thenReturn(true);
        when(feedbackService.isAdminKeyValid("bad")).thenReturn(false);
        mockMvc.perform(get("/api/feedback").header("X-Admin-Key", "bad"))
                .andExpect(status().isForbidden());

        when(feedbackService.isAdminKeyValid("owner-key")).thenReturn(true);
        when(feedbackService.listRecent()).thenReturn(List.of(
                new FeedbackItemResponse(1L, 5, "Awesome!", "/", Instant.now())
        ));
        mockMvc.perform(get("/api/feedback").header("X-Admin-Key", "owner-key"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].message").value("Awesome!"));
    }
}
