package com.stockflow.stockflow.springAi;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;

/**
 * <code>recommendationSpike</code> Gradle 작업이 실행하는 발주 추천 검증 프로그램이다.
 * Spring Boot가 <code>spike</code> 프로필의 설정과 Spring AI 스타터를 읽어
 * {@link ChatModel} 빈을 만든다. 이 빈을 추천 서비스에 전달하면 서비스가 공통 인터페이스를 통해
 * Gemini의 OpenAI 호환 API에 설명을 요청할 수 있다.
 *
 * <p>동일한 가상 입력을 두 번 사용해 모델 설명과 소요 시간을 콘솔에서 비교할 수 있다.
 * 두 회차가 끝나면 애플리케이션 컨텍스트를 닫고 종료한다.
 */
@SpringBootApplication
public class DemoApplication {

    private static final Logger log = LoggerFactory.getLogger(DemoApplication.class);

    /**
     * 애플리케이션 컨텍스트를 시작하고, 각 회차의 추천 결과를 읽기 쉬운 JSON으로 기록한다.
     *
     * @param args 활성 프로필 등 Spring Boot에 전달할 명령줄 인수
     */
    public static void main(String[] args) {
        try (var context = SpringApplication.run(DemoApplication.class, args)) {
            // Spring이 설정을 적용해 만든 모델을 가져오고, 이를 사용하는 추천 서비스만 직접 생성한다.
            var service = new RecommendationService(context.getBean(ChatModel.class));
            var writer = JsonMapper.builder().build().writerWithDefaultPrettyPrinter();
            for (int attempt = 1; attempt <= 2; attempt++) {
                // Spring 초기화와 JSON 출력 시간은 제외하고, 프롬프트 작성부터 추천 응답 생성까지 잰다.
                long started = System.nanoTime();
                var response = service.recommend();
                long elapsedMillis = Duration.ofNanos(System.nanoTime() - started).toMillis();
                log.info("발주 추천 {}회차 ({} ms)\n{}", attempt, elapsedMillis, writer.writeValueAsString(response));
            }
        }
    }
}
