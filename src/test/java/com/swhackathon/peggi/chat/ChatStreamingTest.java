package com.swhackathon.peggi.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.swhackathon.peggi.dto.ChatToLlmRequest;
import com.swhackathon.peggi.service.RouteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 챗봇 응답이 실제로 "스트리밍"되는지 검증한다.
 *
 * <p>이 테스트가 존재하는 이유: 예전 구현은 컨트롤러가 {@code Mono<String>}을 반환하고
 * 서비스가 모든 청크를 이어 붙인 뒤 한 번에 내보냈다. 엔드포인트 이름과 Content-Type은
 * 스트리밍이었지만 실제로는 전체 응답을 기다려야 첫 글자가 보였다.
 * 형식이 아니라 <b>도착 시점</b>을 검증해야 이 회귀를 잡을 수 있다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(StubLlmController.class)
class ChatStreamingTest {

    @LocalServerPort
    private int port;

    @Autowired
    private RouteService routeService;

    @Autowired
    private ObjectMapper objectMapper;

    private WebClient client;

    @BeforeEach
    void setUp() {
        client = WebClient.builder()
                .baseUrl("http://localhost:" + port)
                .build();
    }

    private void pointLlmAt(String path) {
        ReflectionTestUtils.setField(routeService, "openRouterApiUrl", "http://localhost:" + port + path);
    }

    @Test
    @DisplayName("첫 청크가 마지막 청크보다 훨씬 먼저 도착한다 (실제 스트리밍)")
    void firstChunkArrivesBeforeGenerationCompletes() {
        pointLlmAt("/__test__/llm/stream");

        long start = System.nanoTime();
        AtomicLong firstChunkAt = new AtomicLong(-1);
        List<String> received = new ArrayList<>();

        List<ServerSentEvent<String>> events = callStream()
                .doOnNext(event -> {
                    if (firstChunkAt.get() < 0) {
                        firstChunkAt.set(System.nanoTime() - start);
                    }
                })
                .collectList()
                .block(Duration.ofSeconds(20));

        long totalMs = (System.nanoTime() - start) / 1_000_000;
        long firstChunkMs = firstChunkAt.get() / 1_000_000;

        assertThat(events).isNotNull();
        events.forEach(event -> received.add(decode(event.data())));

        int tokenCount = StubLlmController.TOKENS.size();
        Duration interval = StubLlmController.TOKEN_INTERVAL;

        assertThat(events)
                .as("토큰이 합쳐지지 않고 개별 이벤트로 전달되어야 한다")
                .hasSizeGreaterThanOrEqualTo(tokenCount);

        assertThat(events).allSatisfy(event ->
                assertThat(event.event()).isEqualTo("chunk"));

        // 마지막 토큰은 interval * tokenCount 이후에나 생성된다.
        // 첫 청크가 그보다 한참 먼저 왔다면 서버가 모아두지 않았다는 뜻이다.
        long generationMs = interval.toMillis() * tokenCount;
        assertThat(firstChunkMs)
                .as("첫 청크(%dms)는 전체 생성 시간(%dms)의 절반보다 먼저 도착해야 한다", firstChunkMs, generationMs)
                .isLessThan(generationMs / 2);

        assertThat(totalMs)
                .as("마지막 청크는 생성이 끝난 뒤에 온다")
                .isGreaterThanOrEqualTo(generationMs / 2);

        assertThat(String.join("", received))
                .as("조각을 이어 붙이면 원문과 같아야 한다")
                .isEqualTo(String.join("", StubLlmController.TOKENS).strip());
    }

