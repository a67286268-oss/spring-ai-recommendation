package com.stockflow.stockflow.springAi;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;

import java.util.List;

/**
 * 서버에서 미리 준비한 가상 발주 추천을 응답으로 만들고, 모델에 발주 근거를 설명해 달라고 요청한다.
 * 수량, 단위, 경고, 기본 설명의 원본은 이 클래스의 고정 데이터다.
 * 모델 응답 문자열은 {@code aiExplanation} 필드에만 넣는다.
 */
final class RecommendationService {

    private static final Logger log = LoggerFactory.getLogger(RecommendationService.class);
    private static final int QUANTITY = 24000;
    private static final String UNIT = "mL";
    private static final String DATA_SOURCE = "SYNTHETIC_STORE_HISTORY";
    private static final String REASON = "예정 입고일부터 3일간 예상 사용량과 안전재고를 반영하고, 시작 예상 재고를 차감한 뒤 발주 단위로 올림";
    private static final List<String> WARNINGS = List.of("예정 입고일 전 품절 위험이 있습니다.");
    private static final String DEFAULT_EXPLANATION = "예상 사용량과 안전재고를 기준으로 우유 24,000mL 추가 발주를 권장합니다.";

    private final ChatModel chatModel;

    /**
     * 추천 설명에 사용할 모델을 받는다. 연결 설정에 따라 같은 서비스로 실제 Gemini 또는
     * 로컬 모의 HTTP 서버를 호출할 수 있다.
     *
     * @param chatModel Spring AI가 구성한 채팅 모델
     */
    RecommendationService(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    /**
     * 고정 입력과 설명 작성 지시를 프롬프트로 만들어 모델에 보낸다.
     * 모델 호출이 실패하거나 모델이 공백만 반환하면 {@code aiExplanation}을 {@code null}로 두고,
     * 호출자가 응답의 기본 설명을 사용할 수 있게 한다.
     *
     * @return 서버가 제공한 추천 값과 선택적인 AI 설명
     */
    RecommendationResponse recommend() {
        // 프롬프트에 설명 작성 지시와 근거를 함께 제공한다. 응답의 수량과 경고는 아래에서 서버 값으로 채운다.
        String prompt = """
                다음 서버 산정 결과를 바탕으로 점주에게 발주 근거와 경고를 한국어 한 문장으로 설명하세요.
                수량과 단위를 그대로 유지하고, 주어진 데이터에 없는 사실이나 새로운 발주량을 제안하지 마세요.
                품목: 우유
                추천 수량: %d %s
                데이터 출처: %s
                근거: %s
                경고: %s
                기본 설명: %s
                """.formatted(QUANTITY, UNIT, DATA_SOURCE, REASON, WARNINGS.getFirst(), DEFAULT_EXPLANATION);

        String explanation = null;
        try {
            // call(String)은 응답이 도착할 때까지 현재 스레드에서 기다린 뒤 모델의 답변 텍스트를 돌려준다.
            // 인증 헤더와 OpenAI 호환 HTTP 요청은 Spring AI의 모델 구현이 구성한다.
            String text = chatModel.call(prompt);
            if (text != null && !text.isBlank()) {
                explanation = text.strip();
            }
        } catch (RuntimeException exception) {
            // 제공자 오류 메시지에는 요청 정보가 포함될 수 있어 유형만 기록한다.
            log.warn("AI 설명 호출 실패 ({}). 기본 설명을 반환합니다.", exception.getClass().getSimpleName());
        }

        return new RecommendationResponse(QUANTITY, UNIT, DATA_SOURCE, WARNINGS, DEFAULT_EXPLANATION, explanation);
    }

    /**
     * 콘솔에 JSON으로 표시할 추천 결과다.
     *
     * @param recommendedQuantity 서버가 정한 추천 수량
     * @param unit 추천 수량의 단위
     * @param dataSource 추천에 사용한 데이터의 출처
     * @param warnings 서버가 정한 발주 관련 경고
     * @param defaultExplanation 모델 상태와 관계없이 제공하는 기본 설명
     * @param aiExplanation 모델이 생성한 설명. 호출 실패 또는 빈 응답이면 {@code null}
     */
    record RecommendationResponse(int recommendedQuantity, String unit, String dataSource, List<String> warnings,
                                  String defaultExplanation, String aiExplanation) {
    }
}
