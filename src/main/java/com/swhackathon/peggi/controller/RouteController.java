package com.swhackathon.peggi.controller;

import com.swhackathon.peggi.dto.ChatToLlmRequest;
import com.swhackathon.peggi.service.RouteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@Tag(name = "챗봇", description = "학과 안내 LLM 챗봇")
@RestController
@RequiredArgsConstructor
@RequestMapping("/route")
public class RouteController {
    private final RouteService routeService;

    /**
     * LLM 답변을 생성되는 즉시 SSE로 흘려보낸다.
     * 반환 타입이 Flux여야 청크가 도착할 때마다 응답이 나간다.
     * (Mono로 두면 전체 응답을 모은 뒤 한 번에 나가므로 스트리밍이 되지 않는다.)
     */
    @Operation(summary = "챗봇에게 묻기 (SSE)",
            description = "질문(question)을 보내면 LLM 답을 만들어지는 대로 SSE 로 보냅니다. "
                    + "답 조각은 chunk 이벤트, 실패는 error 이벤트이고 data 는 JSON 문자열입니다.")
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> chatStream(@RequestBody ChatToLlmRequest request) {
        return routeService.streamFromLlm(request);
    }
}
