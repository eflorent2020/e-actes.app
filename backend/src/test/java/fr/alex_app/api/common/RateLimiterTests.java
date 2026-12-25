package fr.alex_app.api.common;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import fr.alex_app.api.MutableClock;
import fr.alex_app.api.TestProperties;

class RateLimiterTests {

    @Test
    void limitsPerKeyAndWindow() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-21T10:00:00Z"));
        RateLimiter limiter = new RateLimiter(clock, TestProperties.get());
        for (int i = 0; i < 3; i++) {
            limiter.check("mail:email:a", 3, Duration.ofHours(1));
        }
        assertThatThrownBy(() -> limiter.check("mail:email:a", 3, Duration.ofHours(1)))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    org.assertj.core.api.Assertions.assertThat(e.code()).isEqualTo("RATE_LIMITED");
                    org.assertj.core.api.Assertions.assertThat(e.retryAfter()).isEqualTo(Duration.ofHours(1).plusSeconds(1));
                });
        assertThatCode(() -> limiter.check("mail:email:b", 3, Duration.ofHours(1))).doesNotThrowAnyException();
        clock.advance(Duration.ofHours(1));
        assertThatCode(() -> limiter.check("mail:email:a", 3, Duration.ofHours(1))).doesNotThrowAnyException();
    }
}
