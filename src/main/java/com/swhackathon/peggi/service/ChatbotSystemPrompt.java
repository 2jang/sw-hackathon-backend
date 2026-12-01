package com.swhackathon.peggi.service;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * 챗봇의 시스템 프롬프트(resources/chatbot/system-prompt.txt).
 *
 * <p>사이트에 실린 학과 소개, 졸업 요건, 캠퍼스 건물, 사이트 기능을 짧게 정리해 두었다.
 * 검색(RAG) 없이 이 글 전체를 매 질문마다 함께 보낸다. 사이트 내용을 고치면 이 파일도 함께 고친다.
 */
@Component
public class ChatbotSystemPrompt {

    private final String text;

    public ChatbotSystemPrompt() {
        try (InputStream in = new ClassPathResource("chatbot/system-prompt.txt").getInputStream()) {
            this.text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("chatbot/system-prompt.txt 를 읽지 못했습니다.", e);
        }
    }

    public String text() {
        return text;
    }
}
