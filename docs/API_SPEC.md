# API SPEC

> `sw-hackathon-backend` 엔드포인트 계약 문서
> 기준 커밋: `a8eaf81` · 작성일: 2026-09-16
> 원본 Postman 문서: https://documenter.getpostman.com/view/29676859/2sB2qUo57h

---

## 1. 공통 사항

| 항목 | 값 |
|---|---|
| Base URL (local) | `http://localhost:5041` |
| Base URL (prod) | `https://suwonai-backend.2jang.dev` |
| WebSocket (local) | `ws://localhost:5041/ws-click` |
| WebSocket (prod) | `wss://suwonai-backend.2jang.dev/ws-click` |
| 인증 | **없음** — 모든 엔드포인트 공개 |
| 요청 Content-Type | `application/json` (POST) |
| 버저닝 | 없음 (`/v1` 등 접두사 미사용) |

### CORS

`SecurityConfig`가 `/**`에 대해 아래 정책을 적용합니다.

| 항목 | 값 |
|---|---|
| `allowedOrigins` | `https://suwonai.2jang.dev` **단일** |
| `allowedMethods` | `GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `OPTIONS` |
| `allowedHeaders` | `*` |
| `allowCredentials` | 미설정 (기본값 false) |

> **⚠ 로컬 개발 시 차단됨**: `http://localhost:5173`을 허용하던 블록이 주석 처리되어 있습니다. 프론트를 로컬에서 띄우고 `http://localhost:5041`을 직접 호출하면 브라우저가 CORS로 차단합니다. 해결하려면 `SecurityConfig`의 주석을 해제하거나 Vite 프록시를 사용해야 합니다.
>
> WebSocket 핸드셰이크(`/ws-click`)는 `setAllowedOriginPatterns("*")`로 **모든 오리진을 허용**하므로 REST와 정책이 다릅니다.

### 공통 에러 응답

전역 `@ControllerAdvice`가 없으므로, 아래 `ErrorResponse`는 **`/suwon-navi`에서만** 명시적으로 반환됩니다. 그 외 예외는 Spring 기본 에러 포맷(`timestamp`, `status`, `error`, `path`)으로 나갑니다.

```json
{ "message": "engineering1 → unknownBuilding 경로를 찾을 수 없습니다." }
```

---

## 2. 엔드포인트 요약

| 메서드 | 경로 | 용도 | 컨트롤러 |
|---|---|---|---|
| `GET` | `/click-num` | 학부별 클릭 수 초기값 조회 | `ClickController` |
| `POST` | `/route/stream` | LLM 챗봇 질의응답 | `RouteController` |
| `GET` | `/suwon-navi/colleges` | 건물 식별자 목록 조회 | `SuwonNaviController` |
| `GET` | `/suwon-navi` | 두 건물 간 도보 시간 조회 | `SuwonNaviController` |
| `STOMP` | `/ws-click` → `/app/click` | 클릭 수 증가 | `ClickController` |
| `STOMP` | `/topic/clicks` | 클릭 수 브로드캐스트 (구독) | `ClickController` |

---

## 3. REST API 상세

### 3.1 `GET /click-num`

학부별 클릭 카운터의 **현재 값 전체**를 반환합니다. 클릭 배틀 페이지 진입 시 1회 호출해 초기 점수를 채우는 용도입니다.

**요청** — 파라미터 없음

**응답** `200 OK` · `List<ClickResponse>`

```json
[
  { "clinkId": 1, "major": "정보통신학부", "clickNum": 43 },
  { "clinkId": 2, "major": "데이터과학부", "clickNum": 31 },
  { "clinkId": 3, "major": "컴퓨터학부",   "clickNum": 27 }
]
```

| 필드 | 타입 | 설명 |
|---|---|---|
| `clinkId` | `Long` | 학부 ID. **`clickId`의 오타이나 프론트가 이 철자에 의존 중** |
| `major` | `String` | 학부명 |
| `clickNum` | `Integer` | 누적 클릭 수 |

> **⚠ 필드명 불일치**: 같은 리소스인데 REST 응답은 `clinkId`, WebSocket 메시지는 `clickId`입니다. 프론트 `ClickBattle.jsx`가 `item.clinkId`로 읽고 있어, 수정 시 양쪽을 함께 변경해야 합니다.

**클라이언트 호출 위치**
- `src/pages/ClickBattle.jsx` — 초기 점수 로딩
- `src/widgets/layout/ChatbotUI.jsx` — `testConnection()` 헬스체크 용도로 재사용