    @Test
    @DisplayName("시스템 프롬프트에 캐시 표시를 붙이고, 캐시가 맞도록 처리 업체 순서를 함께 보낸다")
    void sendsCacheMarkOnSystemPromptAndProviderOrder() throws Exception {
        pointLlmAt("/__test__/llm/stream");
        StubLlmController.LAST_BODY.set(null);

        callStream().collectList().block(Duration.ofSeconds(20));

        JsonNode body = objectMapper.readTree(StubLlmController.LAST_BODY.get());
        JsonNode system = body.path("messages").get(0);
        assertThat(system.path("role").asText()).isEqualTo("system");
        assertThat(system.path("content").size()).isEqualTo(1);
        JsonNode part = system.path("content").get(0);
        assertThat(part.path("type").asText()).isEqualTo("text");
        assertThat(part.path("text").asText()).contains("지능형SW융합대학");
        assertThat(part.path("cache_control").path("type").asText()).isEqualTo("ephemeral");

        JsonNode user = body.path("messages").get(1);
        assertThat(user.path("role").asText()).isEqualTo("user");
        assertThat(user.path("content").asText()).isEqualTo("지능형SW융합대학이 뭔가요?");

        assertThat(body.path("provider").path("order").get(0).asText()).isEqualTo("anthropic");
    }

    @Test
    @DisplayName("data 없는 keep-alive 주석이 먼저 와도 폴백하지 않고 스트리밍한다")
    void streamsWhenKeepAliveCommentsPrecedeData() {
        pointLlmAt("/__test__/llm/keepalive");

        List<ServerSentEvent<String>> events = callStream()
                .collectList()
                .block(Duration.ofSeconds(20));

        assertThat(events).isNotNull();
        assertThat(events)
                .as("주석 이벤트 때문에 비스트리밍 폴백으로 넘어가면 오류 이벤트 하나만 남는다")
                .hasSizeGreaterThanOrEqualTo(StubLlmController.TOKENS.size())
                .allSatisfy(event -> assertThat(event.event()).isEqualTo("chunk"));

        String joined = String.join("", events.stream().map(e -> decode(e.data())).toList());
        assertThat(joined).isEqualTo(String.join("", StubLlmController.TOKENS).strip());
    }

    @Test
    @DisplayName("스트리밍이 도중에 끊기면 오류 이벤트로 알리고 중복 응답을 보내지 않는다")
    void reportsErrorWhenStreamBreaksMidway() {
        pointLlmAt("/__test__/llm/broken");

        List<ServerSentEvent<String>> events = callStream()
                .collectList()
                .block(Duration.ofSeconds(20));

        assertThat(events).isNotNull().isNotEmpty();

        List<String> eventTypes = events.stream().map(ServerSentEvent::event).toList();
        assertThat(eventTypes)
                .as("이미 보낸 조각 뒤에 오류를 알려야 한다")
                .containsSubsequence("chunk", "error");

        long chunkCount = eventTypes.stream().filter("chunk"::equals).count();
        assertThat(chunkCount)
                .as("중간에 끊겼을 때 폴백으로 전체 답변을 다시 보내면 화면에 같은 내용이 두 번 그려진다")
                .isEqualTo(1);
    }

    @Test
    @DisplayName("업스트림이 처음부터 실패하면 오류 이벤트를 보낸다")
    void reportsErrorWhenUpstreamFails() {
        pointLlmAt("/__test__/llm/failing");

        List<ServerSentEvent<String>> events = callStream()
                .collectList()
                .block(Duration.ofSeconds(20));

        assertThat(events).isNotNull().isNotEmpty();
        assertThat(events.get(events.size() - 1).event()).isEqualTo("error");
    }

    private Flux<ServerSentEvent<String>> callStream() {
        return client.post()
                .uri("/route/stream")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .bodyValue(new ChatToLlmRequest("지능형SW융합대학이 뭔가요?"))
                .retrieve()
                .bodyToFlux(new ParameterizedTypeReference<ServerSentEvent<String>>() {});
    }

    private String decode(String json) {
        try {
            return objectMapper.readValue(json, String.class);
        } catch (Exception e) {
            throw new IllegalStateException("SSE data를 해석하지 못했습니다: " + json, e);
        }
    }
}
