package com.stockflow.stockflow.springAi;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.SpringApplication;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 Spring AI 채팅 모델을 로컬 모의 HTTP 서버에 연결해 정상 응답과 실패 시 대체 응답을 검증한다.
 * 테스트가 HTTP 요청을 직접 받기 때문에 모델 ID, 인증 헤더, 프롬프트와 요청 횟수도 검사할 수 있다.
 */
class RecommendationSpikeTests {

    private static final Logger log = LoggerFactory.getLogger(RecommendationSpikeTests.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(2);
    private static final Duration SERVER_DELAY = Duration.ofSeconds(5);

    @Test
    void explainsTheSameRecommendationTwice() throws IOException {
        String explanation = "3일간 예상 사용량과 안전재고를 반영하고 입고 전 품절 위험을 고려해 24,000mL를 권장합니다.";
        verify("정상 응답", 200, explanation, Duration.ZERO, 2);
    }

    @Test
    void keepsRecommendationWhenModelTimesOut() throws IOException {
        verify("타임아웃", 200, "늦은 응답", SERVER_DELAY, 1);
    }

    @Test
    void keepsRecommendationWhenModelReturnsAnError() throws IOException {
        verify("호출 오류", 503, "", Duration.ZERO, 1);
    }

    @Test
    void keepsRecommendationWhenModelReturnsBlankText() throws IOException {
        verify("빈 응답", 200, "   ", Duration.ZERO, 1);
    }

    /**
     * 해당 시나리오의 HTTP 응답을 만들어 실제 모델 호출 경로에 전달한다.
     *
     * @param scenario 결과 로그에 표시할 시나리오 이름
     * @param status 모의 서버가 반환할 HTTP 상태 코드
     * @param content HTTP 200 응답에 넣을 모델의 답변 텍스트
     * @param responseDelay 모의 서버가 응답을 보내기 전에 기다릴 시간
     * @param expectedCalls 서버에서 관찰할 HTTP 요청 수
     * @throws IOException 모의 서버를 시작할 수 없는 경우
     */
    private void verify(String scenario, int status, String content, Duration responseDelay, int expectedCalls)
            throws IOException {
        var requests = new CopyOnWriteArrayList<ModelRequest>();
        // 포트 번호 0은 운영체제가 빈 포트를 선택하게 한다. 테스트마다 충돌 없이 서버를 띄울 수 있다.
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var executor = Executors.newSingleThreadExecutor();
        server.setExecutor(executor);
        server.createContext("/v1beta/openai/chat/completions", exchange -> {
            try (exchange) {
                requests.add(new ModelRequest(
                        exchange.getRequestMethod(),
                        exchange.getRequestHeaders().getFirst("Authorization"),
                        new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                if (!responseDelay.isZero()) {
                    try {
                        Thread.sleep(responseDelay);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                String json = status == 200 ? """
                        {"id":"local","object":"chat.completion","created":1,"model":"local-model",
                         "choices":[{"index":0,"message":{"role":"assistant","content":"%s"},"finish_reason":"stop"}]}
                        """.formatted(content) : """
                        {"error":{"message":"synthetic service unavailable"}}
                        """;
                byte[] body = json.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();

        // 명령줄 설정으로 spike의 모델 주소와 키를 덮어쓴다. 이 테스트의 HTTP 요청은 로컬에서 처리된다.
        try (var context = SpringApplication.run(DemoApplication.class,
                "--spring.profiles.active=spike",
                "--spring.main.banner-mode=off",
                "--spring.ai.openai.api-key=local-placeholder",
                "--spring.ai.openai.base-url=http://127.0.0.1:" + server.getAddress().getPort() + "/v1beta/openai",
                "--spring.ai.openai.chat.model=local-model",
                "--spring.ai.openai.timeout=" + TIMEOUT.toMillis() + "ms")) {
            var service = new RecommendationService(context.getBean(ChatModel.class));
            for (int call = 0; call < expectedCalls; call++) {
                long started = System.nanoTime();
                var response = service.recommend();
                Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

                // 모델 응답과 별개로 모든 시나리오에서 서버 추천 값이 유지되는지 먼저 검사한다.
                assertThat(response.recommendedQuantity()).isEqualTo(24000);
                assertThat(response.unit()).isEqualTo("mL");
                assertThat(response.dataSource()).isEqualTo("SYNTHETIC_STORE_HISTORY");
                assertThat(response.warnings()).containsExactly("예정 입고일 전 품절 위험이 있습니다.");
                assertThat(response.defaultExplanation())
                        .isEqualTo("예상 사용량과 안전재고를 기준으로 우유 24,000mL 추가 발주를 권장합니다.");
                if (status == 200 && !content.isBlank() && responseDelay.isZero()) {
                    assertThat(response.aiExplanation()).isEqualTo(content);
                } else {
                    assertThat(response.aiExplanation()).isNull();
                }
                if (!responseDelay.isZero()) {
                    // 예외를 직접 던지는 대신, 5초 뒤 응답할 서버를 실제로 호출해 2초 타임아웃을 확인한다.
                    assertThat(elapsed).isGreaterThanOrEqualTo(TIMEOUT.minusMillis(100)).isLessThan(SERVER_DELAY);
                }
                log.info("{} {}회차 ({} ms, AI 설명={})", scenario, call + 1, elapsed.toMillis(),
                        response.aiExplanation());
            }
            // 실패 케이스의 기대 요청 수는 1이다. 자동 재시도가 발생하면 이 단언이 실패한다.
            assertThat(requests).hasSize(expectedCalls).allSatisfy(request -> {
                assertThat(request.method()).isEqualTo("POST");
                assertThat(request.authorization()).isEqualTo("Bearer local-placeholder");
                assertThat(request.body()).contains("local-model", "24000 mL", "예정 입고일 전 품절 위험");
            });
            if (expectedCalls == 2) {
                assertThat(requests.getFirst().body()).isEqualTo(requests.getLast().body());
            }
        } finally {
            server.stop(0);
            executor.shutdownNow();
        }
    }

    private record ModelRequest(String method, String authorization, String body) {
    }
}
