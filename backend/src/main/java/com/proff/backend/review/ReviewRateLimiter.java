package com.proff.backend.review;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ReviewRateLimiter {
    private static final Duration USER_WINDOW = Duration.ofHours(1);
    private static final Duration GLOBAL_WINDOW = Duration.ofDays(1);

    private final int perUserPerHour;
    private final int globalPerDay;
    private final Clock clock;
    private final Map<String, Deque<Instant>> userRequests = new HashMap<>();
    private final Deque<Instant> globalRequests = new ArrayDeque<>();

    @Autowired
    public ReviewRateLimiter(
            @Value("${proff.review.rate-limit.per-user-per-hour:10}") int perUserPerHour,
            @Value("${proff.review.rate-limit.global-per-day:50}") int globalPerDay
    ) {
        this(perUserPerHour, globalPerDay, Clock.systemUTC());
    }

    ReviewRateLimiter(int perUserPerHour, int globalPerDay, Clock clock) {
        this.perUserPerHour = Math.max(0, perUserPerHour);
        this.globalPerDay = Math.max(0, globalPerDay);
        this.clock = Objects.requireNonNull(clock, "Clock is required");
    }

    public synchronized void checkAndConsume(String owner) {
        if (perUserPerHour == 0 && globalPerDay == 0) {
            return;
        }
        String key = (owner == null || owner.isBlank()) ? "local" : owner;
        Instant now = clock.instant();

        evictExpired(globalRequests, now.minus(GLOBAL_WINDOW));
        evictExpiredUsers(now.minus(USER_WINDOW));

        if (globalPerDay > 0 && globalRequests.size() >= globalPerDay) {
            throw new ReviewRateLimitExceededException(retryAfterSeconds(globalRequests.peekFirst(), GLOBAL_WINDOW, now));
        }

        Deque<Instant> userWindow = userRequests.get(key);
        if (perUserPerHour > 0 && userWindow != null && userWindow.size() >= perUserPerHour) {
            throw new ReviewRateLimitExceededException(retryAfterSeconds(userWindow.peekFirst(), USER_WINDOW, now));
        }

        if (globalPerDay > 0) {
            globalRequests.addLast(now);
        }
        if (perUserPerHour > 0) {
            userRequests.computeIfAbsent(key, ignored -> new ArrayDeque<>()).addLast(now);
        }
    }

    private void evictExpiredUsers(Instant cutoff) {
        var iterator = userRequests.entrySet().iterator();
        while (iterator.hasNext()) {
            Deque<Instant> window = iterator.next().getValue();
            evictExpired(window, cutoff);
            if (window.isEmpty()) {
                iterator.remove();
            }
        }
    }

    private static void evictExpired(Deque<Instant> window, Instant cutoff) {
        while (!window.isEmpty() && !window.peekFirst().isAfter(cutoff)) {
            window.removeFirst();
        }
    }

    private static long retryAfterSeconds(Instant oldest, Duration window, Instant now) {
        if (oldest == null) {
            return 1L;
        }
        Duration remaining = Duration.between(now, oldest.plus(window));
        if (remaining.isNegative() || remaining.isZero()) {
            return 1L;
        }
        long seconds = remaining.getSeconds();
        return remaining.getNano() > 0 ? seconds + 1L : Math.max(1L, seconds);
    }
}
