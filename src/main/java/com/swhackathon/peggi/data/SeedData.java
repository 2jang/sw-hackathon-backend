package com.swhackathon.peggi.data;

import com.swhackathon.peggi.domain.Click;
import com.swhackathon.peggi.repository.ClickRepository;
import jakarta.annotation.PostConstruct;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 클릭 배틀의 학부 목록을 준비한다.
 *
 * <p>멱등하게 동작한다. 이미 데이터가 있으면 건드리지 않으므로,
 * ddl-auto가 update/validate인 환경에서 재기동해도 누적 점수가 살아남는다.
 * (이전 구현은 기동할 때마다 무조건 INSERT 해서, 재배포마다 점수가 초기값으로 돌아가거나
 * 같은 학부가 중복 삽입됐다.)
 *
 * <p>clickId는 삽입 순서에 따른 auto increment 값이고 프론트가 1·2·3으로 하드코딩하므로,
 * 아래 순서를 바꾸면 화면의 학부와 점수가 어긋난다.
 */
@Component
@Transactional
@RequiredArgsConstructor
@Slf4j
public class SeedData {

    private static final List<String> MAJORS = List.of(
            "정보통신학부",   // clickId = 1
            "데이터과학부",   // clickId = 2
            "컴퓨터학부"      // clickId = 3
    );

    private final ClickRepository clickRepository;

    @PostConstruct
    public void init() {
        initClick();
    }

    public void initClick() {
        long existing = clickRepository.count();
        if (existing > 0) {
            log.info("클릭 데이터가 이미 있어 초기화를 건너뜁니다. rows={}", existing);
            return;
        }

        MAJORS.forEach(major -> clickRepository.save(
                Click.builder()
                        .major(major)
                        .clickNum(0)
                        .build()
        ));
        log.info("클릭 데이터 초기화 완료. rows={}", MAJORS.size());
    }
}
