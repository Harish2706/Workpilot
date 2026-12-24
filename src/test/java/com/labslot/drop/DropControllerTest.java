package com.labslot.drop;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.labslot.common.CorsConfig;
import com.labslot.common.GlobalExceptionHandler;
import com.labslot.common.ResourceNotFoundException;
import com.labslot.common.TooManyRequestsException;
import com.labslot.drop.DropDtos.CreateDropResponse;
import com.labslot.drop.DropDtos.DownloadedDrop;
import com.labslot.drop.DropDtos.RetrieveDropResponse;
import com.labslot.file.FileResponse;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(DropController.class)
@Import({CorsConfig.class, GlobalExceptionHandler.class})
class DropControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DropService dropService;

    @Test
    void createAndDownloadHeadersAndPromote() throws Exception {
        Instant now = Instant.now();
        when(dropService.createDrop(any(), any())).thenReturn(new CreateDropResponse(
                "WP-7K4M-9X",
                "/?tab=drop&code=WP-7K4M-9X",
                "notes",
                "notes.md",
                "md",
                "TEXT",
                "text/markdown",
                12,
                "a".repeat(64),
                false,
                false,
                null,
                now.plusSeconds(3600),
                now
        ));

        mockMvc.perform(post("/api/drops")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"hello world!\",\"title\":\"notes\",\"format\":\"md\",\"ttl\":\"1h\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("WP-7K4M-9X"))
                .andExpect(jsonPath("$.filename").value("notes.md"));

        when(dropService.download(eq("WP-7K4M-9X"), any(), any(), any())).thenReturn(new DownloadedDrop(
                "hello world!".getBytes(StandardCharsets.UTF_8),
                "notes.md",
                "text/markdown",
                "b".repeat(64)
        ));

        mockMvc.perform(post("/api/drops/download")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"WP-7K4M-9X\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("attachment")))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("notes.md")))
                .andExpect(header().string("X-Content-SHA256", "b".repeat(64)))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().string("hello world!"));

        when(dropService.retrieve(eq("WP-7K4M-9X"), any(), any())).thenReturn(new RetrieveDropResponse(
                "WP-7K4M-9X", "notes", "notes.md", "md", "TEXT", "text/markdown", "hello world!",
                12, "b".repeat(64), false, false, null, now.plusSeconds(3600), "tok1"
        ));
        mockMvc.perform(post("/api/drops/retrieve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"WP-7K4M-9X\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("hello world!"))
                .andExpect(jsonPath("$.actionToken").value("tok1"));

        UUID ws = UUID.randomUUID();
        when(dropService.promoteToWorkspace(eq(ws), eq("WP-7K4M-9X"), any(), eq("tok1"), any()))
                .thenReturn(new FileResponse(99L, "notes.md", "text/markdown", "md", 12, "READY", JsonNodeFactory.instance.objectNode(), now.plusSeconds(3600), now));

        mockMvc.perform(post("/api/drops/promote")
                        .header("X-Workspace-Id", ws.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"WP-7K4M-9X\",\"actionToken\":\"tok1\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(99))
                .andExpect(jsonPath("$.originalName").value("notes.md"));
        when(dropService.createFileDrop(any(), any(), any(), any(), any())).thenReturn(new CreateDropResponse(
                "WP-FILE-22",
                "/?tab=drop&code=WP-FILE-22",
                "handout.pdf",
                "handout.pdf",
                "pdf",
                "FILE",
                "application/pdf",
                128,
                "c".repeat(64),
                false,
                true,
                1,
                now.plusSeconds(3600),
                now
        ));

        mockMvc.perform(multipart("/api/drops/file")
                        .file("file", "%PDF-1.4 sample".getBytes(StandardCharsets.UTF_8))
                        .param("ttl", "burn"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("WP-FILE-22"))
                .andExpect(jsonPath("$.dropKind").value("FILE"))
                .andExpect(jsonPath("$.burnAfterRead").value(true));
    }

    @Test
    void returns404ForMissingCodeAnd429WhenRateLimited() throws Exception {
        when(dropService.getMeta(eq("WP-BAD1-00"), any()))
                .thenThrow(new ResourceNotFoundException("Quick Drop not found or expired"));
        mockMvc.perform(get("/api/drops/WP-BAD1-00"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Quick Drop not found or expired"));

        when(dropService.getMeta(eq("WP-SPAM-99"), any()))
                .thenThrow(new TooManyRequestsException("Too many Quick Drop requests."));
        mockMvc.perform(get("/api/drops/WP-SPAM-99"))
                .andExpect(status().isTooManyRequests());
    }
}
