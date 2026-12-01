# SERVER ARCHITECTURE

> `sw-hackathon-backend` (Gradle artifact: `peggi`) 서버 아키텍처 문서
> 기준 커밋: `a8eaf81` · 작성일: 2026-09-16

---

## 1. 개요

수원대학교 지능형SW융합대학 소개 웹사이트의 백엔드입니다. 사이트 콘텐츠(학과·교수진·커리큘럼)는 대부분 프론트엔드에 정적으로 내장되어 있고, **서버가 담당하는 도메인은 3개뿐**입니다.

| 도메인 | 서버 역할 | 상태 저장 |
|---|---|---|
| 학부 대항 클릭 배틀 | 카운터 증가 + 전체 브로드캐스트 | DB (`click_table`) |
| LLM 챗봇 | OpenRouter API 프록시 | 없음 (stateless) |
| 캠퍼스 길찾기 (수벅수벅) | 건물 간 도보 시간 조회 | 없음 (인메모리 상수 그래프) |

### 기술 스택

| 항목 | 값 |
|---|---|
| Framework | Spring Boot 3.4.5 |
| Language | Java 17 (Gradle toolchain) |
| Build | Gradle Wrapper 8.13 |
| Web | Spring MVC (`spring-boot-starter-web`, 내장 Tomcat) |
| Reactive | Spring WebFlux — **`WebClient`/`Mono` 용도로만 사용**, 서버 런타임 아님 |
| Realtime | Spring WebSocket + STOMP (In-Memory Simple Broker) |
| Persistence | Spring Data JPA / Hibernate |
| DB | H2 (local), MySQL (prod) |
| External LLM | OpenRouter → 기본 `anthropic/claude-haiku-5.5`(`OPENROUTER_MODEL`로 변경), 사이트 내용을 담은 시스템 프롬프트 포함 |
| Boilerplate | Lombok |
| Port | `5041` |

> **주의**: `spring-boot-starter-web`과 `spring-boot-starter-webflux`가 동시에 의존성에 존재합니다. 이 경우 Spring Boot는 **MVC(Tomcat)를 우선**하므로 서버는 서블릿 스택에서 동작합니다. WebFlux는 `RouteService`의 `WebClient`와 반환 타입 `Mono`를 위해서만 쓰입니다.

---

## 2. 시스템 구성도

```mermaid
graph TD
    B["브라우저 · React SPA"]

    subgraph EDGE["Edge (nginx 추정)"]
        N["suwonai.2jang.dev<br/>suwonai-backend.2jang.dev"]
    end

    subgraph APP["Spring Boot :5041 (Tomcat)"]
        CC["ClickController"]
        RC["RouteController"]
        SC["SuwonNaviController"]
        CS["ClickService"]
        RS["RouteService"]
        SS["SuwonNaviService<br/>인메모리 그래프 K25"]
        RL["ClickRateLimiter"]
        BR["SimpleBroker /topic"]
        SD["SeedData @PostConstruct"]
    end

    DB[("H2 / MySQL<br/>click_table")]
    OR["OpenRouter API"]

    B -->|HTTPS REST| N
    B -->|WSS STOMP| N
    N --> CC
    N --> RC
    N --> SC
    CC --> CS
    RC --> RS
    SC --> SS
    CS --> RL
    CS --> DB
    SD --> DB
    CC --> BR
    BR -->|/topic/clicks 브로드캐스트| B
    RS -->|WebClient SSE| OR
```

---

## 3. 패키지 구조

```
com.swhackathon.peggi
├── PeggiApplication.java        # @SpringBootApplication 진입점
│
├── config/
│   ├── WebSocketConfig.java     # STOMP 엔드포인트 + 브로커 설정
│   ├── SecurityConfig.java      # ⚠ 이름과 달리 Spring Security 아님 — CORS 전용
│   ├── WebClientConfig.java     # WebClient 싱글톤 빈
│   └── ClickRateLimiter.java    # ⚠ config 패키지지만 @Service (런타임 상태 보유)
│
├── controller/                  # HTTP / STOMP 엔드포인트
│   ├── ClickController.java
│   ├── RouteController.java
│   └── SuwonNaviController.java
│
├── service/                     # 비즈니스 로직
│   ├── ClickService.java
│   ├── RouteService.java
│   └── SuwonNaviService.java
│
├── domain/Click.java            # 유일한 JPA 엔티티
├── repository/ClickRepository.java
├── dto/                         # 요청·응답 모델 8종
├── exception/RateLimitExceededException.java
└── data/SeedData.java           # 기동 시 클릭 카운터 3행 삽입
```

### 레이어 규칙

