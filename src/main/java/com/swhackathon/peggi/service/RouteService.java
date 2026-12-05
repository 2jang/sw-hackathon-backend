package com.swhackathon.peggi.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.swhackathon.peggi.dto.ChatToLlmRequest;
import com.swhackathon.peggi.dto.OpenRouterRequest;
import com.swhackathon.peggi.dto.OpenRouterRequest.Message;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
@RequiredArgsConstructor
@Slf4j
public class RouteService {
    private final WebClient webClient;
    private final ObjectMapper objectMapper;
    private final ChatbotSystemPrompt systemPrompt;

    @Value("${openrouter.api.key}")
    private String openRouterApiKey;

    /** 테스트에서 스텁 서버로 바꿔 끼울 수 있도록 설정으로 뺀다. */
    @Value("${openrouter.api.url:https://openrouter.ai/api/v1/chat/completions}")
    private String openRouterApiUrl;

    @Value("${openrouter.api.model:google/gemma-3-4b-it:free}")
    private String modelName;

    /** 추론 강도(low, medium, high 등). 비우면 보내지 않는다. */
    @Value("${openrouter.api.reasoning-effort:}")
    private String reasoningEffort;

    /** 먼저 보낼 처리 업체(쉼표로 여러 곳). 비우면 보내지 않는다. */
    @Value("${openrouter.api.provider-order:}")
    private String providerOrder;

    /**
     * LLM 응답을 생성되는 즉시 청크 단위로 방출한다.
     *
     * <p>이벤트 형식:
     * <pre>
     *   event: chunk   data: "<JSON 문자열>"   — 토큰 조각
     *   event: error   data: "<JSON 문자열>"   — 복구 불가능한 오류
     * </pre>
     * 정상 완료는 커넥션 종료로 알린다.
     *
     * <p>data를 JSON 문자열로 인코딩하는 이유: SSE는 개행을 프레임 구분자로 쓰고
     * {@code data:} 뒤의 공백 한 칸을 클라이언트가 제거하므로, 원문을 그대로 실으면
     * LLM 토큰의 선행 공백과 줄바꿈이 손실된다.
     */
    public Flux<ServerSentEvent<String>> streamFromLlm(ChatToLlmRequest request) {
        // 사이트 내용(학과, 졸업 요건, 건물, 기능)을 시스템 프롬프트로 함께 보낸다(ChatbotSystemPrompt).
        // 요청마다 같은 글이라 캐시 표시를 붙인다.
        OpenRouterRequest openRouterRequest = new OpenRouterRequest(
                modelName,
                List.of(Message.cached("system", systemPrompt.text()), new Message("user", request.getQuestion())),
                true
        );
        if (!reasoningEffort.isBlank()) {
            openRouterRequest.setReasoning(new OpenRouterRequest.Reasoning(reasoningEffort));
        }
        List<String> providers = Arrays.stream(providerOrder.split(","))
                .map(String::trim)
                .filter(name -> !name.isEmpty())
                .toList();
        if (!providers.isEmpty()) {
            openRouterRequest.setProvider(new OpenRouterRequest.Provider(providers));
        }

        // 첫 청크를 한 번이라도 내보냈는지 — 폴백 시 중복 응답을 막는 데 쓴다.
        AtomicBoolean emitted = new AtomicBoolean(false);
        AtomicBoolean leadingTrimmed = new AtomicBoolean(false);

        Flux<String> tokens = requestStream(openRouterRequest)
                .map(this::parseOpenRouterChunk)
                .map(chunk -> trimLeadingOnce(chunk, leadingTrimmed))
                .filter(chunk -> !chunk.isEmpty())
                .doOnNext(chunk -> emitted.set(true));

        return tokens
                .onErrorResume(err -> recover(err, openRouterRequest, emitted))
                .map(this::chunkEvent)
                .onErrorResume(err -> {
                    log.error("응답 스트림 종료(오류). Error: {}", err.getMessage(), err);
                    return Flux.just(errorEvent());
                })
                // 한 글자도 못 만든 경우까지 정상 종료로 처리하면
                // 화면에는 빈 말풍선만 남고 사용자는 이유를 알 수 없다.
                .switchIfEmpty(Flux.defer(() -> {
                    log.error("LLM이 빈 응답을 반환했습니다.");
                    return Flux.just(errorEvent());
                }));
    }

