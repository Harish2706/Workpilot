package com.labslot.common;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestRateLimiterTest {

    @Test
    void enforcesPerIpWindowAndIsolatesBuckets() {
        RequestRateLimiter limiter = new RequestRateLimiter(2, 2);

        assertThatCode(() -> limiter.checkKey("upload:1.1.1.1", 2, "limit")).doesNotThrowAnyException();
        assertThatCode(() -> limiter.checkKey("upload:1.1.1.1", 2, "limit")).doesNotThrowAnyException();
        assertThatThrownBy(() -> limiter.checkKey("upload:1.1.1.1", 2, "limit"))
                .isInstanceOf(TooManyRequestsException.class);

        // Different IP is unaffected
        assertThatCode(() -> limiter.checkKey("upload:2.2.2.2", 2, "limit")).doesNotThrowAnyException();
    }
}
