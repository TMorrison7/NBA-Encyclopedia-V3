package com.nbaencyclopedia.review.cases;

import java.time.Clock;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Ticks the review deadlines (design: "a scheduled job runs every minute"). */
@Component
class ReviewClock {

    private final ReviewEngine engine;
    private final Clock clock;

    ReviewClock(ReviewEngine engine, Clock clock) {
        this.engine = engine;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${review.deadline-check-interval}")
    void tick() {
        engine.expireOverdue(clock.instant());
    }
}
