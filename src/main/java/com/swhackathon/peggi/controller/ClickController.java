package com.swhackathon.peggi.controller;

import com.swhackathon.peggi.domain.Click;
import com.swhackathon.peggi.dto.ClickErrorMessage;
import com.swhackathon.peggi.dto.ClickMessage;
import com.swhackathon.peggi.dto.ClickResponse;
import com.swhackathon.peggi.exception.RateLimitExceededException;
import com.swhackathon.peggi.exception.UnknownClickIdException;
import com.swhackathon.peggi.service.ClickService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "클릭 수", description = "학과 카드 클릭 수. 클릭은 WebSocket(STOMP) /app/click 으로 보내고, 바뀐 값은 /topic/clicks 로 모두에게 알린다.")
@RestController
@RequiredArgsConstructor
@Slf4j
public class ClickController {

    private static final String BROADCAST_DESTINATION = "/topic/clicks";
    private static final String ERROR_DESTINATION = "/queue/errors";

    private final SimpMessagingTemplate messagingTemplate;
    private final ClickService clickService;

    /** /app/click 으로 메시지가 오면 실행된다. */
    @MessageMapping("/click")
    public void handleClick(ClickMessage message, SimpMessageHeaderAccessor accessor) {
        Click updated = clickService.incrementClick(message.getClickId(), accessor.getSessionId());

        ClickMessage response = new ClickMessage();
        response.setClickId(updated.getClickId());
        response.setClickNum(updated.getClickNum());

        messagingTemplate.convertAndSend(BROADCAST_DESTINATION, response);
    }

    /**
     * 한도를 넘겨 버려진 클릭을 <b>보낸 사람에게만</b> 돌려준다.
     * 이 핸들러가 없으면 예외가 메시징 계층에서 로그만 남기고 사라져,
     * 클라이언트는 "브로드캐스트가 안 온다"는 사실만 알 수 있다.
     */
    @MessageExceptionHandler(RateLimitExceededException.class)
    public void handleRateLimit(RateLimitExceededException ex, SimpMessageHeaderAccessor accessor) {
        sendToSession(accessor.getSessionId(),
                new ClickErrorMessage("RATE_LIMITED", ex.getMessage(), ex.getClickId()));
    }

    @MessageExceptionHandler(UnknownClickIdException.class)
    public void handleUnknownClickId(UnknownClickIdException ex, SimpMessageHeaderAccessor accessor) {
        sendToSession(accessor.getSessionId(),
                new ClickErrorMessage("UNKNOWN_CLICK_ID", ex.getMessage(), ex.getClickId()));
    }

    @MessageExceptionHandler(Exception.class)
    public void handleUnexpected(Exception ex, SimpMessageHeaderAccessor accessor) {
        log.error("클릭 처리 중 예기치 못한 오류. session={}", accessor.getSessionId(), ex);
        sendToSession(accessor.getSessionId(),
                new ClickErrorMessage("INTERNAL_ERROR", "클릭을 처리하지 못했습니다.", null));
    }

    /**
     * 인증(Principal)이 없는 서비스라 @SendToUser 대신 세션 ID를 사용자 이름으로 써서 직접 보낸다.
     * 클라이언트는 /user/queue/errors 를 구독한다.
     */
    private void sendToSession(String sessionId, ClickErrorMessage payload) {
        if (sessionId == null) {
            log.warn("세션 ID가 없어 오류 메시지를 전달하지 못했습니다. payload={}", payload);
            return;
        }
        SimpMessageHeaderAccessor headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        headers.setSessionId(sessionId);
        headers.setLeaveMutable(true);
        messagingTemplate.convertAndSendToUser(
                sessionId, ERROR_DESTINATION, payload, headers.getMessageHeaders());
    }

    @Operation(summary = "학과별 클릭 수", description = "학과 카드가 지금까지 눌린 횟수 목록입니다.")
    @GetMapping("/click-num")
    public List<ClickResponse> getAllClickNums() {
        return clickService.getClickNum();
    }
}
