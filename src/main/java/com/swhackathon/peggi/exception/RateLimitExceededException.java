package com.swhackathon.peggi.exception;

import lombok.Getter;

@Getter
public class RateLimitExceededException extends RuntimeException {

    /** 거절된 클릭이 향하던 학부. 클라이언트가 어느 카드의 입력이 막혔는지 알아야 한다. */
    private final Long clickId;

    public RateLimitExceededException(Long clickId, String message) {
        super(message);
        this.clickId = clickId;
    }
}