`Controller → Service → Repository → DB` 의 단방향 3계층입니다. 다만 두 가지 관례 이탈이 있습니다.

- `ClickService.getClickNum()`이 엔티티→DTO 변환을 직접 수행 (매퍼 계층 없음)
- `SuwonNaviService.calculatePathTime()`이 `ResponseEntity<Object>`를 반환 — **서비스 계층이 HTTP 관심사를 알고 있으며** 컨트롤러는 단순 위임만 합니다.

---

## 4. 설정 및 프로파일

### 파일 구성

```
src/main/resources/
├── application.yml              # 공통 설정 + 두 프로파일 파일을 무조건 import
└── yml/
    ├── application-local.yml    # on-profile: local
    └── application-prod.yml     # on-profile: prod
```

`application.yml`이 `spring.config.import`로 local/prod yml을 **둘 다 로드**하되, 각 파일 내부의 `spring.config.activate.on-profile`로 실제 적용 여부가 결정됩니다.

### 프로파일별 차이

| 항목 | `local` | `prod` |
|---|---|---|
| DataSource | H2 TCP `jdbc:h2:tcp://localhost/~/suwonai` | MySQL `ahnai1.suwon.ac.kr:5043/suwonai_database` |
| 계정 | `sa` / (빈 값) | `${PROD_SQL_USER}` / `${PROD_SQL_PW}` |
| `ddl-auto` | `create-drop` | `create-drop` ⚠ |
| `format_sql` | `true` | `false` |
| `email.config.baseUrl` | `http://localhost:5041` | `${PROD_URL}` |

두 프로파일 모두 `optional:file:.env[.properties]`를 import하므로 시크릿은 `.env` 파일로 주입합니다 (`.gitignore` 등록됨).

> **⚠ 운영 데이터 소실**: `prod`의 `ddl-auto`가 `create-drop`이라 재시작마다 스키마가 재생성되고 `SeedData`가 초기값을 다시 심습니다. 클릭 배틀 누적 점수는 배포마다 리셋됩니다. → [DB_SCHEMA.md](DB_SCHEMA.md)

### 시크릿

| 키 | 용도 | 저장소 내 기본값 |
|---|---|---|
| `openrouter.api.key` | OpenRouter Bearer 토큰 | `your_openrouter_api_key` (플레이스홀더) |
| `PROD_SQL_USER` / `PROD_SQL_PW` | 운영 MySQL 자격증명 | 환경변수 |
| `PROD_URL` | 운영 베이스 URL | 환경변수 |

실제 키는 커밋되어 있지 않습니다 (커밋 `45b22b6 키 제거`).

---

## 5. 주요 컴포넌트

### 5.1 WebSocketConfig

```java
config.enableSimpleBroker("/topic");              // 브로드캐스트 목적지
config.setApplicationDestinationPrefixes("/app"); // 클라이언트 → 서버 접두사
registry.addEndpoint("/ws-click")
        .setAllowedOriginPatterns("*");           // ⚠ 모든 오리진 허용
```

- **In-Memory Simple Broker**를 사용합니다. 외부 브로커(RabbitMQ/ActiveMQ)가 없으므로 **서버 인스턴스 간 메시지 공유가 불가능**합니다.
- SockJS 폴백 미설정. 클라이언트는 네이티브 WebSocket(`@stomp/stompjs`의 `brokerURL`)으로 직접 연결합니다.
- STOMP 핸드셰이크는 `*` 오리진을 허용하는 반면 REST는 단일 오리진만 허용해 **정책이 불일치**합니다.

### 5.2 SecurityConfig (실제로는 CORS 설정)

Spring Security 의존성은 없습니다. 이 클래스는 `WebMvcConfigurer.addCorsMappings`만 구현합니다.

```java
registry.addMapping("/**")
        .allowedOrigins("https://suwonai.2jang.dev")
        .allowedMethods("GET","POST","PUT","PATCH","DELETE","OPTIONS")
        .allowedHeaders("*");
```

- `http://localhost:5173`을 허용하던 블록은 **주석 처리**되어 있어, 로컬 프론트가 `http://localhost:5041`을 직접 호출하면 CORS에 차단됩니다.
- `allowCredentials`는 현재 설정에서 빠져 있습니다.
- **인증·인가는 전혀 없습니다.** 모든 엔드포인트가 공개입니다.

### 5.3 ClickRateLimiter

```java
Map<Long, RequestCounter> clickRequestMap = new ConcurrentHashMap<>();
// RequestCounter: synchronized allowRequest(), 1초 고정 윈도우, 상한 20회
```

