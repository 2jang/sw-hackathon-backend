package com.swhackathon.peggi.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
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
        private String content;
    }

    @Getter
    @AllArgsConstructor
    @NoArgsConstructor
    public static class Reasoning {
        private String effort;
    }
}
