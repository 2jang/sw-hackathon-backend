package com.swhackathon.peggi.chat;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * OpenRouter를 대신하는 테스트용 스텁.
 * 실제 LLM처럼 토큰을 일정 간격으로 흘려보내, 서버가 그것을 모아두지 않고
 * 곧바로 흘려보내는지 확인할 수 있게 한다.
 */
@TestConfiguration
@RestController
@RequestMapping("/__test__/llm")
public class StubLlmController {

    public static final List<String> TOKENS = List.of("수원대", " 지능형", "SW융합대학", "입니다", ".");
    public static final Duration TOKEN_INTERVAL = Duration.ofMillis(120);

    /** OpenRouter가 마지막 조각에 싣는 사용량(캐시 포함). 글자는 비어 있다. */
    static final String USAGE_CHUNK = "{\"provider\":\"Anthropic\","
            + "\"choices\":[{\"delta\":{\"content\":\"\"},\"finish_reason\":\"stop\"}],"
            + "\"usage\":{\"prompt_tokens\":3000,\"completion_tokens\":50,\"cost\":0.0003,"
            + "\"prompt_tokens_details\":{\"cached_tokens\":2990,\"cache_write_tokens\":0}}}";

    /** 마지막으로 받은 요청 본문. 서버가 OpenRouter에 무엇을 보내는지 확인할 때 쓴다. */
    public static final AtomicReference<String> LAST_BODY = new AtomicReference<>();

    /** 정상 스트리밍: OpenRouter의 SSE 청크 형식을 그대로 흉내 낸다. */
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> stream(@RequestBody String body) {
        LAST_BODY.set(body);
        return tokens();
    }

    private Flux<ServerSentEvent<String>> tokens() {
        return Flux.fromIterable(TOKENS)
                .delayElements(TOKEN_INTERVAL)
                .map(token -> ServerSentEvent.<String>builder(deltaChunk(token)).build())
                .concatWith(Flux.just(ServerSentEvent.<String>builder(USAGE_CHUNK).build()))
                .concatWith(Flux.just(ServerSentEvent.<String>builder("[DONE]").build()));
    }

    /**
     * 응답 준비 중 keep-alive 주석을 먼저 보내는 상황.
     * OpenRouter는 첫 토큰이 늦는 모델에서 {@code : OPENROUTER PROCESSING} 주석 이벤트를 보내며,
     * 이 이벤트는 data가 없다.
     */
    @PostMapping(value = "/keepalive", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> keepAlive() {
        Flux<ServerSentEvent<String>> processing = Flux.range(0, 2)
                .map(i -> ServerSentEvent.<String>builder().comment("OPENROUTER PROCESSING").build());
        return processing.concatWith(tokens());
    }

    /** 스트리밍 도중 끊기는 상황. */
    @PostMapping(value = "/broken", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> broken() {
        return Flux.just(ServerSentEvent.<String>builder(deltaChunk("앞부분만")).build())
                .concatWith(Flux.error(new IllegalStateException("스트림이 끊겼습니다")));
    }

    /** 처음부터 실패하는 상황. 폴백 경로도 같은 URL을 쓰므로 최종적으로 오류가 되어야 한다. */
    @PostMapping("/failing")
    public ResponseEntity<String> failing() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body("{\"error\":\"업스트림 장애\"}");
    }

    private String deltaChunk(String content) {
        return "{\"choices\":[{\"delta\":{\"content\":\"" + content.replace("\"", "\\\"") + "\"}}]}";
    }
}