    /** OpenRouter의 SSE 응답에서 payload 라인만 추려 낸다. */
    private Flux<String> requestStream(OpenRouterRequest body) {
        return webClient.post()
                .uri(openRouterApiUrl)
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + openRouterApiKey)
                .bodyValue(body)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .retrieve()
                .onStatus(HttpStatusCode::isError, res ->
                        res.bodyToMono(String.class).flatMap(errorBody -> {
                            log.error("OpenRouter API 에러: {} - {}", res.statusCode(), errorBody);
                            return Mono.error(new IllegalStateException(
                                    "OpenRouter API 에러: " + res.statusCode()));
                        })
                )
                .bodyToFlux(new ParameterizedTypeReference<ServerSentEvent<String>>() {})
                // keep-alive 주석(": OPENROUTER PROCESSING")은 data가 null이다.
                // map은 null을 반환하면 스트림을 오류로 끝내므로 mapNotNull로 건너뛴다.
                .mapNotNull(ServerSentEvent::data)
                .map(this::stripPrefix)
                .takeUntil(line -> line.trim().equals("[DONE]"))
                .filter(line -> !line.trim().equals("[DONE]") && !line.trim().isEmpty());
    }

    /**
     * 스트리밍이 깨졌을 때의 복구 전략.
     * 아직 아무것도 못 보냈으면 비스트리밍으로 한 번 더 시도하고,
     * 이미 일부를 보낸 뒤라면 같은 답변을 두 번 그리게 되므로 오류로 끝낸다.
     */
    private Flux<String> recover(Throwable err, OpenRouterRequest request, AtomicBoolean emitted) {
        if (emitted.get()) {
            log.error("스트리밍 중단 (일부 전송 후). Error: {}", err.getMessage(), err);
            return Flux.error(err);
        }
        log.warn("SSE 스트리밍 실패 → 비스트리밍 폴백. Error: {}", err.getMessage());
        return fallbackNonStreaming(request).flux();
    }

    /** 응답 맨 앞의 공백만 한 번 제거한다. 뒤쪽 공백은 스트림 특성상 클라이언트가 처리한다. */
    private String trimLeadingOnce(String chunk, AtomicBoolean alreadyTrimmed) {
        if (chunk.isEmpty() || alreadyTrimmed.get()) {
            return chunk;
        }
        String stripped = chunk.stripLeading();
        if (stripped.isEmpty()) {
            return "";
        }
        alreadyTrimmed.set(true);
        return stripped;
    }

    private ServerSentEvent<String> chunkEvent(String text) {
        return ServerSentEvent.<String>builder(toJson(text)).event("chunk").build();
    }

    private ServerSentEvent<String> errorEvent() {
        return ServerSentEvent.<String>builder(toJson("답변을 생성하는 중 오류가 발생했습니다."))
                .event("error")
                .build();
    }

    private String toJson(String raw) {
        try {
            return objectMapper.writeValueAsString(raw);
        } catch (Exception e) {
            log.error("SSE data 인코딩 실패. Error: {}", e.getMessage(), e);
            return "\"\"";
        }
    }

    private String stripPrefix(String rawEventData) {
        if (rawEventData.startsWith("data: ")) {
            return rawEventData.substring("data: ".length()).trim();
        }
        return rawEventData.trim();
    }

    private String parseOpenRouterChunk(String jsonChunk) {
        if (jsonChunk.isEmpty() || jsonChunk.equals("[DONE]")) {
            return "";
        }
        try {
            JsonNode root = objectMapper.readTree(jsonChunk);
            logUsage(root);
            JsonNode choicesNode = root.path("choices");
            if (choicesNode.isArray() && !choicesNode.isEmpty()) {
                JsonNode contentNode = choicesNode.get(0).path("delta").path("content");
                if (contentNode.isTextual()) {
                    return contentNode.asText();
                }
            }
        } catch (Exception e) {
            log.error("OpenRouter 청크 파싱 오류. Chunk: '{}', Error: {}", jsonChunk, e.getMessage(), e);
        }
        return "";
    }

    private Mono<String> fallbackNonStreaming(OpenRouterRequest originalRequest) {
        OpenRouterRequest nonStreamRequest = new OpenRouterRequest(
                originalRequest.getModel(),
                originalRequest.getMessages(),
                false
        );
        nonStreamRequest.setReasoning(originalRequest.getReasoning());
        nonStreamRequest.setProvider(originalRequest.getProvider());

        return webClient.post()
                .uri(openRouterApiUrl)
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + openRouterApiKey)
                .bodyValue(nonStreamRequest)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .onStatus(HttpStatusCode::isError, res ->
                        res.bodyToMono(String.class).flatMap(errorBody -> {
                            log.error("OpenRouter API 에러(Non-Stream): {} - {}", res.statusCode(), errorBody);
                            return Mono.error(new IllegalStateException(
                                    "OpenRouter API 에러(Non-Stream): " + res.statusCode()));
                        })
                )
                .bodyToMono(String.class)
                .map(this::parseNonStreamingOpenRouterResponse)
                .filter(answer -> !answer.isEmpty());
    }

    private String parseNonStreamingOpenRouterResponse(String json) {
        try {
            JsonNode root = objectMapper.readTree(json);
            logUsage(root);
            JsonNode choicesNode = root.path("choices");
            if (choicesNode.isArray() && !choicesNode.isEmpty()) {
                JsonNode contentNode = choicesNode.get(0).path("message").path("content");
                if (contentNode.isTextual()) {
                    return contentNode.asText().strip();
                }
            }
        } catch (Exception e) {
            log.error("OpenRouter 응답 파싱 오류(Non-Stream). Error: {}", e.getMessage(), e);
        }
        return "";
    }

    /** 마지막 조각(비스트리밍이면 응답 본문)에 실려 오는 사용량(캐시 읽기·쓰기 포함)과 처리 업체를 기록한다. */
    private void logUsage(JsonNode root) {
        JsonNode usage = root.path("usage");
        if (!usage.isObject()) {
            return;
        }
        JsonNode details = usage.path("prompt_tokens_details");
        JsonNode cost = usage.path("cost");
        log.info("챗봇 사용량: 처리 {}, 입력 {}토큰(캐시 읽기 {}, 캐시 쓰기 {}), 출력 {}토큰, 비용 ${}",
                root.path("provider").asText("?"),
                usage.path("prompt_tokens").asText("?"),
                details.path("cached_tokens").asInt(0),
                details.path("cache_write_tokens").asInt(0),
                usage.path("completion_tokens").asText("?"),
                cost.isNumber() ? cost.decimalValue().toPlainString() : "?");
    }
}
