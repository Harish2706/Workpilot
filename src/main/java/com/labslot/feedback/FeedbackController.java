package com.labslot.feedback;

import java.util.List;

import com.labslot.feedback.FeedbackDtos.FeedbackItemResponse;
import com.labslot.feedback.FeedbackDtos.SubmitFeedbackRequest;
import com.labslot.feedback.FeedbackDtos.SubmitFeedbackResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/feedback")
public class FeedbackController {

    private final FeedbackService feedbackService;

    public FeedbackController(FeedbackService feedbackService) {
        this.feedbackService = feedbackService;
    }

    @PostMapping
    public ResponseEntity<SubmitFeedbackResponse> submit(
            @RequestBody SubmitFeedbackRequest request,
            HttpServletRequest servletRequest
    ) {
        String ip = extractClientIp(servletRequest);
        return ResponseEntity.status(HttpStatus.CREATED).body(feedbackService.submit(request, ip));
    }

    /** Owner-only read endpoint: 404 when APP_ADMIN_KEY is unset, 403 when X-Admin-Key does not match. */
    @GetMapping
    public ResponseEntity<List<FeedbackItemResponse>> list(
            @RequestHeader(value = "X-Admin-Key", required = false) String adminKeyHeader
    ) {
        if (!feedbackService.isAdminEndpointEnabled()) {
            return ResponseEntity.notFound().build();
        }
        if (!feedbackService.isAdminKeyValid(adminKeyHeader)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return ResponseEntity.ok(feedbackService.listRecent());
    }

    private String extractClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
