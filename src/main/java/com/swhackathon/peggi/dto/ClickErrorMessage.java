package com.swhackathon.peggi.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 클릭이 서버에서 거절됐을 때 해당 세션에만 돌려주는 메시지.
 * 목적지: /user/queue/errors
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ClickErrorMessage {
    /** RATE_LIMITED | UNKNOWN_CLICK_ID | INTERNAL_ERROR */
    private String code;
    private String message;
    /** 거절된 클릭의 대상 학부. 알 수 없으면 null. */
    private Long clickId;
}
