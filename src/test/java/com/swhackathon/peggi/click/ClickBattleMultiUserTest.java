package com.swhackathon.peggi.click;

import com.swhackathon.peggi.config.ClickRateLimiter;
import com.swhackathon.peggi.domain.Click;
import com.swhackathon.peggi.dto.ClickErrorMessage;
import com.swhackathon.peggi.dto.ClickMessage;
import com.swhackathon.peggi.repository.ClickRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 여러 사용자가 동시에 클릭하는 상황을 실제 WebSocket 연결로 검증한다.
 *
 * <p>검증 대상:
 * <ul>
 *   <li>정상 범위의 클릭이 유실되지 않는가</li>
 *   <li>거절된 클릭이 보낸 사람에게 전달되는가</li>
 *   <li>한 사람의 과도한 클릭이 다른 사람을 막지 않는가 (회귀 방지)</li>
 *   <li>브로드캐스트된 점수와 서버(DB) 점수가 일치하는가</li>
 * </ul>
 *
 * <p>테스트끼리 간섭하지 않도록 대상 학부를 분리하고, 측정 전에 이전 테스트의
 * 비동기 처리가 끝날 때까지 기다린다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ClickBattleMultiUserTest {

    private static final long FLOOD_TARGET = 1L;      // 한도 초과 시나리오 전용
    private static final long BROADCAST_TARGET = 2L;  // 브로드캐스트 일치 확인 전용
    private static final long CONCURRENCY_TARGET = 3L; // 동시 클릭 유실 확인 전용

    private static final Duration SETTLE_TIMEOUT = Duration.ofSeconds(10);

    @LocalServerPort
    private int port;

    @Autowired
    private ClickRepository clickRepository;

    private WebSocketStompClient stompClient;
    private final List<TestClient> openClients = new ArrayList<>();

    @BeforeEach
    void setUp() throws InterruptedException {
        stompClient = new WebSocketStompClient(new StandardWebSocketClient());
        stompClient.setMessageConverter(new MappingJackson2MessageConverter());
        quiesce();
    }

    @AfterEach
    void tearDown() {
        openClients.forEach(client -> {
            if (client.session.isConnected()) {
                client.session.disconnect();
            }
        });
        openClients.clear();
    }

    @Test
    @DisplayName("여러 사용자가 동시에 클릭해도 정상 범위의 클릭은 유실되지 않는다")
    void concurrentClicksAreNotLost() throws Exception {
        int users = 5;
        int clicksPerUser = 10;   // 세션당 한도(25) 이내
        int baseline = currentClickNum(CONCURRENCY_TARGET);

        List<TestClient> clients = new ArrayList<>();
        for (int i = 0; i < users; i++) {
            clients.add(connect());
        }

        for (TestClient client : clients) {
            for (int i = 0; i < clicksPerUser; i++) {
                client.click(CONCURRENCY_TARGET);
            }
        }

        int expected = baseline + (users * clicksPerUser);
        assertThat(awaitClickNum(CONCURRENCY_TARGET, expected))
                .as("%d명이 각각 %d회씩 누른 클릭은 모두 반영되어야 한다", users, clicksPerUser)
                .isEqualTo(expected);

        for (TestClient client : clients) {
            assertThat(client.errors)
                    .as("한도 이내의 클릭은 거절되지 않아야 한다")
                    .isEmpty();
        }
    }

    @Test
    @DisplayName("브로드캐스트로 받은 점수가 서버 DB 점수와 일치한다")
    void broadcastScoreMatchesServerScore() throws Exception {
        TestClient client = connect();
        int clicks = 5;
        int expected = currentClickNum(BROADCAST_TARGET) + clicks;

        for (int i = 0; i < clicks; i++) {
            client.click(BROADCAST_TARGET);
        }

        assertThat(awaitClickNum(BROADCAST_TARGET, expected)).isEqualTo(expected);

        // 해당 학부로 들어온 마지막 브로드캐스트 값을 찾는다.
        ClickMessage last = null;
        Instant deadline = Instant.now().plusSeconds(3);
        while (Instant.now().isBefore(deadline)) {
            ClickMessage message = client.broadcasts.poll(300, TimeUnit.MILLISECONDS);
            if (message == null) {
                break;
            }
            if (message.getClickId() == BROADCAST_TARGET) {
                last = message;
            }
        }

        assertThat(last).as("브로드캐스트를 받아야 한다").isNotNull();
        assertThat(last.getClickNum())
                .as("화면에 표시되는 마지막 점수는 서버 점수와 같아야 한다")
                .isEqualTo(expected);
    }

    @Test
    @DisplayName("한도를 넘긴 클릭은 거절되고 보낸 사람에게 알림이 간다")
    void rejectedClicksAreReportedToSender() throws Exception {
        TestClient client = connect();

        int burst = ClickRateLimiter.MAX_CLICKS_PER_SECOND * 3;
        for (int i = 0; i < burst; i++) {
            client.click(FLOOD_TARGET);
        }

        ClickErrorMessage error = client.errors.poll(SETTLE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);

        assertThat(error).as("거절 사실을 클라이언트가 알 수 있어야 한다").isNotNull();
        assertThat(error.getCode()).isEqualTo("RATE_LIMITED");
        assertThat(error.getClickId())
                .as("어느 학부의 클릭이 거절됐는지 알려야 한다")
                .isEqualTo(FLOOD_TARGET);
    }

    @Test
    @DisplayName("한 사용자가 한도를 모두 써도 다른 사용자의 클릭은 막히지 않는다")
    void heavyUserDoesNotBlockOthers() throws Exception {
        TestClient flooder = connect();
        TestClient normalUser = connect();

        // 같은 학부를 대상으로 한 명이 한도를 초과해 퍼붓는다.
        int burst = ClickRateLimiter.MAX_CLICKS_PER_SECOND * 3;
        for (int i = 0; i < burst; i++) {
            flooder.click(FLOOD_TARGET);
        }

        // 그 사이 다른 사용자가 평범하게 클릭한다.
        int normalClicks = 5;
        for (int i = 0; i < normalClicks; i++) {
            normalUser.click(FLOOD_TARGET);
            Thread.sleep(20);
        }

        assertThat(flooder.errors.poll(SETTLE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS))
                .as("퍼붓는 쪽은 제한에 걸려야 한다")
                .isNotNull();

        // 핵심 회귀 검증: 이전에는 학부 단위 전역 제한이라 이 사용자까지 막혔다.
        assertThat(normalUser.errors.poll(1, TimeUnit.SECONDS))
                .as("정상 사용자는 다른 사람의 과도한 클릭에 영향을 받지 않아야 한다")
                .isNull();
    }

    @Test
    @DisplayName("존재하지 않는 학부 ID는 오류로 알려준다")
    void unknownClickIdIsReported() throws Exception {
        TestClient client = connect();

        client.click(9999L);

        ClickErrorMessage error = client.errors.poll(SETTLE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);

        assertThat(error).isNotNull();
        assertThat(error.getCode()).isEqualTo("UNKNOWN_CLICK_ID");
    }

    // --- helpers -------------------------------------------------------

    private TestClient connect() throws Exception {
        StompSession session = stompClient
                .connectAsync("ws://localhost:" + port + "/ws-click", new StompSessionHandlerAdapter() {})
                .get(5, TimeUnit.SECONDS);

        TestClient client = new TestClient(session);
        session.subscribe("/topic/clicks", handler(ClickMessage.class, client.broadcasts));
        session.subscribe("/user/queue/errors", handler(ClickErrorMessage.class, client.errors));

        // 구독 등록이 서버에 반영될 시간을 준다.
        Thread.sleep(200);

        openClients.add(client);
        return client;
    }

    private <T> StompFrameHandler handler(Class<T> type, BlockingQueue<T> sink) {
        return new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return type;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                sink.add(type.cast(payload));
            }
        };
    }

    private int currentClickNum(long clickId) {
        return clickRepository.findById(clickId).map(Click::getClickNum).orElse(0);
    }

    /**
     * 앞선 테스트가 보낸 클릭이 아직 처리 중일 수 있다.
     * 점수가 일정 시간 변하지 않을 때까지 기다린 뒤 측정을 시작한다.
     */
    private void quiesce() throws InterruptedException {
        Instant deadline = Instant.now().plusSeconds(5);
        int previous = -1;
        int stableRounds = 0;
        while (Instant.now().isBefore(deadline) && stableRounds < 3) {
            int snapshot = clickRepository.findAll().stream()
                    .mapToInt(click -> click.getClickNum() == null ? 0 : click.getClickNum())
                    .sum();
            stableRounds = (snapshot == previous) ? stableRounds + 1 : 0;
            previous = snapshot;
            Thread.sleep(150);
        }
    }

    /** 비동기 처리가 끝날 때까지 기다렸다가 최종 값을 돌려준다. */
    private int awaitClickNum(long clickId, int expected) throws InterruptedException {
        Instant deadline = Instant.now().plus(SETTLE_TIMEOUT);
        int actual = currentClickNum(clickId);
        while (actual != expected && Instant.now().isBefore(deadline)) {
            Thread.sleep(100);
            actual = currentClickNum(clickId);
        }
        return actual;
    }

    private static class TestClient {
        final StompSession session;
        final BlockingQueue<ClickMessage> broadcasts = new LinkedBlockingQueue<>();
        final BlockingQueue<ClickErrorMessage> errors = new LinkedBlockingQueue<>();

        TestClient(StompSession session) {
            this.session = session;
        }

        void click(long clickId) {
            ClickMessage message = new ClickMessage();
            message.setClickId(clickId);
            session.send("/app/click", message);
        }
    }
}
