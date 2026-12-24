package com.labslot.feedback;

import com.labslot.common.BadRequestException;
import com.labslot.common.TooManyRequestsException;
import com.labslot.feedback.FeedbackDtos.SubmitFeedbackRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class FeedbackTest {

    @Test
    void rejectsEmptyTooLongAndInvalidRating() {
        FeedbackRepository repo = mock(FeedbackRepository.class);
        FeedbackService service = new FeedbackService(repo, new FeedbackRateLimiter(5), "");

        assertThatThrownBy(() -> service.submit(new SubmitFeedbackRequest(5, "   ", "/", ""), "1.2.3.4"))
                .isInstanceOf(BadRequestException.class);

        String tooLong = "a".repeat(1001);
        assertThatThrownBy(() -> service.submit(new SubmitFeedbackRequest(4, tooLong, "/", ""), "1.2.3.4"))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.submit(new SubmitFeedbackRequest(6, "Great!", "/", ""), "1.2.3.4"))
                .isInstanceOf(BadRequestException.class);

        verify(repo, never()).save(any());
    }

    @Test
    void honeypotSilentlyReturnsReceivedWithoutSaving() {
        FeedbackRepository repo = mock(FeedbackRepository.class);
        FeedbackService service = new FeedbackService(repo, new FeedbackRateLimiter(5), "");

        var resp = service.submit(
                new SubmitFeedbackRequest(5, "Buy cheap spam!", "/", "https://spam.example"),
                "5.6.7.8"
        );
        assertThat(resp.status()).isEqualTo("received");
        verify(repo, never()).save(any());
    }

    @Test
    void savesTrimmedCommentAndEnforcesRateLimit() {
        FeedbackRepository repo = mock(FeedbackRepository.class);
        FeedbackService service = new FeedbackService(repo, new FeedbackRateLimiter(2), "super-secret");

        var r1 = service.submit(new SubmitFeedbackRequest(4, "  Clean UI!  ", "/?tab=studio", ""), "9.9.9.9");
        assertThat(r1.status()).isEqualTo("received");

        ArgumentCaptor<Feedback> captor = ArgumentCaptor.forClass(Feedback.class);
        verify(repo).save(captor.capture());
        assertThat(captor.getValue().getMessage()).isEqualTo("Clean UI!");
        assertThat(captor.getValue().getRating()).isEqualTo(4);

        service.submit(new SubmitFeedbackRequest(null, "Second comment", "/", ""), "9.9.9.9");
        assertThatThrownBy(() -> service.submit(new SubmitFeedbackRequest(5, "Third comment", "/", ""), "9.9.9.9"))
                .isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void adminKeyCheckIsConstantTimeAndDisabledWhenBlank() {
        FeedbackRepository repo = mock(FeedbackRepository.class);
        FeedbackService disabled = new FeedbackService(repo, new FeedbackRateLimiter(5), "   ");
        assertThat(disabled.isAdminEndpointEnabled()).isFalse();
        assertThat(disabled.isAdminKeyValid("anything")).isFalse();

        FeedbackService enabled = new FeedbackService(repo, new FeedbackRateLimiter(5), "my-key-123");
        assertThat(enabled.isAdminEndpointEnabled()).isTrue();
        assertThat(enabled.isAdminKeyValid("wrong")).isFalse();
        assertThat(enabled.isAdminKeyValid(null)).isFalse();
        assertThat(enabled.isAdminKeyValid("my-key-123")).isTrue();
    }
}
