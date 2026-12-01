package com.swhackathon.peggi.service;

import com.swhackathon.peggi.config.ClickRateLimiter;
import com.swhackathon.peggi.domain.Click;
import com.swhackathon.peggi.dto.ClickResponse;
import com.swhackathon.peggi.exception.RateLimitExceededException;
import com.swhackathon.peggi.exception.UnknownClickIdException;
import com.swhackathon.peggi.repository.ClickRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ClickService {
    private final ClickRepository clickRepository;
    private final ClickRateLimiter clickRateLimiter;

    /**
     * 클릭 1건을 반영한다. 증가는 DB에서 직접 수행하므로 동시 요청에도 값이 유실되지 않는다.
     *
     * @param sessionId 제한 단위가 되는 WebSocket 세션 식별자
     */
    @Transactional
    public Click incrementClick(Long clickId, String sessionId) {
        if (clickId == null) {
            throw new UnknownClickIdException(null, "clickId가 비어 있습니다.");
        }
        if (!clickRateLimiter.tryAcquire(sessionId)) {
            throw new RateLimitExceededException(clickId,
                    "1초당 " + ClickRateLimiter.MAX_CLICKS_PER_SECOND + "회 요청 제한을 초과했습니다.");
        }
        // 갱신된 행 수로 존재 여부를 판단한다. 사전 조회를 한 번 더 하지 않기 위해서다.
        if (clickRepository.incrementClickNum(clickId) == 0) {
            throw new UnknownClickIdException(clickId, "존재하지 않는 학부입니다.");
        }

        return clickRepository.findById(clickId)
                .orElseThrow(() -> new UnknownClickIdException(clickId, "존재하지 않는 학부입니다."));
    }

    public List<ClickResponse> getClickNum() {
        List<Click> clicks = clickRepository.findAll();

        return clicks.stream()
                .map(click -> {
                    ClickResponse response = new ClickResponse();
                    response.setClinkId(click.getClickId());
                    response.setMajor(click.getMajor());
                    response.setClickNum(click.getClickNum());
                    return response;
                })
                .collect(Collectors.toList());
    }
}