| 특성 | 내용 |
|---|---|
| 키 | `clickId` (= 학부 ID) |
| 범위 | **전역** — 사용자·세션·IP 단위 아님 |
| 알고리즘 | 고정 윈도우 (sliding window 아님) |
| 상한 | 초당 20회 |
| 초과 시 | `RateLimitExceededException` throw |

> **⚠ 설계상 충돌**: 학부당 초당 20회가 *전체 사용자 합산* 한도입니다. 동시 접속자가 늘수록 대부분의 클릭이 버려집니다. 또한 `ClickService`의 예외 메시지는 "1초당 10회"로 실제 상한(20)과 불일치합니다.

### 5.4 WebClientConfig

`WebClient.builder().build()` 기본 인스턴스 하나를 빈으로 등록합니다. 타임아웃·커넥션 풀·재시도·버퍼 크기 커스터마이징은 없습니다.

### 5.5 SuwonNaviService

인스턴스 초기화 블록에서 **300개의 `addEdge()` 호출**로 무방향 가중 그래프를 메모리에 구성합니다.

- 노드 25개, 간선 300개 = `C(25,2)` → **완전 그래프(K₂₅)**. 모든 건물 쌍에 직접 간선이 존재합니다.
- 따라서 `calculatePathTime()`은 경로 탐색 알고리즘 없이 `graph.get(from).get(to)` **단일 조회**만 수행하며, 유효한 식별자 쌍이면 항상 성공합니다.
- 자기 자신으로의 간선은 없으므로 `from == to`이면 400을 반환합니다.
- 기동 후 쓰기가 없어 실질적으로 읽기 전용이며 스레드 안전합니다.

---

## 6. 요청 처리 흐름

### 6.1 클릭 배틀 (WebSocket)

```mermaid
sequenceDiagram
    participant C as 클라이언트 A
    participant O as 다른 구독자들
    participant CC as ClickController
    participant CS as ClickService
    participant RL as ClickRateLimiter
    participant DB as click_table
    participant BR as SimpleBroker

    C->>CC: SEND /app/click {clickId:1}
    CC->>CS: incrementClick(1)
    CS->>RL: tryAcquire(1)
    alt 한도 내 (초당 20회 미만)
        RL-->>CS: true
        CS->>DB: UPDATE click_table SET click_num = click_num + 1
        CS->>DB: SELECT ... WHERE click_id = 1
        DB-->>CS: Click{clickId, clickNum}
        CS-->>CC: Click
        CC->>BR: convertAndSend("/topic/clicks", ClickMessage)
        BR-->>C: MESSAGE {clickId, clickNum}
        BR-->>O: MESSAGE {clickId, clickNum}
    else 한도 초과
        RL-->>CS: false
        CS--xCC: RateLimitExceededException
        Note over CC,C: ⚠ @MessageExceptionHandler 없음<br/>클라이언트는 아무 응답도 못 받음
    end
```

**동시성 참고**: `UPDATE ... SET click_num = click_num + 1`은 DB 레벨에서 원자적이지만, 뒤이은 `findById()`는 **별도의 읽기**입니다. 동시 클릭 시 브로드캐스트되는 값이 해당 요청이 증가시킨 값과 정확히 일치하지 않을 수 있습니다(더 나중 값이 나갈 수 있음). 최종 수렴값은 정확하므로 카운터 게임 용도로는 허용 가능한 수준입니다.

### 6.2 챗봇 (REST → 외부 LLM)

```mermaid
sequenceDiagram
    participant C as 클라이언트
    participant RC as RouteController
    participant RS as RouteService
    participant OR as OpenRouter

    C->>RC: POST /route/stream {question}
    RC->>RS: streamFromLlm(request)
    RS->>OR: POST /chat/completions (stream:true)

    alt 스트리밍 성공
        loop SSE 청크
            OR-->>RS: data: {choices[0].delta.content}
        end
        Note over RS: ⚠ reduce("", String::concat)<br/>전체 청크를 하나로 합침
        RS-->>RC: Mono&lt;String&gt; (완성된 전체 문자열)
    else 스트리밍 실패
        RS->>OR: POST /chat/completions (stream:false) — 폴백
        OR-->>RS: {choices[0].message.content}
        RS-->>RC: Mono&lt;String&gt;
    end

    RC-->>C: 응답 (produces: text/event-stream)
```

