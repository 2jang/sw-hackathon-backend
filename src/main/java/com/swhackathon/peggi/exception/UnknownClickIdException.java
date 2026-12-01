package com.swhackathon.peggi.exception;

import lombok.Getter;

@Getter
public class UnknownClickIdException extends RuntimeException {

    private final Long clickId;

    public UnknownClickIdException(Long clickId, String message) {
        super(message);
        this.clickId = clickId;
    }
}
