package com.proff.backend.review;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import com.proff.backend.exception.GlobalExceptionHandler;
import com.proff.backend.review.dto.ReviewRequest;
import com.proff.backend.review.dto.ReviewResponse;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ReviewRateLimiterTest {

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant start) {
            this.current = start;
        }

        private void advance(Duration duration) {
            this.current = this.current.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }

    @Test
    void enforcesPerUserHourlyLimitAndRecoversAfterWindow() {
        var clock = new MutableClock(Instant.parse("2026-12-28T12:00:00Z"));
        var limiter = new ReviewRateLimiter(2, 0, clock);

        limiter.checkAndConsume("alice");
        clock.advance(Duration.ofMinutes(10));
        limiter.checkAndConsume("alice");

        assertThatThrownBy(() -> limiter.checkAndConsume("alice"))
            .isInstanceOf(ReviewRateLimitExceededException.class)
            .satisfies(ex -> assertThat(((ReviewRateLimitExceededException) ex).getRetryAfterSeconds())
                .isEqualTo(3000L));

        // Different user has an independent hourly window.
        limiter.checkAndConsume("bob");

        clock.advance(Duration.ofMinutes(51));
        limiter.checkAndConsume("alice");
    }

    @Test
    void enforcesGlobalDailyLimitWithoutConsumingUserQuota() {
        var clock = new MutableClock(Instant.parse("2026-12-28T12:00:00Z"));
        var limiter = new ReviewRateLimiter(5, 2, clock);

        limiter.checkAndConsume("alice");
        limiter.checkAndConsume("bob");

        assertThatThrownBy(() -> limiter.checkAndConsume("carol"))
            .isInstanceOf(ReviewRateLimitExceededException.class)
            .satisfies(ex -> assertThat(((ReviewRateLimitExceededException) ex).getRetryAfterSeconds())
                .isEqualTo(86_400L));

        clock.advance(Duration.ofHours(24).plusSeconds(1));
        limiter.checkAndConsume("carol");
    }

    @Test
    void controllerReturnsProblemDetails429WithRetryAfterHeader() throws Exception {
        var clock = new MutableClock(Instant.parse("2026-12-28T12:00:00Z"));
        var limiter = new ReviewRateLimiter(1, 5, clock);
        var service = mock(ReviewService.class);
        var events = mock(ApplicationEventPublisher.class);
        var request = new ReviewRequest("Java", "int x = 1;");
        when(service.review(request)).thenReturn(new ReviewResponse("Clean", List.of()));

        var mvc = MockMvcBuilders
            .standaloneSetup(new ReviewController(service, limiter, events))
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

        mvc.perform(post("/api/reviews")
                .principal(() -> "user-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"language\":\"Java\",\"code\":\"int x = 1;\"}"))
            .andExpect(status().isOk());

        mvc.perform(post("/api/reviews")
                .principal(() -> "user-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"language\":\"Java\",\"code\":\"int x = 1;\"}"))
            .andExpect(status().isTooManyRequests())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(header().string("Retry-After", "3600"))
            .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
            .andExpect(jsonPath("$.detail").value("Too many review requests. Please try again later."));

        verify(service, times(1)).review(request);
    }
}