> **⚠ 스트리밍이 실제로 동작하지 않음**: 컨트롤러가 `produces = TEXT_EVENT_STREAM_VALUE`를 선언하지만 반환 타입이 `Flux`가 아닌 `Mono<String>`이고, 서비스가 `.reduce("", String::concat)`로 모든 청크를 합친 뒤 한 번에 방출합니다. **클라이언트는 LLM 응답이 완전히 끝날 때까지 아무것도 받지 못합니다.** 프론트엔드도 본문을 전부 읽은 뒤 25ms/글자 타자기 효과를 적용하므로, 체감 스트리밍은 순수한 클라이언트 측 연출입니다.
>
> 부수 효과로 MVC + `text/event-stream` + `Mono` 조합에서는 응답 본문에 SSE `data:` 접두사가 붙을 수 있어, 실제 페이로드 형식은 런타임 확인이 필요합니다.

### 6.3 길찾기 (REST, 인메모리)

```
GET /suwon-navi?buildings=engineering1&buildings=backGate
  → SuwonNaviController.getPathTime(List<String>)
  → SuwonNaviService.calculatePathTime()
        from = buildings.get(0);   ⚠ 크기 검증 없음
        to   = buildings.get(1);
        time = graph.get(from).get(to)
  → 200 {"distance": 6}
  → 400 {"message": "... 경로를 찾을 수 없습니다."}
```

> **⚠ 입력 검증 누락**: 파라미터를 1개만 보내면 `buildings.get(1)`에서 `IndexOutOfBoundsException` → 500이 발생합니다.

---

## 7. 상태 및 동시성 요약

| 상태 | 위치 | 생명주기 | 수평 확장 시 문제 |
|---|---|---|---|
| 클릭 카운터 | DB `click_table` | 재시작 시 초기화 (`create-drop`) | 공유되므로 OK |
| Rate limit 카운터 | `ClickRateLimiter` 인메모리 Map | 프로세스 수명 | 인스턴스별 분리 → 실질 한도 N배 |
| WebSocket 세션·구독 | SimpleBroker 인메모리 | 프로세스 수명 | **인스턴스 간 브로드캐스트 불가** |
| 건물 그래프 | `SuwonNaviService` 상수 | 프로세스 수명 | 읽기 전용, 문제 없음 |
| 챗봇 대화 이력 | 없음 (매 요청 단발) | — | stateless, 문제 없음 |

**현재 아키텍처는 단일 인스턴스 전용입니다.** 확장하려면 최소한 (1) 외부 STOMP 브로커, (2) 분산 rate limiter(Redis 등)가 필요합니다.

---

## 8. 배포

- 프론트: `https://suwonai.2jang.dev`
- 백엔드: `https://suwonai-backend.2jang.dev` → `:5041`
- 상태 모니터링: `https://status.2jang.dev`
- 커밋 이력(`5bbd67b remove cors why? I will use nginx`)상 **nginx가 TLS 종료 및 리버스 프록시**를 담당하는 것으로 보입니다. nginx 설정은 이 저장소에 포함되어 있지 않습니다.
- WebSocket은 `wss://suwonai-backend.2jang.dev/ws-click`로 접속하므로 nginx에 `Upgrade` / `Connection` 헤더 프록시 설정이 필요합니다.

---

## 9. 알려진 제약 및 개선 후보

| # | 항목 | 영향 | 위치 |
|---|---|---|---|
| 1 | `/route/stream`이 실제로 스트리밍하지 않음 | 챗봇 첫 응답 지연 | `RouteService.streamFromLlm()` |
| 2 | Rate limit이 사용자별이 아닌 학부별 전역 | 동시 접속 시 클릭 대량 유실 | `ClickRateLimiter.tryAcquire()` |
| 3 | STOMP 예외 핸들러 부재 | 한도 초과가 조용히 무시됨 | `ClickController.handleClick()` |
| 4 | `prod`의 `ddl-auto: create-drop` | 재시작마다 점수 초기화 | `application-prod.yml` |
| 5 | CORS 단일 오리진 + localhost 주석 처리 | 로컬 개발 차단 | `SecurityConfig` |
| 6 | `buildings` 파라미터 크기 미검증 | 500 에러 | `SuwonNaviService.calculatePathTime()` |
| 7 | 인증·인가 전무 | 클릭 카운터 임의 조작 가능 | 전역 |
| 8 | 테스트가 `contextLoads()` 하나뿐 | 회귀 검출 불가 | `src/test` |
| 9 | 그래프가 소스코드 하드코딩 | 건물 추가 시 재배포 필요 | `SuwonNaviService` 초기화 블록 |
| 10 | `ChatToLlmResponse` DTO 미사용 | 데드 코드 | `dto/ChatToLlmResponse.java` |

---

## 참고 문서

- [API_SPEC.md](API_SPEC.md) — 엔드포인트 계약
- [DB_SCHEMA.md](DB_SCHEMA.md) — 데이터 모델
