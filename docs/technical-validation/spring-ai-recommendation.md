# Spring AI 발주 추천 설명 기술검증

## 목표와 범위

별도 Spring Boot 샘플에서 서버가 준비한 발주 추천의 근거를 Spring AI로 설명한다. 모델 호출이 실패해도 점주가 추천 수량, 단위, 경고, 기본 설명을 확인할 수 있는지 검증한다. 샘플은 가상의 고정
입력을 사용한다. 추천 수식 구현과 StockFlow 연동은 후속 작업 범위다.

## 샘플 및 검증 환경

| 항목               | 설정 또는 기록                                                                                                                                                                                                                                                                                                                                                           |
|--------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 샘플 위치          | (https://github.com/a67286268-oss/spring-ai-recommendation). 실행 코드, 프로필 설정, 테스트가 있다.                                                                                                                                                                                                                                                                      |
| Spring Boot · Java | Spring Boot `4.1.1`, Java `21`                                                                                                                                                                                                                                                                                                                                           |
| Spring AI          | BOM `org.springframework.ai:spring-ai-bom:2.0.3`, 모델 스타터 `org.springframework.ai:spring-ai-starter-model-openai`                                                                                                                                                                                                                                                    |
| 웹 · 테스트 의존성 | `spring-boot-starter-webmvc`, `spring-boot-starter-webmvc-test` 등 기존 프로젝트 의존성을 사용한다. 샘플은 CLI로 실행하고 테스트 대역은 JDK의 `HttpServer`를 사용한다.                                                                                                                                                                                                   |
| 모델 설정          | 기본 `application.yaml`의 `spring.ai.model.chat=none`을 [`application-spike.yaml`](../../src/main/resources/application-spike.yaml)에서 `openai`로 덮어써 `ChatModel`을 활성화한다. `recommendationSpike`는 `spike` 프로필을 활성화한다. 이 프로필은 `spring.ai.openai.base-url`과 `spring.ai.openai.chat.model`로 Gemini 호환 API의 `gemini-3.5-flash-lite`를 지정한다. |
| 타임아웃           | `spike` 프로필에 OpenAI Java SDK의 HTTP 요청 타임아웃인 `spring.ai.openai.timeout=15s`를 설정한다. 로컬 모의 서버 테스트는 이 값을 `2s`로 덮어쓰고, 타임아웃 시나리오에서 서버 응답을 5초 지연한다.                                                                                                                                                                      |
| 재시도             | `spike` 프로필의 `spring.ai.openai.max-retries=0`으로 SDK 자동 재시도를 끈다. 로컬 테스트에서는 프로필 값을 그대로 사용하며 각 실패 시나리오에서 모의 서버가 받은 HTTP 요청이 한 건인지 확인한다.                                                                                                                                                                        |
| 자격 증명          | `SPRING_AI_OPENAI_APIKEY`를 실행 프로세스의 환경 변수로 제공한다.                                                                                                                                                                                                                                                                                                        |
| 검증 환경          | 2026년 12월 2일 16:53~17:38(KST), Windows 빌드 26200, Amazon Corretto `21.0.12.1`, Gradle Wrapper `9.9.2`                                                                                                                                                                                                                                                                |

## 고정 추천 입력

다음은 가상의 매장 이력을 바탕으로 서버가 산정했다고 가정한 테스트 데이터다. 정상 호출과 세 가지 실패 재현에 같은 입력을 사용한다.

```json
{
  "itemName": "우유",
  "recommendedQuantity": 24000,
  "unit": "mL",
  "dataSource": "SYNTHETIC_STORE_HISTORY",
  "reason": "예정 입고일부터 3일간 예상 사용량과 안전재고를 반영하고, 시작 예상 재고를 차감한 뒤 발주 단위로 올림",
  "warnings": [
    "예정 입고일 전 품절 위험이 있습니다."
  ],
  "defaultExplanation": "예상 사용량과 안전재고를 기준으로 우유 24,000mL 추가 발주를 권장합니다."
}
```

## 응답 예시

### 정상 응답 기대 예시

서버가 고정 입력을 응답에 옮기고 모델 응답은 `aiExplanation`에 담는다. 설명 문장은 달라질 수 있으므로 동일 입력을 반복했을 때 문자열의 완전 일치보다 수량·단위·경고 유지와 설명의 근거 일치 여부를
확인한다.

```json
{
  "recommendedQuantity": 24000,
  "unit": "mL",
  "dataSource": "SYNTHETIC_STORE_HISTORY",
  "warnings": [
    "예정 입고일 전 품절 위험이 있습니다."
  ],
  "defaultExplanation": "예상 사용량과 안전재고를 기준으로 우유 24,000mL 추가 발주를 권장합니다.",
  "aiExplanation": "예정 입고일부터 3일간 사용할 양에 안전재고를 더하고, 입고일에 남을 것으로 예상되는 재고를 뺀 뒤 발주 단위에 맞춰 24,000mL를 권장합니다. 입고 전에는 우유가 부족할 수 있습니다."
}
```

### 세 가지 실패의 공통 기대 응답

```json
{
  "recommendedQuantity": 24000,
  "unit": "mL",
  "dataSource": "SYNTHETIC_STORE_HISTORY",
  "warnings": [
    "예정 입고일 전 품절 위험이 있습니다."
  ],
  "defaultExplanation": "예상 사용량과 안전재고를 기준으로 우유 24,000mL 추가 발주를 권장합니다.",
  "aiExplanation": null
}
```

## 실행 및 재현 절차

`gradlew.bat`가 있는 저장소 루트에서 실행한다. JDK 21을 설치하고 설치 경로를 `JAVA_HOME`으로 지정한다. 첫 실행에서 Gradle Wrapper와 의존성을 내려받으려면 네트워크
연결이 필요하다.

### 1. Spring에서 실제 Gemini로 두 번 호출

저장소 루트에서 다음 블록을 PowerShell에 붙여넣는다. 현재 셸에 키가 있으면 재사용하고, 없으면 입력을 화면에 표시하지 않고 받는다. 현재 검증 PC에서 `JAVA_HOME`이 비어 있으면 설치된
Corretto 21을 찾아 사용한다.

```powershell
chcp.com 65001 | Out-Null
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)
$OutputEncoding = [Console]::OutputEncoding
if (-not $env:JAVA_HOME) {
    $jdk21 = 'C:\Program Files\Amazon Corretto\jdk21.0.12_12'
    if (Test-Path (Join-Path $jdk21 'bin\java.exe')) { $env:JAVA_HOME = $jdk21 }
}
if ([string]::IsNullOrWhiteSpace($env:SPRING_AI_OPENAI_APIKEY)) {
    $env:SPRING_AI_OPENAI_APIKEY = [System.Net.NetworkCredential]::new(
        '', (Read-Host 'Gemini API 키 입력' -AsSecureString)
    ).Password.Trim()
}
.\gradlew.bat --console=plain recommendationSpike
```

`발주 추천 1회차`와 `발주 추천 2회차` 아래에 각각 소요 시간과 JSON이 나온다. 두 응답에서 수량 `24000`, 단위 `mL`, 데이터 출처, 경고, 기본 설명이 기대값과 같은지 확인한다.
`aiExplanation`은 서버의 수량과 단위를 유지하고, 발주 근거와 입고 전 품절 위험을 설명해야 한다. 문구는 회차마다 달라질 수 있다.

### 2. 키 없이 로컬에서 정상 경로와 세 가지 실패 재현

```powershell
chcp.com 65001 | Out-Null
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)
$OutputEncoding = [Console]::OutputEncoding
if (-not $env:JAVA_HOME) {
    $jdk21 = 'C:\Program Files\Amazon Corretto\jdk21.0.12_12'
    if (Test-Path (Join-Path $jdk21 'bin\java.exe')) { $env:JAVA_HOME = $jdk21 }
}
.\gradlew.bat --console=plain test --tests '*RecommendationSpikeTests' --rerun-tasks --info
```

콘솔의 테스트 출력에서 `정상 응답 1회차`, `정상 응답 2회차`, `타임아웃`, `호출 오류`, `빈 응답`을 찾는다. 실패 세 줄의 `AI 설명=null`과 마지막 `BUILD SUCCESSFUL`을 확인한다.
테스트는 각 응답의 수량·단위·출처·경고·기본 설명도 기대값과 비교한다. 브라우저에서는 `build/reports/tests/test/index.html`에서 케이스별 결과와 로그를 볼 수 있다.

## 검증 결과

| 실행 구분                       | 시나리오  | 재현 조건                                                                    | 기대값                                         | 실제 결과 및 근거                                                                                                                                                                             |
|---------------------------------|-----------|------------------------------------------------------------------------------|------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 실제 Gemini · PowerShell        | API 연결  | Gemini 호환 API에 직접 `Reply with OK.` 요청                                 | 응답 텍스트 도착                               | 사용자 확인 완료. `gemini-3.5-flash-lite`가 `OK.`를 반환했다.                                                                                                                                 |
| 실제 Gemini · Spring AI         | 정상 설명 | `recommendationSpike`로 고정 입력 두 번 호출                                 | 입력에 근거한 설명 생성, 서버 값 유지          | 완료 조건 충족. 두 회차에서 수량 `24000`, 단위 `mL`, 출처, 경고 및 기본 설명이 입력과 일치했다. 모델 설명에는 발주 근거와 입고 전 품절 위험이 모두 포함됐다. 소요 시간은 1,729ms와 800ms였다. |
| 로컬 모의 HTTP 서버 · Spring AI | 정상 설명 | `explainsTheSameRecommendationTwice`                                         | 동일 요청 두 번 전송, 모의 설명과 서버 값 유지 | 통과. 두 호출에서 고정 서버 값과 모의 설명을 반환했다. 각각 809ms, 6ms가 걸렸다.                                                                                                              |
| 로컬 모의 HTTP 서버 · Spring AI | 타임아웃  | `keepsRecommendationWhenModelTimesOut`에서 한도 2초, 서버 지연 5초           | `aiExplanation=null`, 서버 값 유지             | 통과. 호출이 2,014ms 만에 끝났고 재시도 없이 기본 설명을 반환했다.                                                                                                                            |
| 로컬 모의 HTTP 서버 · Spring AI | 호출 오류 | `keepsRecommendationWhenModelReturnsAnError`에서 HTTP 503 반환               | `aiExplanation=null`, 서버 값 유지             | 통과. 19ms 만에 기본 설명을 반환했다.                                                                                                                                                         |
| 로컬 모의 HTTP 서버 · Spring AI | 빈 응답   | `keepsRecommendationWhenModelReturnsBlankText`에서 HTTP 200과 공백 설명 반환 | `aiExplanation=null`, 서버 값 유지             | 통과. 6ms 만에 공백을 빈 설명으로 처리하고 기본 설명을 반환했다.                                                                                                                              |

### 실제 Gemini 설명

2026년 12월 2일 17:38 (KST)에 `gemini-3.5-flash-lite`를 두 번 호출했다. 두 JSON 응답의 서버 필드는 정상 응답 기대 예시와 일치했다. 아래는 각 응답의
`aiExplanation` 원문이다.

| 회차 | 소요 시간 | 모델 설명                                                                                                                                                                       |
|------|----------:|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 1    |   1,729ms | 예정 입고일부터 3일간 예상 사용량과 안전재고를 반영하고 시작 예상 재고를 차감한 뒤 발주 단위로 올린 결과 예정 입고일 전 품절 위험이 있어 우유 24000 mL 추가 발주를 권장합니다.  |
| 2    |     800ms | 예정 입고일부터 3일간 예상 사용량과 안전재고를 반영하고 시작 예상 재고를 차감한 뒤 발주 단위로 올린 결과, 예정 입고일 전 품절 위험이 있어 우유 24000 mL 추가 발주를 권장합니다. |

두 설명 모두 3일간 예상 사용량, 안전재고, 시작 예상 재고 차감, 발주 단위 올림을 언급했다. 두 문장 모두 “올린 결과” 바로 뒤에 품절 위험을 배치해, 발주 단위 올림이 품절 위험의 원인처럼 읽힐 수 있다.
고정 입력에서 발주량 산정 근거와 입고 전 품절 경고는 각각 주어진다.

### 로컬 모의 HTTP 서버 재실행

Gradle 실행 진입점에서도 로컬 모의 서버를 향해 두 번 호출하고 소요 시간과 추천 JSON이 출력되는 것을 확인했다. 공유용 실행 예시와 결과에는 가상의 매장 데이터만 사용했으며 API 키 값은 포함하지
않았다.

2026년 12월 2일 16시 59분 (KST)에 사용자가 PowerShell에서 같은 로컬 테스트를 재실행했다. 생성된 XML 보고서에서 4건 통과, 실패 0건을 확인했다. 정상 두 회차는 858ms와 2ms였고,
타임아웃은 2,006ms, HTTP 503은 24ms, 공백 응답은 6ms에 각각 기본 설명을 반환했다.

세 실패 테스트는 각각 `aiExplanation=null`과 함께 수량 `24000`, 단위 `mL`, 출처 `SYNTHETIC_STORE_HISTORY`, 입고 전 품절 경고, 기본 설명이 고정 입력과 정확히
일치하는지 검사했다. 모의 서버가 받은 HTTP 요청도 시나리오별 한 건이었다. 타임아웃 테스트는 한도 2초를 설정한 SDK로 응답을 5초 늦추는 서버에 실제 HTTP 요청을 보냈다.

2026년 12월 2일 17:45 (KST) 최종 점검에서 문서의 로컬 테스트 명령을 다시 실행했다. 테스트 4건과 `bootJar`가 통과했고, 문서의 입력·정상·실패 JSON 예시 세 개도 정상적으로 파싱됐다.

기본 `local` 환경에서 기존 `StockflowApplicationTests.contextLoads`는 빈 `db/data.sql`을 읽다가 실패했다. 시드 데이터를 넣을 테이블이 아직 없어 초기화 스크립트에
`SELECT 1;`을 추가했다. 2026년 12월 2일 17:46 (KST)에 로컬 H2에서 전체 테스트 5건과 `bootJar`가 통과했다.

2026년 12월 3일 리뷰 확인에서 전체 테스트 5건과 `bootJar`가 다시 통과했다. `spike` 프로필을 사용한 모의 테스트에서 2초로 덮어쓴 타임아웃은 2,005ms에 기본 설명을 반환했다. 타임아웃,
HTTP 503, 공백 응답에서 모의 서버가 받은 요청은 각각 한 건이었다. 실제 Gemini 호출 결과는 위 12월 2일 실행 기록이다.

## 본 서비스 적용안과 남은 제약

- StockFlow의 발주 추천 결과를 먼저 구성한다. Spring AI가 설명을 반환하면 `aiExplanation`에 담고, 호출이 실패하거나 설명이 비어 있으면 `null`을 반환한다. 추천 수량과 기본
  설명은 계속 사용할 수 있게 한다.
- 추천 설명에 필요한 데이터만 모델에 전달한다. 적용 전 설명의 수량·단위·경고가 서버 값과 일치하는지 검증하는 방식과 화면에서 기본 설명을 표시하는 조건을 정한다.
- 본 서비스 적용 전에는 입력을 다양하게 바꿔 응답 시간과 설명 품질을 평가한다. 발주량 산정 근거와 품절 경고의 인과관계를 모델이 임의로 연결하지 않도록 설명 방식도 검증한다.
