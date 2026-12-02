# REST API 설계서

## 공통 응답

StockFlow의 JSON REST 응답은 `ApiResponse<T>` 형식을 사용한다. 응답의 Content-Type은 `application/json`이며, 실제 HTTP 상태 코드와 본문의 `status`는 같다.

| 필드 | JSON 타입 | 성공 | 실패 |
|---|---|---|---|
| `status` | 정수 | 실제 HTTP 상태 코드 | 실제 HTTP 상태 코드 |
| `code` | 문자열 | `SUCCESS` | 공개 오류 코드 |
| `message` | 문자열 | 사용자에게 표시할 메시지 | 내부 정보가 없는 공개 메시지 |
| `data` | Endpoint가 정의하는 JSON 값 또는 null | Endpoint별 스키마. 반환 데이터가 없고 본문이 허용되면 null | null |
| `errors` | 배열 | 빈 배열 | 입력 필드 오류가 없으면 빈 배열. 필드 오류가 있으면 아래 객체 배열 |
| `traceId` | 문자열 | 서버가 부여한 비어 있지 않은 요청 추적 ID | 같은 규칙 적용 |

여섯 필드는 항상 포함한다. `data`만 null을 허용한다. `errors[]`의 모든 필드는 필수이며 null을 허용하지 않는다.

| 필드 | JSON 타입 | 계약 |
|---|---|---|
| `field` | 문자열 | 요청 필드 경로. 중첩 필드는 `items[0].quantity`처럼 표시 |
| `code` | 문자열 | 공개 필드 오류 코드 `REQUIRED`, `INVALID_FORMAT`, `OUT_OF_RANGE`, `INVALID_VALUE` |
| `message` | 문자열 | 해당 필드의 공개 오류 메시지. 거절된 원본 값은 포함하지 않음 |

### 성공 상태

| HTTP 상태 | 사용 기준 |
|---|---|
| `200` | 조회 또는 동기 처리가 성공하고 응답 본문을 반환함 |
| `201` | 요청으로 리소스가 생성됨 |
| `202` | 요청을 접수했고 처리 완료는 아직 확인되지 않음 |
| `204` | 처리가 성공했고 응답 본문을 보내지 않음 |

### 공통 오류

| HTTP 상태 | 오류 코드 | 기본 메시지 | 발생 조건 |
|---|---|---|---|
| `400` | `INVALID_REQUEST` | 요청 형식이 올바르지 않습니다. | JSON 파싱 실패, 필수 요청 요소 누락 또는 요청 타입 변환 실패 |
| `400` | `VALIDATION_FAILED` | 입력값을 확인해 주세요. | 요청을 해석했으나 입력 제약을 위반함. 확인한 필드 오류는 `errors`에 포함 |
| `401` | `UNAUTHENTICATED` | 로그인이 필요합니다. | 인증이 필요한 API에서 로그인 정보가 없거나 만료·무효 상태임 |
| `403` | `ACCESS_DENIED` | 접근 권한이 없습니다. | 요청이 API의 인가 또는 보안 정책을 통과하지 못함 |
| `404` | `RESOURCE_NOT_FOUND` | 요청한 대상을 찾을 수 없습니다. | API 경로나 요청 대상이 존재하지 않음 |
| `409` | `CONFLICT` | 현재 상태에서 요청을 처리할 수 없습니다. | 중복 또는 현재 리소스 상태와 충돌함 |
| `500` | `INTERNAL_ERROR` | 요청을 처리하는 중 오류가 발생했습니다. | 분류할 수 없는 서버 내부 예외가 발생함 |

충돌이나 입력 오류를 프런트엔드가 다르게 처리해야 하면 개별 API가 공개 오류 코드를 추가로 정의한다. 브라우저 API 호출은 `message`로 오류를 판별하지 않는다.

### 예시

**201 생성 성공**

```json
{"status":201,"code":"SUCCESS","message":"등록했습니다.","data":{"id":42},"errors":[],"traceId":"req-example-01"}
```

**403 인가 실패**

```json
{"status":403,"code":"ACCESS_DENIED","message":"접근 권한이 없습니다.","data":null,"errors":[],"traceId":"req-example-02"}
```

**400 필드 검증 실패**

```json
{"status":400,"code":"VALIDATION_FAILED","message":"입력값을 확인해 주세요.","data":null,"errors":[{"field":"quantity","code":"OUT_OF_RANGE","message":"수량은 1 이상이어야 합니다."}],"traceId":"req-example-03"}
```

### 적용 예외와 개별 API 명세

- 본문이 허용되지 않는 응답(`204`, `304`, HEAD 응답)은 본문을 보내지 않는다.
- 파일 다운로드, 스트리밍, 리다이렉트, 외부 서비스 전용 규격과 HTML 화면은 해당 응답 형식을 따른다. 제외되는 Endpoint는 자체 상태 코드·Content-Type·본문 계약을 명시한다.
- 개별 API는 성공 HTTP 상태, 전체 `data` 스키마, 실패 상태와 발생 가능한 공개 오류 코드·조건을 정의한다.