---

### 3.2 `POST /route/stream`

사이트 내용을 정리한 시스템 프롬프트(`resources/chatbot/system-prompt.txt`)와 함께 질문을 OpenRouter에 전달하고 답변 텍스트를 반환합니다. 모델은 `openrouter.api.model`(환경 변수 `OPENROUTER_MODEL`, 기본 `anthropic/claude-haiku-5.5`), 추론 강도는 `openrouter.api.reasoning-effort`(`OPENROUTER_REASONING_EFFORT`, 기본 `low`)로 정합니다.

**요청**

```http
POST /route/stream
Content-Type: application/json
```

```json
{ "question": "컴퓨터SW 졸업요건 알려줘" }
```

| 필드 | 타입 | 필수 | 설명 |
|---|---|---|---|
| `question` | `String` | ✅ | 사용자 질문. 길이 제한·검증 없음 |

**응답** `200 OK` · 선언된 Content-Type `text/event-stream`

응답 본문은 **LLM 답변 전문(plain text)** 입니다. JSON 래퍼가 없습니다.

```
안녕하세요! 컴퓨터SW 학과의 졸업 요건은 다음과 같습니다. ...
```

> **⚠ 이름과 달리 스트리밍이 아닙니다.** `RouteService`가 OpenRouter의 SSE 청크를 `.reduce("", String::concat)`으로 전부 합친 뒤 `Mono<String>` 하나로 방출합니다. 클라이언트는 LLM 생성이 끝날 때까지 아무것도 받지 못합니다. 프론트의 한 글자씩 출력되는 효과는 본문을 모두 받은 뒤 적용하는 클라이언트 측 타자기 애니메이션(25ms/글자)입니다.
>
> 또한 Spring MVC에서 `produces = text/event-stream` + `Mono` 조합은 본문에 SSE `data:` 접두사를 붙일 수 있습니다. 실제 페이로드 형식은 런타임에서 확인이 필요합니다.

**서버 동작 순서**
1. `stream: true`로 OpenRouter 호출 → SSE 청크의 `choices[0].delta.content` 누적
2. `[DONE]` 수신 시 종료, 앞뒤 공백 제거
3. 1단계 실패 시 `stream: false`로 **자동 폴백** → `choices[0].message.content` 사용

**에러**

| 상황 | 결과 |
|---|---|
| OpenRouter 4xx/5xx | 스트리밍 실패 → 비스트리밍 폴백 시도 → 둘 다 실패 시 `500` |
| API 키 미설정/무효 | OpenRouter가 401 → 위와 동일 경로 |
| 청크 파싱 실패 | 해당 청크만 건너뜀 (`onErrorContinue`), 요청은 계속 진행 |

**미사용 DTO**: `ChatToLlmResponse { llmResponse }`는 정의만 되어 있고 어디서도 참조되지 않습니다. 다만 프론트가 응답을 `JSON.parse` 후 `json.llmResponse`를 찾는 코드를 남겨 두고 있어(실패 시 원문 사용), 과거 계약의 잔재로 보입니다.

**클라이언트 호출 위치**: `src/widgets/layout/ChatbotUI.jsx` → `ApiClient.streamChat()` (최대 3회 재시도)

---

### 3.3 `GET /suwon-navi/colleges`

길찾기에서 사용 가능한 **건물 식별자 25개**를 반환합니다.

**응답** `200 OK` · `CollegeResponse`

```json
{
  "college": ["mainGate", "humanitiesCollege", "gym", "...", "unionHall"]
}
```

| 필드 | 타입 | 설명 |
|---|---|---|
| `college` | `List<String>` | 건물 식별자 배열 (고정 25개) |

> 값은 `SuwonNaviService.getColleges()`에 하드코딩되어 있습니다. 현재 프론트는 이 엔드포인트를 호출하지 않고 `src/data/buildings.js`의 자체 목록을 사용합니다 (§5 참조).

---

### 3.4 `GET /suwon-navi`

두 건물 사이의 **예상 도보 시간(분)** 을 반환합니다.

**요청**

```http
GET /suwon-navi?buildings=engineering1&buildings=backGate
```

| 파라미터 | 타입 | 필수 | 설명 |
|---|---|---|---|
| `buildings` | `List<String>` | ✅ | 건물 식별자. **정확히 2개** 필요. `buildings=A&buildings=B` 또는 `buildings=A,B` 모두 허용 |

**응답** `200 OK` · `SuwonNaviResponse`

```json
{ "distance": 6 }
```

