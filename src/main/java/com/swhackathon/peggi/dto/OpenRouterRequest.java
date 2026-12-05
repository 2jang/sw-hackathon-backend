package com.swhackathon.peggi.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class OpenRouterRequest {
    private String model;
    private List<Message> messages;
    private boolean stream;
    /** 추론 강도(예: {"effort": "low"}). 비어 있으면 요청에 넣지 않는다. */
    @Setter
    private Reasoning reasoning;
    /** 먼저 보낼 처리 업체(예: {"order": ["anthropic"]}). 비어 있으면 요청에 넣지 않는다. */
    @Setter
    private Provider provider;

    public OpenRouterRequest(String model, List<Message> messages, boolean stream) {
        this.model = model;
        this.messages = messages;
        this.stream = stream;
    }

    @Getter
    @AllArgsConstructor
    @NoArgsConstructor
    public static class Message {
        private String role;
        /** 글 하나(String) 또는 캐시 표시를 붙인 조각 목록(List&lt;TextPart&gt;). */
        private Object content;

        /**
         * 캐시 표시를 붙인 메시지. 시스템 프롬프트처럼 요청마다 같은 앞부분에 쓴다.
         * OpenRouter 가 Anthropic 프롬프트 캐싱으로 넘겨, 5분 안에 오는 다음 요청은 이 부분을
         * 입력 가격의 1/10로 캐시에서 읽는다(처음 한 번은 캐시에 쓰는 값 1.25배).
         */
        public static Message cached(String role, String text) {
            return new Message(role, List.of(new TextPart("text", text, new CacheControl("ephemeral"))));
        }
    }

    public record TextPart(String type, String text, @JsonProperty("cache_control") CacheControl cacheControl) {
    }

    public record CacheControl(String type) {
    }

    @Getter
    @AllArgsConstructor
    @NoArgsConstructor
    public static class Reasoning {
        private String effort;
    }

    /** 같은 모델을 여러 업체가 처리하고 캐시는 업체마다 따로라서, 한 업체에 먼저 보내 캐시가 맞게 한다. */
    public record Provider(List<String> order) {
    }
}
