package com.swhackathon.peggi.repository;

import com.swhackathon.peggi.domain.Click;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ClickRepository extends JpaRepository<Click, Long> {

    /**
     * 읽기-수정-쓰기 대신 DB에서 직접 증가시켜 동시 클릭 시 갱신 유실을 막는다.
     * clearAutomatically: 벌크 UPDATE는 영속성 컨텍스트를 우회하므로,
     * 같은 트랜잭션에서 바로 조회할 때 1차 캐시의 옛 값이 나오지 않도록 비운다.
     *
     * @return 갱신된 행 수. 0이면 존재하지 않는 clickId다.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Click c SET c.clickNum = c.clickNum + 1 WHERE c.clickId = :clickId")
    int incrementClickNum(@Param("clickId") Long clickId);
}