| 필드 | 타입 | 설명 |
|---|---|---|
| `distance` | `int` | **도보 소요 시간(분)**. 필드명은 거리이나 실제 의미는 시간 |

**에러**

| 상황 | 상태 | 응답 |
|---|---|---|
| 알 수 없는 식별자, 또는 `from == to` | `400` | `{ "message": "A → B 경로를 찾을 수 없습니다." }` |
| `buildings` 파라미터 1개만 전달 | `500` ⚠ | `IndexOutOfBoundsException` (검증 누락) |
| `buildings` 파라미터 누락 | `400` | Spring 기본 `MissingServletRequestParameterException` |

**경로 계산 방식**: 25개 노드 전부가 서로 직접 연결된 **완전 그래프(K₂₅, 간선 300개)** 가 소스코드에 하드코딩되어 있습니다. 다익스트라 등 탐색 알고리즘 없이 인접 맵 단일 조회로 답합니다. 유효한 식별자 쌍이면 항상 값이 존재합니다.

**직선거리는 서버가 계산하지 않습니다.** 프론트(`PathFinderPage.jsx`)가 지도 이미지의 건물 폴리곤 중심 좌표로 픽셀 거리를 구한 뒤, "인문사회융합대학 ↔ 글로벌인재대학 = 840m" 기준으로 스케일을 역산해 미터값을 산출합니다.

**클라이언트 호출 위치**: `src/pages/PathFinderPage.jsx` → `calculatePath()`

---

## 4. WebSocket (STOMP)

### 4.1 연결 정보

| 항목 | 값 |
|---|---|
| 핸드셰이크 엔드포인트 | `/ws-click` |
| 프로토콜 | 네이티브 WebSocket + STOMP (**SockJS 폴백 없음**) |
| 오리진 정책 | `*` (전체 허용) |
| 브로커 | In-Memory Simple Broker |
| 애플리케이션 접두사 | `/app` |
| 브로커 접두사 | `/topic` |

클라이언트 설정 (`@stomp/stompjs`):

```js
new Client({
  brokerURL: 'wss://suwonai-backend.2jang.dev/ws-click',
  reconnectDelay: 5000,
  heartbeatIncoming: 4000,
  heartbeatOutgoing: 4000,
});
```

### 4.2 클라이언트 → 서버 : `SEND /app/click`

해당 학부의 클릭 수를 1 증가시킵니다.

```json
{ "clickId": 1 }
```

| 필드 | 타입 | 필수 | 설명 |
|---|---|---|---|
| `clickId` | `Long` | ✅ | 학부 ID (1 · 2 · 3) |
| `clickNum` | `Integer` | ✖ | 요청에서는 무시됨 (서버가 DB 값으로 결정) |

**증가폭은 항상 1입니다.** 프론트의 피버 모드는 증가값을 키우는 대신 **같은 메시지를 2번 발행**하는 방식이라 rate limit을 2배 빠르게 소진합니다.

### 4.3 서버 → 클라이언트 : `SUBSCRIBE /topic/clicks`

클릭이 반영될 때마다 **해당 학부 1건**의 갱신 결과가 전체 구독자에게 브로드캐스트됩니다.

```json
{ "clickId": 1, "clickNum": 44 }
```

| 필드 | 타입 | 설명 |
|---|---|---|
| `clickId` | `Long` | 갱신된 학부 ID |
| `clickNum` | `Integer` | 갱신 후 누적 클릭 수 (절대값) |

클라이언트는 이 값을 **덮어쓰기**로 반영해야 합니다 (증분이 아님).

### 4.4 에러 처리

| 상황 | 현재 동작 |
|---|---|
| Rate limit 초과 (학부당 20회/초) | `RateLimitExceededException` 발생 → **`@MessageExceptionHandler`가 없어 클라이언트에 아무 응답도 가지 않음** ⚠ |
| 존재하지 않는 `clickId` | `findById().orElseThrow()` → `NoSuchElementException`, 마찬가지로 조용히 소실 |

클라이언트 입장에서 두 경우 모두 "브로드캐스트가 오지 않음"으로만 관측됩니다.

---

## 5. 건물 식별자 레퍼런스

백엔드 `getColleges()`와 프론트 `src/data/buildings.js`의 식별자 25개는 **완전히 일치**합니다 (검증 완료). `kr_name`과 지도 폴리곤 좌표는 프론트에만 존재합니다.

