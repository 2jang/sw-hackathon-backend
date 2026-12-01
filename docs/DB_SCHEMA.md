# DB SCHEMA

> `sw-hackathon-backend` 데이터 모델 문서
> 기준 커밋: `a8eaf81` · 작성일: 2026-09-16

---

## 1. 개요

이 프로젝트의 DB는 **학부 대항 클릭 배틀의 카운터만** 저장합니다. 엔티티는 `Click` 하나, 테이블은 `click_table` 하나뿐입니다.

영속화되지 **않는** 데이터는 다음과 같습니다.

| 데이터 | 실제 저장 위치 |
|---|---|
| 학과·교수진·커리큘럼·졸업요건 | 프론트엔드 `src/data/*.js` (정적 내장) |
| 캠퍼스 건물 좌표·한글명 | 프론트엔드 `src/data/buildings.js` |
| 건물 간 도보 시간 그래프 | 백엔드 `SuwonNaviService` 소스코드 하드코딩 (K₂₅, 간선 300개) |
| 챗봇 대화 이력 | 저장 안 함 (요청마다 단발, 컨텍스트 없음) |
| 사용자·세션·클릭 주체 | 저장 안 함 (인증 자체가 없음) |
| Rate limit 카운터 | 백엔드 인메모리 `ConcurrentHashMap` |

즉 **ORM 스택(JPA/Hibernate + H2/MySQL) 전체가 정수 카운터 3개를 위해 동원된 구조**입니다.

---

## 2. ERD

```mermaid
erDiagram
    click_table {
        BIGINT click_id PK "AUTO_INCREMENT"
        VARCHAR major "학부명"
        INT click_num "누적 클릭 수"
    }
```

관계(FK)는 존재하지 않습니다.

---

## 3. 테이블 상세: `click_table`

**소스**: `com.swhackathon.peggi.domain.Click`

```java
@Entity
@Table(name = "click_table")
public class Click {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long clickId;

    String major;

    Integer clickNum;
}
```

### 컬럼

| 컬럼 | Java 필드 | 타입 (MySQL) | 타입 (H2) | Null | 키 | 설명 |
|---|---|---|---|---|---|---|
| `click_id` | `Long clickId` | `BIGINT AUTO_INCREMENT` | `BIGINT IDENTITY` | NOT NULL | PK | 학부 식별자 |
| `major` | `String major` | `VARCHAR(255)` | `VARCHAR(255)` | NULL 허용 | — | 학부명 (예: `정보통신학부`) |
| `click_num` | `Integer clickNum` | `INT` | `INT` | NULL 허용 | — | 누적 클릭 수 |

### 컬럼명 매핑 규칙

엔티티에 `@Column`이 하나도 없으므로 Spring Boot 기본 네이밍 전략인 **`CamelCaseToUnderscoresNamingStrategy`** 가 적용됩니다.

```
clickId  → click_id
major    → major
clickNum → click_num
```

> 애플리케이션 코드·API 응답에서는 카멜케이스(`clickId`, `clickNum`)를, DB에서는 스네이크케이스를 사용합니다. 네이티브 SQL을 직접 작성할 때 주의가 필요합니다. 반면 `ClickRepository`의 JPQL은 **엔티티 필드명**(`c.clickNum`)을 사용합니다.

### 제약 조건 / 인덱스

| 항목 | 현황 |
|---|---|
| Primary Key | `click_id` |
| Unique | **없음** — `major` 중복 삽입 가능 |
| Foreign Key | 없음 |
| NOT NULL | `click_id` 외 **없음** (`@Column(nullable=false)` 미지정) |
| CHECK | 없음 (`click_num` 음수 허용) |
| 추가 인덱스 | 없음 (3행 테이블이므로 불필요) |
| 감사 컬럼 | `created_at` / `updated_at` **없음** |

### 생성되는 DDL (MySQL 기준, `create-drop`)

```sql
DROP TABLE IF EXISTS click_table;

CREATE TABLE click_table (
    click_id  BIGINT       NOT NULL AUTO_INCREMENT,
    major     VARCHAR(255),
    click_num INTEGER,
    PRIMARY KEY (click_id)
) ENGINE=InnoDB;
```

---

## 4. 시드 데이터

**소스**: `com.swhackathon.peggi.data.SeedData` — `@PostConstruct`로 애플리케이션 기동 직후 실행됩니다.

| `click_id` | `major` | `click_num` (초기값) |
|---|---|---|
| 1 | 정보통신학부 | 43 |
| 2 | 데이터과학부 | 31 |
| 3 | 컴퓨터학부 | 27 |

```java
@Component
@Transactional
public class SeedData {
    @PostConstruct
    public void init() { initClick(); }
    // clickRepository.save(click1 ~ click3)
}
```

> **⚠ ID가 삽입 순서에 종속됩니다.** `click_id`는 `AUTO_INCREMENT` 값이므로 `initClick()`의 `save()` 호출 순서가 곧 ID입니다. 프론트 `ClickBattle.jsx`의 `TEAMS_CONFIG`는 이 값을 `dbClickId: 1/2/3`으로 하드코딩하고 있어, **시드 순서를 바꾸면 화면의 학부와 점수가 뒤바뀝니다.**
>
> 또한 `SeedData`는 멱등하지 않습니다. `create-drop`이 아닌 환경(`update` 등)에서 재기동하면 같은 학부가 계속 누적 삽입됩니다.

---

## 5. 데이터소스 설정

