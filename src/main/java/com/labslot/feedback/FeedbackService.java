package com.labslot.feedback;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.List;

import com.labslot.common.BadRequestException;
import com.labslot.feedback.FeedbackDtos.FeedbackItemResponse;
import com.labslot.feedback.FeedbackDtos.SubmitFeedbackRequest;
import com.labslot.feedback.FeedbackDtos.SubmitFeedbackResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FeedbackService {

    public static final int MAX_MESSAGE_LENGTH = 1000;
    private static final int MAX_PAGE_URL_LENGTH = 255;

    private final FeedbackRepository repository;
    private final FeedbackRateLimiter rateLimiter;
    private final String adminKey;

    public FeedbackService(
            FeedbackRepository repository,
            FeedbackRateLimiter rateLimiter,
            @Value("${app.admin.key:}") String adminKey
    ) {
        this.repository = repository;
        this.rateLimiter = rateLimiter;
        this.adminKey = adminKey == null ? "" : adminKey.trim();
    }

    @Transactional
    public SubmitFeedbackResponse submit(SubmitFeedbackRequest request, String clientIp) {
        // Silent honeypot trap: pretend it succeeded without touching DB.
        if (request != null && request.website() != null && !request.website().isBlank()) {
            return new SubmitFeedbackResponse("received");
        }

        rateLimiter.checkAllowed(clientIp);

        if (request == null || request.message() == null || request.message().trim().isEmpty()) {
            throw new BadRequestException("Please enter a comment or suggestion before submitting.");
        }
        String cleanMessage = request.message().trim();
        if (cleanMessage.length() > MAX_MESSAGE_LENGTH) {
            throw new BadRequestException("Comment must be " + MAX_MESSAGE_LENGTH + " characters or fewer.");
        }

        Integer rating = request.rating();
        if (rating != null && (rating < 1 || rating > 5)) {
            throw new BadRequestException("Rating must be between 1 and 5.");
        }

        String pageUrl = null;
        if (request.pageUrl() != null && !request.pageUrl().isBlank()) {
            String trimmedUrl = request.pageUrl().trim();
            pageUrl = trimmedUrl.length() > MAX_PAGE_URL_LENGTH
                    ? trimmedUrl.substring(0, MAX_PAGE_URL_LENGTH)
                    : trimmedUrl;
        }

        repository.save(new Feedback(rating, cleanMessage, pageUrl, Instant.now()));
        return new SubmitFeedbackResponse("received");
    }

    public boolean isAdminEndpointEnabled() {
        return !adminKey.isEmpty();
    }

    public boolean isAdminKeyValid(String providedKey) {
        if (adminKey.isEmpty() || providedKey == null || providedKey.isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(
                adminKey.getBytes(StandardCharsets.UTF_8),
                providedKey.getBytes(StandardCharsets.UTF_8)
        );
    }

    @Transactional(readOnly = true)
    public List<FeedbackItemResponse> listRecent() {
        return repository.findTop200ByOrderByCreatedAtDesc().stream()
                .map(FeedbackItemResponse::from)
                .toList();
    }
}