| id* | 식별자 | 한글명 |
|---|---|---|
| 0 | `mainGate` | 수원대 정문 |
| 1 | `humanitiesCollege` | 인문사회융합대학 |
| 2 | `gym` | 체육관 |
| 3 | `futureInnovationCenter` | 미래혁신관 |
| 4 | `innovationEngineeringCollege` | 혁신공과대학 |
| 5 | `advancedScienceInstitute` | 고운첨단과학기술연구원 |
| 6 | `engineering1` | 제1공학관 |
| 7 | `engineering2` | 제2공학관 |
| 8 | `engineering3` | 제3공학관 |
| 9 | `engineering4` | 제4공학관 |
| 10 | `sculptureHall` | 조형관 |
| 11 | `designArtCollege` | 디자인앤아트대학 |
| 12 | `aceCenter` | ACE교육관 |
| 13 | `swFusionCollege` | 지능형SW융합대학 |
| 14 | `lifeCareScienceCollege` | 라이프케어사이언스대학 |
| 15 | `socialCollege` | 사회관 |
| 16 | `musicCollege` | 음악대학 |
| 17 | `amarensHall` | 아마렌스홀 |
| 18 | `dormitory` | 기숙사 |
| 19 | `globalManagement` | 경영공학대학 |
| 20 | `globalTalentCollege` | 글로벌인재대학 |
| 21 | `administrationBuilding` | 대학본부 |
| 22 | `backGate` | 수원대 후문 |
| 23 | `centralLibrary` | 중앙도서관 |
| 24 | `unionHall` | 학생회관 |

\* `id`는 프론트 `buildings.js` 전용 값입니다. API는 문자열 식별자만 사용합니다.

---

## 6. 학부 ID 레퍼런스

| `clickId` | 학부명 | 프론트 team key | 초기값 |
|---|---|---|---|
| 1 | 정보통신학부 | `ict` | 43 |
| 2 | 데이터과학부 | `data` | 31 |
| 3 | 컴퓨터학부 | `computer` | 27 |

ID는 `SeedData`의 **INSERT 순서에 의존하는 `AUTO_INCREMENT` 값**이며, 프론트 `TEAMS_CONFIG`에 `dbClickId`로 하드코딩되어 있습니다. 시드 순서를 바꾸면 프론트 매핑이 깨집니다.

---

## 7. 클라이언트 연동 맵

| 프론트 파일 | 호출 대상 | 로컬(5173)에서의 대상 |
|---|---|---|
| `src/pages/ClickBattle.jsx` | `GET /click-num`, `WS /ws-click` | `http://localhost:5041` |
| `src/pages/PathFinderPage.jsx` | `GET /suwon-navi` | `http://localhost:5041` |
| `src/widgets/layout/ChatbotUI.jsx` | `POST /route/stream`, `GET /click-num` | ⚠ **`https://suwonai-backend.2jang.dev`** (운영) |

> **⚠ 로컬 개발 시 챗봇만 운영 서버를 호출합니다.** `ChatbotUI.jsx`의 `getApiUrl()`은 hostname이 localhost일 때도 운영 도메인을 반환하도록 작성되어 있어, 다른 두 화면과 동작이 다릅니다. URL이 3개 파일에 각각 하드코딩되어 있고 `.env`/`import.meta.env`를 전혀 쓰지 않는 점도 함께 정리 대상입니다.

---

## 8. 계약 관련 알려진 이슈

| # | 이슈 | 영향 |
|---|---|---|
| 1 | `/route/stream`이 스트리밍하지 않음 | 첫 글자까지 수 초 대기 |
| 2 | `ClickResponse.clinkId` 오타 | REST·WS 필드명 불일치, 양쪽 동시 수정 필요 |
| 3 | Rate limit 초과가 무응답 | 클라이언트가 유실을 감지할 수 없음 |
| 4 | `SuwonNaviResponse.distance`가 실제로는 "분" | 필드명 오해 소지 |
| 5 | `buildings` 파라미터 개수 미검증 | 500 에러 |
| 6 | `/suwon-navi/colleges` 미사용 | 프론트가 자체 목록 사용, 두 소스가 갈릴 위험 |
| 7 | `ChatToLlmResponse` 데드 코드 | 계약 혼동 |
| 8 | 전역 예외 핸들러 부재 | 에러 응답 포맷이 엔드포인트마다 다름 |

---

## 참고 문서

- [SERVER_ARCHITECTURE.md](SERVER_ARCHITECTURE.md) — 서버 구조와 처리 흐름
- [DB_SCHEMA.md](DB_SCHEMA.md) — 데이터 모델
