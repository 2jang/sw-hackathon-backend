package com.swhackathon.peggi.click;

import com.swhackathon.peggi.config.ClickRateLimiter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ClickRateLimiterTest {

    @Test
    @DisplayName("한 세션은 초당 한도까지만 허용된다")
    void limitsSingleSession() {
        ClickRateLimiter limiter = new ClickRateLimiter();

        int accepted = 0;
        for (int i = 0; i < ClickRateLimiter.MAX_CLICKS_PER_SECOND * 2; i++) {
            if (limiter.tryAcquire("session-A")) {
                accepted++;
            }
        }

        assertThat(accepted).isEqualTo(ClickRateLimiter.MAX_CLICKS_PER_SECOND);
    }

    @Test
    @DisplayName("한 세션이 한도를 다 써도 다른 세션은 영향을 받지 않는다")
    void sessionsDoNotShareBudget() {
        ClickRateLimiter limiter = new ClickRateLimiter();

        // A가 한도를 모두 소진한다.
        for (int i = 0; i < ClickRateLimiter.MAX_CLICKS_PER_SECOND * 2; i++) {
            limiter.tryAcquire("session-A");
        }
        assertThat(limiter.tryAcquire("session-A")).isFalse();

        // 예전에는 clickId 단위 전역 제한이라 이 시점에 B도 막혔다.
        int acceptedForB = 0;
        for (int i = 0; i < 10; i++) {
            if (limiter.tryAcquire("session-B")) {
                acceptedForB++;
            }
        }

        assertThat(acceptedForB).isEqualTo(10);
    }

    @Test
    @DisplayName("세션이 끊기면 카운터가 정리된다")
    void releasesCounterOnDisconnect() {
        ClickRateLimiter limiter = new ClickRateLimiter();

        limiter.tryAcquire("session-A");
        limiter.tryAcquire("session-B");
        assertThat(limiter.trackedSessionCount()).isEqualTo(2);

        limiter.release("session-A");

        assertThat(limiter.trackedSessionCount()).isEqualTo(1);
    }
}
