package com.labslot.formagent;

import com.labslot.common.ApiErrorResponse;
import com.labslot.common.RequestRateLimiter;
import com.labslot.formagent.PublicGoogleFormParser.FormFetchException;
import com.labslot.formagent.PublicGoogleFormParser.FormUnreadableException;
import com.labslot.formagent.PublicGoogleFormParser.ParsedPublicForm;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
@RequestMapping("/api/forms")
public class PublicFormController {

    private static final int MAX_PARSE_PER_MINUTE = 12;

    private final PublicGoogleFormParser parser;
    private final RequestRateLimiter rateLimiter;

    public PublicFormController(PublicGoogleFormParser parser, RequestRateLimiter rateLimiter) {
        this.parser = parser;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/parse-public")
    public ResponseEntity<?> parsePublic(
            @Valid @RequestBody ParsePublicRequest request,
            HttpServletRequest servletRequest
    ) {
        String ip = extractClientIp(servletRequest);
        rateLimiter.checkKey("parse-form:" + ip, MAX_PARSE_PER_MINUTE,
                "Too many form link lookups. Please wait a minute and try again.");
        try {
            ParsedPublicForm parsed = parser.fetchAndParse(request.url());
            return ResponseEntity.ok(parsed);
        } catch (FormUnreadableException ex) {
            ApiErrorResponse error = new ApiErrorResponse(
                    Instant.now(),
                    HttpStatus.UNPROCESSABLE_ENTITY.value(),
                    HttpStatus.UNPROCESSABLE_ENTITY.getReasonPhrase(),
                    ex.getMessage()
            );
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(error);
        } catch (FormFetchException ex) {
            HttpStatus status = ex.statusCode() == 504 ? HttpStatus.GATEWAY_TIMEOUT : HttpStatus.BAD_GATEWAY;
            ApiErrorResponse error = new ApiErrorResponse(
                    Instant.now(),
                    status.value(),
                    status.getReasonPhrase(),
                    ex.getMessage()
            );
            return ResponseEntity.status(status).body(error);
        }
    }

    private String extractClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        String addr = request.getRemoteAddr();
        return (addr == null || addr.isBlank()) ? "unknown" : addr;
    }

    public record ParsePublicRequest(@NotBlank(message = "Google Form URL is required") String url) {
    }
}
