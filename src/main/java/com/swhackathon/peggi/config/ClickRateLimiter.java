package com.swhackathon.peggi.config;

import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 클릭 요청의 남용을 막는다.
 *
 * <p>제한 단위는 <b>WebSocket 세션(=접속자 1명)</b>이다.
 * 이전 구현은 clickId(=학부) 단위 전역 제한이라, 같은 학부를 응원하는 사람이 늘수록
 * 정상 클릭까지 서로의 한도를 잡아먹어 대량으로 유실됐다.
 *
 * <p>한도(초당 25회)는 프론트의 정상 입력 상한에서 역산한 값이다.
 * 매크로 방지 로직이 1초 10클릭까지 허용하고, 피버 모드에서 클릭당 2건을 발행하므로
 * 정상 사용자의 최대치는 초당 20건이다. 여기에 여유분을 둔다.
 */
@Service
public class ClickRateLimiter {

    /** 세션 하나가 1초 동안 보낼 수 있는 최대 클릭 수. */
    public static final int MAX_CLICKS_PER_SECOND = 25;

    private final Map<String, RequestCounter> sessionCounters = new ConcurrentHashMap<>();

    private static class RequestCounter {
        private int count;
        private Instant windowStart;

        RequestCounter() {
            this.count = 0;
            this.windowStart = Instant.now();
        }

        synchronized boolean allowRequest() {
            Instant now = Instant.now();
            if (now.isAfter(windowStart.plusSeconds(1))) {
                windowStart = now;
                count = 1;
                return true;
            }
            if (count < MAX_CLICKS_PER_SECOND) {
                count++;
                return true;
            }
            return false;
        }
    }

    public boolean tryAcquire(String sessionId) {
        return sessionCounters
                .computeIfAbsent(sessionId, id -> new RequestCounter())
                .allowRequest();
    }

    /** 세션이 끊기면 카운터를 버린다. 없으면 접속자 수만큼 맵이 무한히 늘어난다. */
    public void release(String sessionId) {
        sessionCounters.remove(sessionId);
    }

    /** 모니터링·테스트용. */
    public int trackedSessionCount() {
        return sessionCounters.size();
    }
}
