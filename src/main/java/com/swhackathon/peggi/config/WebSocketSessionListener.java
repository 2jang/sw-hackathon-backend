package com.swhackathon.peggi.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

/**
 * 세션이 끊기면 해당 세션의 rate limit 카운터를 정리한다.
 * 정리하지 않으면 누적 접속자 수만큼 맵이 계속 커진다.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class WebSocketSessionListener {

    private final ClickRateLimiter clickRateLimiter;

    @EventListener
    public void onDisconnect(SessionDisconnectEvent event) {
        String sessionId = event.getSessionId();
        clickRateLimiter.release(sessionId);
        log.debug("세션 종료로 rate limit 카운터 해제. session={}, 남은 세션={}",
                sessionId, clickRateLimiter.trackedSessionCount());
    }
}
