package com.labslot.feedback;

import java.time.Instant;

public final class FeedbackDtos {

    private FeedbackDtos() {
    }

    public record SubmitFeedbackRequest(
            Integer rating,
            String message,
            String pageUrl,
            String website
    ) {
    }

    public record SubmitFeedbackResponse(String status) {
    }

    public record FeedbackItemResponse(
            Long id,
            Integer rating,
            String message,
            String pageUrl,
            Instant createdAt
    ) {
        public static FeedbackItemResponse from(Feedback entity) {
            return new FeedbackItemResponse(
                    entity.getId(),
                    entity.getRating(),
                    entity.getMessage(),
                    entity.getPageUrl(),
                    entity.getCreatedAt()
            );
        }
    }
}