| 항목 | `local` 프로파일 | `prod` 프로파일 |
|---|---|---|
| Driver | `org.h2.Driver` | `com.mysql.cj.jdbc.Driver` |
| URL | `jdbc:h2:tcp://localhost/~/suwonai` | `jdbc:mysql://ahnai1.suwon.ac.kr:5043/suwonai_database` |
| 접속 옵션 | — | `useSSL=false&serverTimezone=Asia/Seoul` |
| 사용자 | `sa` | `${PROD_SQL_USER}` |
| 비밀번호 | (빈 값) | `${PROD_SQL_PW}` |
| `ddl-auto` | `create-drop` | `create-drop` |
| `format_sql` | `true` | `false` |

의존성 (`build.gradle`):

```gradle
implementation 'org.springframework.boot:spring-boot-starter-data-jpa'
runtimeOnly   'com.mysql:mysql-connector-j'
implementation 'com.h2database:h2'
```

> **로컬 실행 시 주의**: H2 URL이 임베디드(`jdbc:h2:mem:` / `jdbc:h2:file:`)가 아닌 **TCP 서버 모드**입니다. 애플리케이션 기동 전에 H2 서버가 별도로 떠 있어야 하며, 없으면 커넥션 실패로 기동이 중단됩니다.
>
> ```bash
> java -cp h2*.jar org.h2.tools.Server -tcp
> ```
>
> 임베디드로 바꾸려면 `application-local.yml`의 URL을 `jdbc:h2:mem:suwonai;DB_CLOSE_DELAY=-1`로 변경하면 됩니다.

---

## 6. 데이터 수명주기 ⚠

**두 프로파일 모두 `ddl-auto: create-drop`입니다.**

```
애플리케이션 기동
  → Hibernate가 click_table DROP & CREATE
  → SeedData가 43 / 31 / 27 삽입
  → 서비스 중 클릭 누적
애플리케이션 종료
  → click_table DROP
```

즉 **운영 환경에서도 재배포·재시작마다 클릭 배틀 점수가 43/31/27로 초기화됩니다.** 해커톤 시연용으로는 의도된 동작일 수 있으나, 상시 운영한다면 다음 변경이 필요합니다.

1. `application-prod.yml`의 `ddl-auto`를 `validate`(권장) 또는 `none`으로 변경
2. 스키마를 마이그레이션 도구(Flyway/Liquibase)나 수동 DDL로 관리
3. `SeedData`를 멱등하게 수정 — 예: `if (clickRepository.count() == 0)` 가드 추가

---

## 7. 데이터 접근 경로

**소스**: `com.swhackathon.peggi.repository.ClickRepository`

| 메서드 | 쿼리 | 호출처 |
|---|---|---|
| `findAll()` | `SELECT ... FROM click_table` | `ClickService.getClickNum()` → `GET /click-num` |
| `findById(id)` | `SELECT ... WHERE click_id = ?` | `ClickService.incrementClick()` (증가 후 재조회) |
| `save(entity)` | `INSERT` | `SeedData.initClick()` |
| `incrementClickNum(id)` | 아래 커스텀 JPQL | `ClickService.incrementClick()` |

```java
@Modifying
@Query("UPDATE Click c SET c.clickNum = c.clickNum + 1 WHERE c.clickId = :clickId")
void incrementClickNum(@Param("clickId") Long clickId);
```

### 동시성 처리

클릭 증가는 애플리케이션 메모리에서 읽고 쓰는 대신 **DB에서 직접 `click_num + 1`을 수행**합니다. 따라서 lost update가 발생하지 않으며, 별도의 락이나 `@Version` 낙관적 잠금이 없어도 최종 카운트는 정확합니다.

다만 두 가지 주의점이 있습니다.

1. **증가와 조회가 분리되어 있습니다.** `incrementClickNum()` 직후의 `findById()`는 별개의 SELECT이므로, 동시 클릭 상황에서 브로드캐스트되는 값이 해당 요청의 증가분과 정확히 대응하지 않을 수 있습니다(더 나중 값이 나갈 수 있음). 최종 수렴값은 정확하므로 카운터 게임 용도로는 허용 가능합니다.

2. **`@Modifying`에 `clearAutomatically` / `flushAutomatically`가 없습니다.** 현재 흐름에서는 같은 트랜잭션 내에서 해당 엔티티를 미리 로드하지 않으므로 stale read가 발생하지 않습니다. 그러나 향후 `incrementClick()` 앞에 엔티티 조회 로직이 추가되면 **1차 캐시의 오래된 값이 반환될 수 있으므로**, 그때는 `@Modifying(clearAutomatically = true)`를 함께 지정해야 합니다.

---

## 8. 확장 시 고려사항

현재 스키마로는 아래 기능을 구현할 수 없습니다. 필요해지면 테이블 추가가 선행되어야 합니다.

| 하고 싶은 것 | 필요한 변경 |
|---|---|
| 사용자별 클릭 기여도 / 랭킹 | `user`, `click_log` 테이블 + 인증 도입 |
| 클릭 추이 그래프 (시간대별) | `click_log(click_id, created_at)` 이벤트 테이블 |
| 어뷰징 차단 (IP·세션 단위) | 클릭 주체 식별자 저장 + 서버측 rate limit 키 변경 |
| 챗봇 대화 이력 / 멀티턴 | `chat_session`, `chat_message` 테이블 |
| 건물·경로 데이터 관리 | `building`, `path_edge` 테이블 (현재 하드코딩) |
| 학과·교수진 CMS | `department`, `professor`, `curriculum` 테이블 (현재 프론트 정적 데이터) |

또한 현재 `major` 컬럼은 학부명을 문자열로 중복 저장하고 있습니다. 학부가 늘어난다면 `department` 테이블로 분리하고 `click_table`이 이를 FK로 참조하는 형태가 적절합니다.

---

## 참고 문서

- [SERVER_ARCHITECTURE.md](SERVER_ARCHITECTURE.md) — 서버 구조와 처리 흐름
- [API_SPEC.md](API_SPEC.md) — 엔드포인트 계약
