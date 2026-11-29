# API 변경사항

백엔드 API(`/api/v1`)를 한곳에서 확인하는 문서입니다. **1절은 현재 API 전체**, **2절은 이전과 달라진 점**, **3절은 앱에서 할 일**입니다.

- 현재 기준: 2026-11-29, `develop` (10-16 분류·추천 전환 이후 11-12 품질 보류·생성 출처, 11-13 Grad-CAM, 11-17 증상 설문, 11-18 Android, 11-23 fixture `quality-rejected`, 11-24 측면 사진·피부 자료 검색·성분 출처, 11-29 피부 상태 측정·이전 측정과 비교·피부 추적까지 반영)
- 실제 동작 기준: Swagger `/api/docs` (JSON `/api/docs-json`)
- 상세 규칙: [TRD](TRD.md) §7·§9–§14, 앱 연동 규칙: [ios-integration.md](ios-integration.md), 추가 계약: [추천 보류·출처](ai-generation-contract.md), [Grad-CAM](gradcam-contract.md), 피부 상태 측정 기획·화면: skincare-docs `docs/추가기획_20261129.md`, 피부 추적: skincare-docs `docs/new_new기획.md`
- 팀 공식 명세 SC-03(`skincare-ai/docs/project/03-api-spec.md`)은 아직 10-16 전환 전 내용입니다
- 다음에 API가 바뀌면 1절을 고치고, 2절 맨 위에 날짜별로 변경 내용을 추가합니다

---

## 1. 현재 API 전체 목록

### 1.1 목록

경로 앞에는 모두 `/api/v1`이 붙습니다. 맨 오른쪽 열은 10-16 전환 이후 추가로 달라진 점입니다(모두 기존 필드를 유지하는 **추가 변경**).

| # | 메서드 | 경로 | 인증 | 성공 | 설명 | 10-16 이후 변경 |
|---|---|---|---|---|---|---|
| 1 | POST | `/auth/signup` | 없음 | 201 | 회원가입 (동의 4종 필수) | — |
| 2 | POST | `/auth/login` | 없음 | 200 | 로그인 | 11-18 `X-Client: android`도 본문 `refreshToken` |
| 3 | POST | `/auth/refresh` | 없음 | 200 | 토큰 재발급 (리프레시 토큰 교체) | 11-18 위와 같음 |
| 4 | POST | `/auth/logout` | 필요 | 204 | 로그아웃 (리프레시 토큰 폐기) | — |
| 5 | GET | `/users/me` | 필요 | 200 | 내 정보 | — |
| 6 | DELETE | `/users/me` | 필요 | 204 | 탈퇴 (모든 데이터 즉시 삭제) | — |
| 7 | POST | `/analyses` | 필요 | 202 | 사진 + 설문 제출 → 이미지 분류 → 추천 대기열 등록 | 설문 `avoidIngredients`(11-12)·`symptomProfile`(11-17)·`captureView`(11-24), 응답 `generation`(11-12)·`disease.explanation`(11-13)·`ingredients[].evidence`(11-24)·`measurement`(11-29) |
| 8 | GET | `/analyses` | 필요 | 200 | 이력 목록 (최신순) | `recommendationStatus`에 `quality_rejected`(11-12). 이력의 `disease.explanation`은 항상 `null`. `measurement` 요약(11-29) |
| 9 | GET | `/analyses/{id}` | 필요 | 200 | 결과·진행 상태 (분류 + 추천 또는 보류) | 7번 응답과 같음 |
| 10 | POST | `/analyses/{id}/recommendation/retry` | 필요 | 202 | 실패한 추천 재요청 | 7번 응답과 같음 (설명·측정을 다시 만들지 않음) |
| 11 | DELETE | `/analyses/{id}` | 필요 | 204 | 이력 삭제 | — |
| 12 | GET | `/system/status` | 없음 | 200 | AI 가용 여부·대기열 상태 | `sideCaptureAvailable`(11-24) |
| 13 | POST | `/knowledge/search` | 필요 | 200 | 피부 자료 검색 (출처 포함) | **신규**(11-24) |
| 14 | GET | `/analyses/{id}/trend` | 필요 | 200 | 이전 측정과 비교 | 10-16 삭제 → 11-29 **다시 추가**(응답 형태 새로 정함) |
| 15 | GET | `/tracking` | 필요 | 200 | 피부 추적 — 기간별 날짜 그래프·날짜별 기록·제품 변화 | **신규**(11-29) |
| 16 | GET | `/insights` | 필요 | 200 | AI 인사이트 — 관찰·다음 행동 또는 보류 | **신규**(11-29) |
| 17 | GET | `/ingredient-candidates` | 필요 | 200 | 내 성분 후보와 근거 | **신규**(11-29) |

### 1.2 공통 규칙

| 항목 | 내용 |
|---|---|
| 헤더 | `Authorization: Bearer <accessToken>`(인증 필요 API), `X-Client: ios` 또는 `android`(모든 요청), `X-Request-Id`(권장) |
| 성공 응답 | `{ "success": true, "data": … }`. 204는 본문 없음 |
| 실패 응답 | `{ "success": false, "error": { "code", "message", "detail" } }`. `message`는 화면에 그대로 표시 |
| 인증 오류 | 인증 필요 API는 공통으로 401 E1001(토큰 없음·만료·위조) → refresh 후 1회 재시도 |
| 시간 | UTC ISO 8601, 밀리초 없음 (`2026-10-16T09:12:33Z`) |
| 열거형 | 소문자 snake_case. **분석 `status`만 대문자** |

### 1.3 API별 요청·응답

#### 1) `POST /auth/signup`
- 요청: `{ email, password, nickname, agreements: { terms, privacy, imageProcessing, over14 } }` — 동의 4개 모두 `true`
- 응답 201: `{ userId }`
- 오류: 422 E4002(검증 실패·동의 누락), 409 E1004(이미 가입된 이메일)

#### 2) `POST /auth/login`
- 요청: `{ email, password }`
- 응답 200: `{ accessToken, expiresIn: 3600, refreshToken, user: { id, email, nickname } }`. `refreshToken`은 `X-Client: ios`·`android`일 때만 있고, 쿠키 `refresh_token`도 함께 내려갑니다
- 보관: iOS는 Keychain, Android는 현재 세션 메모리 (TRD §9.1)
- 오류: 401 E1003(이메일·비밀번호 불일치), 429 E4004(IP당 분당 10회 초과), 422 E4002

#### 3) `POST /auth/refresh`
- 요청: 쿠키 `refresh_token`, 없으면 본문 `{ refreshToken }` (둘 다 있으면 쿠키 우선)
- 응답 200: 로그인과 같은 형태(새 토큰). 이전 리프레시 토큰은 폐기됩니다
- 오류: 401 E1001(없음·만료·폐기·재사용 — 재사용이면 그 사용자 토큰 전부 폐기)

#### 4) `POST /auth/logout`
- 요청: 쿠키 또는 본문 `{ refreshToken }`
- 응답 204

#### 5) `GET /users/me`
- 응답 200: `{ id, email, nickname, createdAt, analysisCount }`

#### 6) `DELETE /users/me`
- 응답 204. 분석·설문·추천·토큰까지 즉시 삭제

#### 7) `POST /analyses` — multipart/form-data
- 요청
  - `image`: 파일, JPEG/PNG, 10MB 이하, 짧은 변 720px 이상
  - `survey`: JSON **문자열**, 구조는 아래
- `survey`
  ```json
  { "gender": "female", "ageBand": "20s", "skinType": "combination", "sleepHours": 6,
    "waterIntakeLevel": "low", "sunExposureLevel": "high", "stressLevel": "medium",
    "concerns": ["pore"], "currentProducts": ["토너"], "note": "…",
    "avoidIngredients": ["향료"],
    "symptomProfile": { "itch": "frequent", "recurringRedness": false, "areas": ["eyebrows", "around_nose"] } }
  ```

  | 필드 | 필수 | 규칙 |
  |---|---|---|
  | `gender` | 필수 | `male` · `female` |
  | `ageBand` | 필수 | `10s` ~ `70s` |
  | `skinType` | 선택 | `dry` · `normal` · `oily` · `combination` |
  | `sleepHours` | 선택 | **정수** 0–14. 소수는 `invalid_type`, 범위 밖(정수 범위를 넘는 큰 수 포함)은 `out_of_range` |
  | `waterIntakeLevel` · `sunExposureLevel` · `stressLevel` | 선택 | `low` · `medium` · `high` |
  | `concerns` | 선택 | 고민 코드 최대 3개, 중복 불가. 분류가 정상일 때 추천 대상 |
  | `currentProducts` | 선택 | 최대 5개, 각 1–30자 |
  | `note` | 선택 | 300자 이하 |
  | `avoidIngredients` | 선택 | 피할 성분. 최대 30개, 각 1–100자(앞뒤 공백 제거), 같은 이름은 하나로. AI에 같은 이름으로 전달 |
  | `symptomProfile` | 선택 | 현재 피부 상태 자가 보고(아래). 저장만 하고 **분류 점수·성분 추천에는 쓰지 않음** |
  | `captureView` | 선택 | 촬영 구도 `front` · `side`. `side`는 측면 모델로 분류하며 `/system/status`의 `sideCaptureAvailable`이 `false`면 503 E3001("측면 분석 모델이 아직 준비되지 않았어요."). 미입력은 정면이고 응답 `survey`에 키가 없음 |

  - "잘 모르겠어요"처럼 답하지 않은 선택 항목은 키를 빼고 보냅니다. 미입력 배열은 빈 배열과 같습니다
  - `symptomProfile` 항목(모두 선택, 미응답 항목은 생략. `false`와 `"none"`은 명시적 답변)

    | 키 | 값 |
    |---|---|
    | `itch` | `none` · `occasional` · `frequent` |
    | `flaking` | `none` · `dry` · `greasy` · `both` |
    | `recurringRedness` · `visiblePlugs` | `true` · `false` |
    | `onset` | `under_one_week` · `one_to_four_weeks` · `over_four_weeks` |
    | `areas` | `forehead` · `hairline_scalp` · `eyebrows` · `around_nose` · `cheeks` · `jaw_chin` 중 최대 6개, 중복 불가 |

  - 오류 필드는 `survey.sleepHours`, `survey.symptomProfile.areas`처럼 접두가 붙습니다
- 응답 202: `AnalysisView` (§1.4)
- 오류
  - 429 E4004: 진행 중 분석 있음 / 일일 20건 초과
  - 503 E3003: 대기열 가득 / 503 E3001: AI 점검 중·측면 모델 없음(`captureView: side`)
  - 413 E2003: 10MB 초과 / 415 E2004: JPEG·PNG 아님
  - 422 E2002: 해상도 부족·사진 디코딩 실패 / 422 E2001: 얼굴 미검출(AI 미구현)
  - 422 E4002: 입력 오류
  - 500 E4001

#### 8) `GET /analyses?page=1&size=20`
- 응답 200: `{ items: [ListItem], page: { page, size, totalItems, totalPages } }`
- `ListItem`: `{ analysisId, createdAt, status, recommendationStatus, disease, concerns, measurement }`
  - `concerns`: COMPLETED면 추천 고민 코드, 아니면 `[]`
  - `measurement`(11-29): 요약 `{ status, isDemo, overallScore, grade }`만. `summary`·`byRoi`는 상세(9번)에서 받습니다. 측정 행이 없는 구버전 분석은 `null`
  - `disease.explanation`: 전송량을 줄이려고 이력에서는 항상 `null`. 히트맵은 상세(9번)에서 받습니다
- 오류: 422 E4002(page < 1, size가 1–50 밖)

#### 9) `GET /analyses/{id}`
- 응답 200: `AnalysisView` (§1.4)
- 오류: 404 E4003(없음·남의 것·ULID 형식 아님)

#### 10) `POST /analyses/{id}/recommendation/retry`
- FAILED 분석만 됩니다. 저장된 분류로 추천만 다시 만들고, 사진을 다시 올리지 않습니다. Grad-CAM 설명과 피부 상태 측정도 다시 만들지 않고 저장값을 돌려줍니다
- 응답 202: `AnalysisView`
- 오류: 409 E4005(FAILED가 아님 — WITHHELD·COMPLETED 포함), 404 E4003, 429 E4004, 503 E3003

#### 11) `DELETE /analyses/{id}`
- 응답 204 (진행 중이어도 삭제됨)
- 오류: 404 E4003

#### 12) `GET /system/status`
- 응답 200: `{ aiAvailable, sideCaptureAvailable, queueLength, estimatedWaitSec, checkedAt }`
  - `sideCaptureAvailable`: 측면 사진 분석 가능 여부. `false`면 측면 촬영을 막습니다
  - `queueLength`: `QUEUED` 건수, `estimatedWaitSec`: round(queueLength × 최근 평균 추천ms / 1000)
  - `checkedAt`은 첫 헬스체크 전이면 `null`

#### 13) `POST /knowledge/search` — 피부 자료 검색
- 요청: `{ "query": "보습제는 어떻게 고르나요?", "kind": "guide" }`
  - `query`: 2–160자(앞뒤 공백 제거 후), `kind`: `guide`(관리 안내, 기본) · `research`(연구 문헌) · `label`(제품 라벨)
- 응답 200
  ```json
  { "kind": "guide", "asOf": "2026-11-24", "origin": "retrieved",
    "answer": "…", "answerSourceId": "AAD_DRY",
    "sources": [{ "id": "AAD_DRY", "title": "…", "text": "…", "publisher": "미국피부과학회",
                  "url": "https://www.aad.org/…", "date": "…" }] }
  ```

  | 필드 | 설명 |
  |---|---|
  | `origin` | `retrieved`(검색 순위) · `model_selected`(AI가 후보 중 문단을 고름) · `no_match`(직접 답하는 문단 없음) |
  | `answer` | 답변 문단 또는 안내 문장. 자료 원문 그대로이며 생성한 의학 문장이 아님 |
  | `answerSourceId` | 답변 문단의 `sources[].id`. 문헌·라벨 목록과 `no_match`에서는 `null` |
  | `sources` | 출처 목록. **`url`은 항상 https**(서버가 그 밖의 링크는 뺌). `asOf`는 자료 수집일 |

- 검색 결과는 참고 자료입니다. 개인 진단이나 성분 효능 판정으로 표시하지 않습니다. 검색어는 서버에 저장하지 않습니다
- 오류: 401 E1001(로그인 필요), 422 E4002(검색어 길이·kind), 503 E3001(AI 연결 실패·응답 지연), 500 E4001(AI 응답 형식 위반)

#### 14) `GET /analyses/{id}/trend` — 이전 측정과 비교 (11-29)
- `{id}` 분석과, 같은 사용자의 **그보다 앞선 분석 중 비교할 수 있는 가장 최근 것**을 비교합니다. 비교 조건: `measurement.status = measured`, `isDemo = false`, 촬영 구도(`captureView`, 없으면 `front`)가 같음
- 응답 200 (비교할 수 없어도 200)
  ```json
  {
    "comparable": true, "reason": null,
    "current":  { "analysisId": "01J9…", "createdAt": "2026-10-15T09:12:33Z", "overallScore": 63,
                  "scores": { "moisture": 61, "elasticity": 74, "pigmentation": 62, "pore": 55 } },
    "previous": { "analysisId": "01J8…", "createdAt": "2026-09-28T08:01:10Z", "overallScore": 60,
                  "scores": { "moisture": 54, "elasticity": 72, "pigmentation": 60, "pore": 53 } },
    "delta":    { "overallScore": 3, "moisture": 7, "elasticity": 2, "pigmentation": 2, "pore": 2 }
  }
  ```
  | 필드 | 설명 |
  |---|---|
  | `comparable` | `false`면 `previous`·`delta`가 `null`. 앱은 "이전 측정과 비교" 링크를 숨김 |
  | `reason` | `comparable=false`일 때: `no_previous`(`current`는 있음) · `current_not_measured`·`current_is_demo`(`current`도 `null`) |
  | `scores` | 좋은 방향 점수(`measurement.summary[].score`) |
  | `delta` | `current − previous`의 **좋은 방향 점수 차이** — 양수 = 좋아짐. 10-16 전 명세(원래 값 차이, 색소침착·모공은 음수가 좋아짐)와 다릅니다 |
- 오류: 404 E4003(없음·남의 것·ULID 형식 아님), 401 E1001

#### 15–17) 피부 추적 `GET /tracking`·`/insights`·`/ingredient-candidates` (11-29)

새 입력 없이 저장된 분석(설문 + 분류 + 측정)을 모아 **매 요청 계산**하는 조회 API입니다. 분석을 지우거나 탈퇴하면 바로 빠집니다. 응답 필드·예시·판단 규칙의 기준은 skincare-docs `docs/new_new기획.md` 3절이고, 아래는 요약입니다.

| 쿼리 | 값 |
|---|---|
| `period` | `7d`(기본) · `30d` — `to` = 오늘(`tz`), `from` = `to − (N−1)일` (`/ingredient-candidates`에는 없음) |
| `metric` | `/tracking`만: `overall`(기본) · `moisture` · `elasticity` · `pigmentation` · `pore` |
| `tz` | IANA 시간대, 기본 `Asia/Seoul`. `+09:00` 같은 오프셋은 422 |

- **유효한 분석** = `FAILED` 아님 + 측정 `measured` + 데모 아님 + 정면(`captureView` 없음 또는 `front`). **날의 대표 분석** = 그날 유효한 분석 중 가장 늦게 찍은 것. 값은 측정의 좋은 방향 점수(결과 화면과 같음)
- `/tracking` → `{ period, from, to, tz, metric, metrics[5]: { code, label, available }, points: [{ date, analysisId, value }], days: [{ date, representativeAnalysisId, analyses: [{ analysisId, createdAt, status, valid, invalidReason, diseaseLabel, overallScore, isDemo, sleepHours, productCount }] }], productEvents: [{ date, type, product, analysisId, previousAnalysisId }] }`
  - `points`는 유효한 날만 오름차순(없는 날은 빠짐 → 앱이 빈 구간). `days`는 분석이 있는 날만 내림차순, 하루 안은 시간 오름차순
  - `metrics[].available=false`(기본 수분, env `TRACKING_METRICS`)면 그 지표로 요청해도 `points: []`
  - `invalidReason`: `failed` · `side_capture` · `not_measured`(측정 실패·구버전) · `demo`. `overallScore`는 측정했으면 데모라도 값이 있음(`isDemo`로 배지)
  - `productEvents`: 제품을 적은 분석끼리 시간순으로 이어 `currentProducts` 차이(`added`·`stopped`). 이름은 공백 정리·영문 소문자로 비교하고 처음 쓴 표기로 보여 줍니다. 첫 분석은 "추가"로 치지 않고, 제품을 비워 낸 분석은 미입력이라 건너뜁니다
- `/insights` → `{ period, from, to, status: generated|withheld, withheldReasons: [{ code, message }], basis: { analysisCount, validDayCount, metric }, observations: [{ kind: sleep|product, text, evidence }], nextActions: string[] }`
  - 규칙(1차 값, 서버 설정): 유효한 날 3일 이상 / 수면 6시간 미만·이상 각 2일 이상 + 평균 차이 3점 이상 / 제품 이벤트 전·후 7일 안 대표 분석 각 2일 이상 + 그 구간에 다른 제품 이벤트 없음
  - `withheldReasons[].code`: `insufficient_records` · `no_sleep_records` · `simultaneous_changes` · `no_product_changes` · `demo_only` · `no_measurement`. `message`는 화면에 그대로. 관찰이 하나라도 있으면 `generated`이고 나머지 사유는 남습니다
  - `evidence`: 수면은 `{ groupA, groupB, analysisIds }`, 제품은 `{ product, eventDate, type, before, after, analysisIds }`. 문장은 규칙 + 고정 문장 틀(LLM 없음)이고 원인·효과 표현을 쓰지 않습니다
- `/ingredient-candidates` → `{ asOf, candidates: [{ ingredient, status: watch|hold, holdReason?, reason, products: [{ name, matchedProduct, usedFrom, usedTo, analysisCount }], analysisIds }], unmatchedProducts: [{ name, lastSeen }] }`
  - 전체 기록 기준. 지금 쓰는 제품(제품을 적은 가장 최근 분석)과 최근 30일 안 중단한 제품만. `holdReason`(hold일 때만 키가 있음): `avoid_listed`(최근 설문 피할 성분) · `simultaneous_changes`(그 제품 추가·중단 전후 7일 안 다른 제품 변화) · `insufficient_records`(분석 3건 미만)
  - **전성분 데이터 출처는 아직 미정**(기획 5절 #6)이라 운영에서는 모든 제품이 `unmatchedProducts`로 나옵니다. 성분 판단은 fixture로 확인합니다
- 오류: 422 E4002(`period`·`metric`·`tz`), 401 E1001

### 1.4 분석 응답 `AnalysisView`

`POST /analyses`, 재요청, `GET /analyses/{id}`가 모두 이 형태를 돌려줍니다.

```json
{
  "analysisId": "01J9Z3K5V8Q2M4N6P8R0S2T4V6",
  "status": "COMPLETED",
  "disease": {
    "label": "아토피", "labelEn": "atopic", "confidence": 0.9, "uncertain": false,
    "probabilities": { "건선": 0.02, "아토피": 0.9, "여드름": 0.02, "정상": 0.02, "주사": 0.02, "지루": 0.02 },
    "modelVersion": "densenet121_s2_3ea9506", "inferenceMs": 45,
    "explanation": {
      "available": true, "method": "grad_cam", "targetLabel": "아토피", "modelVersion": "densenet121_s2_3ea9506",
      "heatmapPngBase64": "iVBORw0KGgo…", "interpretation": "…", "unavailableReason": null
    }
  },
  "recommendationStatus": "generated",
  "recommendation": {
    "skinType": { "code": "dry", "label": "건성" },
    "concerns": [{ "code": "sensitivity", "label": "민감성(트러블/자극감)" }],
    "ingredients": [{ "name": "세라마이드", "purpose": "…", "priority": 1, "purposeSource": "source_card", "purposeStatus": "provided" }],
    "routine": [{ "step": 1, "time": "anytime", "action": "…" }],
    "reasoning": ["…", "…", "…"],
    "answer": "…", "inputNotes": ["…"], "disclaimer": "…",
    "filtered": true, "usedFallback": true, "modelVersion": "rec_sllm_v2…", "inferenceMs": 39340
  },
  "guidance": [
    "이미지 모델의 6종 분류 참고 결과이며 의학적 진단이 아닙니다. 분류 점수만으로 다른 질환을 배제할 수 없습니다.",
    "성분 추천은 화장품 수준의 보조 관리 정보입니다. 질환 확인과 치료는 피부과 전문의와 상담하세요."
  ],
  "error": null,
  "queuePosition": null,
  "estimatedWaitSec": null,
  "createdAt": "2026-11-12T09:12:33Z",
  "completedAt": "2026-11-12T09:13:12Z",
  "survey": { … },
  "generation": { "origin": "source_cards", "qualityStatus": "…", "evidenceStatus": "…", "qualityIssues": [] }
}
```

| 필드 | 타입 | 값이 있는 경우 |
|---|---|---|
| `analysisId` | string | 항상 (ULID) |
| `status` | string | 항상 — 아래 상태표 |
| `disease` | object | 항상 (접수 때 저장한 분류) |
| `disease.explanation` | object \| null | 접수·상세·재요청 응답에서 설명이 저장된 경우. 이력 목록·구버전 행·검증 실패 시 `null` |
| `recommendationStatus` | string \| null | COMPLETED·WITHHELD |
| `recommendation` | object \| null | COMPLETED |
| `guidance` | string[] | COMPLETED·WITHHELD (그 밖에는 `[]`) |
| `error` | `{ code, message }` \| null | FAILED (E3001·E3002·E3003·E4001) |
| `queuePosition` / `estimatedWaitSec` | number \| null | QUEUED |
| `createdAt` | string | 항상 |
| `completedAt` | string \| null | COMPLETED·WITHHELD·FAILED |
| `survey` | object | 항상 (다음 분석의 기본값. 단 `symptomProfile`은 기본값으로 쓰지 않음) |
| `generation` | object \| null | COMPLETED·WITHHELD의 출처와 품질 정보: `origin`, `qualityStatus`, `evidenceStatus`, `qualityIssues` |

**상태 (`status`)**

| 값 | 의미 | 폴링 | 앱 처리 |
|---|---|---|---|
| `QUEUED` | 추천 생성 대기 | 계속 | 분류 참고 결과 + 대기 순번·예상 시간 |
| `GENERATING` | 추천 생성 중 (약 40–80초) | 계속 | 진행 표시, 재제출 막기 |
| `COMPLETED` | 추천 완료 | 끝 | 추천 + `guidance` |
| `WITHHELD` | 추천 보류 (**오류 아님**) | 끝 | 추천 없이 사유와 다음 행동 + `guidance` |
| `FAILED` | 통신·생성 실패 | 끝 | `error.message` + 재요청 버튼 |

폴링 간격은 처음 3분은 3초, 이후 10초입니다. 150초가 지나면 지연 안내를 보여 주고, 최대 30분까지 조회합니다.

**분류 결과 (`disease`)**

| 필드 | 설명 |
|---|---|
| `label` | 분류 라벨(한글): 건선·아토피·여드름·정상·주사·지루 |
| `labelEn` | `psoriasis` · `atopic` · `acne` · `normal` · `rosacea` · `seborrheic` |
| `confidence` | 모델 분류 점수 0–1. 화면엔 백분율 + **"모델 분류 점수"**라고 표기 (질환 확률 아님) |
| `uncertain` | 점수가 AI 임계값(0.6) 미만이면 true |
| `probabilities` | 6종 라벨(한글) → 0–1, 위 순서 |
| `modelVersion`, `inferenceMs` | 운영 기록용 |
| `explanation` | 선택형 Grad-CAM 참고 영역 (아래) |

진단이 아닌 **참고 결과**입니다.

**Grad-CAM 설명 (`disease.explanation`)** — 상세 계약은 [gradcam-contract.md](gradcam-contract.md)

| 필드 | 설명 |
|---|---|
| `available` | `false`면 시각화를 표시하지 않거나 생성 불가 안내만 표시 |
| `method` | `grad_cam` |
| `targetLabel`, `modelVersion` | 원래 분류의 `label`(한글, 예: `아토피`)·`modelVersion`과 같음 (다르면 서버가 설명을 버림) |
| `heatmapPngBase64` | 256×256 8-bit grayscale PNG. 원본 얼굴 픽셀·overlay는 없음 |
| `interpretation` | AI가 준 해석 문장 |
| `unavailableReason` | `available=false`일 때 사유 |

- 밝은 영역은 **모델 분류에 영향을 준 영역**입니다. 병변의 정답·진단 근거·중증도·성분 효능으로 표현하지 않습니다
- 설명 생성이 실패해도 분류·추천은 그대로 진행됩니다

**추천 상태 (`recommendationStatus`)**

| 값 | 상태 | 뜻 | 앱 안내 |
|---|---|---|---|
| `generated` | COMPLETED | 추천 생성 | 성분·관리 단계·요약 |
| `uncertain` | WITHHELD | 분류가 불확실해 보류 | 재촬영 또는 피부과 상담 |
| `no_concern` | WITHHELD | 정상 분류이고 고른 고민 없음 | 설문에서 고민을 골라 다시 분석 |
| `quality_rejected` | WITHHELD | 근거 조건 또는 추천 품질 기준 미충족 | `guidance`를 표시하고 종료. 분류 불확실·재시도 실패와 구별 |

**생성 출처 (`generation`)** — 상세 계약은 [ai-generation-contract.md](ai-generation-contract.md)

| `origin` | 뜻 | 앱 표시 |
|---|---|---|
| `model` | 모델이 생성한 답변 | 추천 |
| `source_cards` | 모델 출력 검사 후 근거 자료로 구성한 대체 안내 | 근거 카드 대체 안내로 구별 |
| `rule_fallback` | 규칙 기반 대체 안내 | 규칙 기반 대체 안내로 구별 |
| `not_generated` | 생성하지 않음 (불확실·고민 없음·근거 후보 없음) | 추천 성공 카드 숨김 |
| `null` | 출처 정보 없음 (구버전 응답, fixture `quality-rejected`) | 모델 생성으로 추정하지 않음 |

- `not_generated`는 **생성 출처**이며 `recommendationStatus` 값이 아닙니다. `generated`인데 `not_generated`이거나 품질·근거 상태가 `withheld`면 서버가 모순 응답으로 보고 FAILED E4001로 처리합니다
- `qualityIssues`는 품질 보류 사유 코드 목록입니다(예: `evidence_no_eligible_claims`, `no_supported_ingredients`)

**추천 객체 (`recommendation`)**: `skinType`·`concerns`(code + label), `ingredients`, `routine`, `reasoning`, `answer`, `inputNotes`, `disclaimer`, `filtered`, `usedFallback`, `modelVersion`, `inferenceMs`

- `ingredients`는 개수가 가변입니다. `purpose`가 `null`이면 성분명만 표시합니다. `purposeSource`·`purposeStatus`는 선택 필드입니다
- `ingredients[].evidence`(11-24, 선택): 근거 자료와 연결된 추천(`generation.evidenceStatus=source_linked`)에서만 있고 그 밖에는 `null`입니다. `{ claimId, version, effect, limitations, usageConditions: string[], sources: [{ title, url, kind, summary }] }` — `url`은 항상 https. 추천 생성 시점의 근거로 저장되며 효능 보장이 아닙니다
- `routine.time`은 `morning` · `evening` · `daily` · `weekly` · `anytime` 중 하나입니다
- `reasoning`은 생성된 설명이지 임상 검증 결과가 아닙니다. `filtered`는 화면에 표시하지 않습니다
- 추천 `modelVersion`은 최대 160자입니다

**피부 상태 측정 (`measurement`, 11-29)** — 분류를 대체하지 않고 옆에 더하는 별도 모델의 결과입니다. 접수(202) 순간부터 들어 있고 분석 `status`와 무관하며 폴링 중에 바뀌지 않습니다. 측정이 실패해도 분류·추천은 그대로 진행합니다.

```json
"measurement": {
  "status": "measured", "isDemo": false, "overallScore": 63, "grade": "normal",
  "summary": [
    { "metric": "moisture",     "value": 61, "score": 61, "grade": "normal", "lowerIsBetter": false },
    { "metric": "elasticity",   "value": 74, "score": 74, "grade": "good",   "lowerIsBetter": false },
    { "metric": "pigmentation", "value": 38, "score": 62, "grade": "normal", "lowerIsBetter": true },
    { "metric": "pore",         "value": 45, "score": 55, "grade": "normal", "lowerIsBetter": true }
  ],
  "byRoi": [ { "roi": "forehead", "overallScore": 61, "grade": "normal", "summary": [ … 4개 … ] } ],
  "confidence": 0.87, "modelVersion": "skin_reg_v1", "unavailableReason": null
}
```

| 필드 | 설명 |
|---|---|
| `measurement` | `null`은 이 기능 전에 만든 분석뿐. 객체가 있으면 아래 키가 **항상 모두** 있음(값만 `null`·`[]`) |
| `status` | `measured` · `unavailable`(AI 오류·시간 초과·형식 위반) · `not_supported`(측면 사진) |
| `isDemo` | AI 측정 모델이 stub이면 `true` — "데모 값" 배지 필수, 비교 대상 제외. 지금 AI 서버는 stub입니다 |
| `overallScore`·`grade` | `summary[].score` 4개 평균(사사오입)과 등급. `measured`가 아니면 `null` |
| `summary` | 항상 `moisture` → `elasticity` → `pigmentation` → `pore` 4개. `measured`가 아니면 `[]` |
| `summary[].value` / `score` | 원래 측정값 0–100(AI 0–1 × 100 사사오입) / 좋은 방향 점수(`lowerIsBetter`면 `100 − value`). 막대 길이·등급은 `score` |
| `summary[].lowerIsBetter` | 색소침착·모공은 `true` — "측정값 NN · 낮을수록 좋아요" |
| `byRoi` | 검출된 부위만 `forehead` → `glabella` → `cheek_left` → `cheek_right` → `chin`. 4개 지표가 다 있는 부위만. 데모 값이면 `[]` |
| `confidence`·`modelVersion` | 운영 기록용, 화면 비표시. `measured`가 아니면 `null` |
| `unavailableReason` | `ai_error` · `timeout` · `invalid_response` · `side_capture`. `measured`면 `null` |

- 등급: 점수 70–100 `good`(양호), 40–69 `normal`(보통), 0–39 `care`(관리 필요). 점수·등급은 서버가 계산하고 앱은 그대로 그립니다
- 실패 예: `{ "status": "unavailable", "isDemo": false, "overallScore": null, "grade": null, "summary": [], "byRoi": [], "confidence": null, "modelVersion": null, "unavailableReason": "timeout" }`
- 측면 사진은 측정하지 않습니다: `status: not_supported`, `unavailableReason: side_capture`

### 1.5 개발용 fixture (`X-Fixture-Scenario`, production에선 무시)

| 값 | 결과 |
|---|---|
| `ok` (기본) | 아토피 0.9 → 약 1초 뒤 COMPLETED |
| `uncertain` | 아토피 0.55 → WITHHELD / `uncertain` |
| `no-concern` | 정상 0.9 → WITHHELD / `no_concern` |
| `quality-rejected` | 아토피 0.9 → 약 1초 뒤 WITHHELD / `quality_rejected` (`generation.qualityIssues` 있음, `origin`은 `null`) |
| `rec-timeout` | FAILED E3002 → 헤더 없이 재요청하면 COMPLETED |
| `rec-slow` | 60초 뒤 COMPLETED |
| `no-face` | 제출 422 E2001 |
| `ai-down` | 제출 503 E3001 |
| `measure-real` | `ok`와 같고, 측정만 데모 아님·5개 부위(§1.4 예시 수치, 종합 63) |
| `measure-fail` | `ok`와 같고, 측정만 `unavailable` / `ai_error` |

fixture 응답에는 Grad-CAM 설명과 성분 출처(`evidence`)가 없습니다. 히트맵·출처 화면은 실제 AI 서버로 확인합니다.

- 측면 사진: fixture는 `sideCaptureAvailable: true`이고, `captureView: side` 제출도 위 표대로 분류합니다
- 피부 추적(15–17): `tracking-rich` · `tracking-sparse` · `tracking-simultaneous` · `tracking-demo` · `tracking-empty`. DB 대신 합성 기록을 실제 계산에 넣고 오늘을 2026-11-29로 고정합니다(`period`·`metric`·`tz`는 반영). 기획 3.5 표의 결과는 `period=30d` 기준이고, 기록의 `analysisId`는 가짜라 상세(9번)는 404입니다. 내용은 `src/main/resources/fixtures/tracking/README.md`
- 피부 상태 측정: `measure-real`·`measure-fail` 밖의 시나리오는 `measured`·`isDemo: true`(stub 형태, 종합 53). 측면 사진은 `not_supported`
- 피부 자료 검색: 검색어와 무관하게 kind별로 같은 응답(AI 검색 DB를 실제 실행한 기록)을 돌려줍니다. `ai-down`(서버 설정)이면 503 E3001

---

## 2. 이전과 달라진 점

### 2026-11-29 — 피부 추적·AI 인사이트·내 성분 후보 (추가 변경)

기획: skincare-docs `docs/new_new기획.md`. 기존 API 1–14는 바뀌지 않고, 새 사용자 입력·DB 테이블도 없습니다.

- `GET /tracking`·`/insights`·`/ingredient-candidates`를 추가했습니다(§1.3 15–17). 모두 저장된 분석으로 매 요청 계산합니다
- fixture `tracking-*` 5종을 추가했습니다(§1.5)
- 백엔드: env `TRACKING_METRICS`(기본 `overall,elasticity,pigmentation,pore`), 판단 기준값은 `app.tracking.*`(application.yml)
- 전성분 데이터 연결은 출처가 정해지면 합니다(기획 5절 #6). 그 전까지 운영의 성분 후보는 비어 있습니다

### 2026-11-29 — 피부 상태 측정·이전 측정과 비교 (추가 변경)

기획: skincare-docs `docs/추가기획_20261129.md` 1절. 기존 필드는 그대로이고 구버전 앱은 새 필드를 무시하면 계속 동작합니다.

- 분석 응답(7·9·10번)에 `measurement`, 이력(8번)에 `measurement` 요약을 더했습니다(§1.4). 접수 때 서버가 AI `/infer/skin-metrics`를 분류와 병렬로 한 번 더 부르고, 실패해도 분석은 계속합니다. 재요청은 다시 측정하지 않습니다
- `GET /analyses/{id}/trend`를 다시 추가했습니다(§1.3 14번). 10-16 전과 응답 형태가 다르고, `delta`는 좋은 방향 점수의 차이입니다(양수 = 좋아짐)
- fixture `measure-real`·`measure-fail`을 추가했습니다(§1.5)
- 백엔드: DB V5 `analysis_measurements`(분석 1:1, 삭제 시 함께 삭제), env `AI_SKIN_TIMEOUT_MS`(기본 20000). 측정값·사진은 로그에 남기지 않습니다
- 추천 입력(`/infer/disease-recommend`)에는 측정값을 보내지 않습니다(1차 범위)

### 2026-11-29 — 피부 자료 검색 응답 검증·fixture (계약 같음)

AI 검색 응답을 서버가 필드별로 검사하고 https가 아닌 출처를 뺍니다. 답변 문단의 출처(`answerSourceId`)가 목록에 없으면 500 E4001입니다. AI 지연·연결 실패는 20초 안에 503 E3001로 돌려줍니다. fixture로 측면 사진과 피부 자료 검색을 확인할 수 있습니다.

### 2026-11-24 — 측면 사진·피부 자료 검색·성분 출처 (추가 변경)

- 설문 `captureView`(`front`·`side`)를 추가했습니다. 측면은 측면 모델로 분류하며 `/system/status`의 `sideCaptureAvailable`이 `false`면 503 E3001입니다
- `POST /knowledge/search`(로그인 필요)를 추가했습니다(§1.3 13번)
- 추천 성분에 선택 필드 `evidence`를 추가했습니다. 기존 JSONB에 저장해 DB 마이그레이션은 없습니다

### 2026-11-23 — 개발용 fixture `quality-rejected` 추가 (API 변경 없음)

`X-Fixture-Scenario: quality-rejected`로 품질 보류 화면을 실제 AI 없이 재현합니다. 응답은 skincare-ai가 보류 화면 구현용으로 둔 합성 계약 예시이며, 실제 모델 응답 기록이 아닙니다.

### 2026-11-19 — 수면 시간 검증 보강 (계약 같음)

`sleepHours`의 규칙(정수 0–14)은 그대로입니다. 정수 범위를 넘는 큰 수가 잘못 통과하던 문제를 막아 422 E4002(`out_of_range`)로 돌려줍니다.

### 2026-11-18 — Android 앱 인증 (추가 변경)

`X-Client: android`를 네이티브 앱으로 인정합니다. iOS와 같이 login·refresh 응답 `data`에 `refreshToken`이 오고, refresh·logout은 본문 `{ refreshToken }`을 받습니다.

### 2026-11-17 — 현재 피부 상태 선택 설문 (추가 변경)

기존 `POST /analyses`의 `survey` JSON에 `symptomProfile`을 선택으로 보냅니다.
예: `{"itch":"frequent","recurringRedness":false,"areas":["eyebrows","around_nose"]}`.
`false`와 `"none"`은 명시적 답변이며 미응답 항목은 생략합니다.
응답은 해당 분석에 저장되지만 분류 점수와 성분 추천에는 사용하지 않습니다.
다음 분석의 기본값에는 현재 피부 상태를 넣지 않으며 기존 설문은 계속 제출할 수 있습니다.

### 2026-11-13 — Grad-CAM 참고 영역 (추가 변경)

분류 응답 `disease`에 선택 필드 `explanation`을 추가했습니다(§1.4). 접수·상세·재요청 응답에만 있고 이력 목록에서는 `null`입니다. 새 DB V4(nullable JSONB)를 적용하며 기존 행은 `null`입니다. 설명은 추천 모델 입력으로 쓰지 않습니다.

### 2026-11-12 — 품질 보류·미생성 및 출처 전달 (추가 변경)

`quality_rejected`를 WITHHELD로 저장하고 `generation` 정보를 상세 응답에 추가했습니다. `not_generated`는 생성 출처이며 recommendationStatus가 아닙니다. 피할 성분 설문(`avoidIngredients`)도 연결했습니다. 성분의 `purposeSource`·`purposeStatus`를 보존하고 추천 모델 버전을 160자까지 받습니다. 기존 데이터·필드는 유지하며 새 DB V3를 적용합니다.

### 2026-10-16 — 분석 API를 이미지 분류 + 추천으로 전환 (호환 깨짐)

- 커밋: `develop` `bdce8da` (이전 버전 `64b2143`)
- 근거: 개정 수행계획서(2026-10-15) 부록 B
- 내용: 회귀 지표 측정(수분·탄력·색소침착·모공)을 빼고 **DenseNet121 6종 이미지 분류 → Qwen2.5 성분 추천**으로 바꿨습니다
- 바뀐 범위: **분석 API 4개(7–10번)가 바뀌고 추이 API가 삭제**됐습니다. 인증·사용자·시스템 API와 응답 봉투·에러 코드 목록은 그대로입니다

#### 2.1 한눈에 보기

| 항목 | 이전 | 지금 |
|---|---|---|
| `GET /analyses/{id}/trend` | 있음 | **삭제** (404) |
| `POST /analyses` 요청 | `image` + `survey` + `deviceType` | `image` + `survey` (`deviceType`은 보내도 무시) |
| `POST /analyses` 응답 | `{ analysisId, status, queuePosition, estimatedWaitSec }` | `AnalysisView` 전체 |
| 재요청 응답 | 위와 같은 짧은 형태 | `AnalysisView` 전체 |
| `GET /analyses/{id}` 응답 | `AnalysisDetail` (`measurement` 포함) | `AnalysisView` (`disease` 포함) |
| `status` | `queued` `recommending` `done` `failed` | `QUEUED` `GENERATING` `COMPLETED` `WITHHELD` `FAILED` |
| 측정 결과 | `measurement` (점수·등급·ROI) | **삭제** |
| 분류 결과 | — | **`disease` 신규** |
| 추천 상태 | `recommendation.status` (`pending` `done` `failed`) | **`recommendationStatus` 신규** (`generated` `uncertain` `no_concern`) |
| 추천 객체 | 항상 있음 | COMPLETED일 때만, 아니면 `null` |
| 안내 문장 | — | **`guidance` 신규** |
| 이력 항목 | `overallScore`, `isDemo` | `recommendationStatus`, `disease` |
| 재요청 대상 | `failed` | `FAILED`만 (새 상태 `WITHHELD`는 대상 아님) |

#### 2.2 `POST /analyses` 요청

| 필드 | 이전 | 지금 |
|---|---|---|
| `image` | JPEG/PNG, 10MB, 짧은 변 720px | 같음 |
| `survey` | JSON 문자열 | 같음 (`concerns`가 정상 분류일 때 추천 대상이 됨) |
| `deviceType` | **필수** (`smartphone`·`tablet`·`camera`) | **삭제** (보내도 무시, 누락해도 오류 없음) |

#### 2.3 분석 응답 필드

| 필드 | 이전 | 지금 |
|---|---|---|
| `analysisId`, `createdAt`, `completedAt`, `queuePosition`, `estimatedWaitSec`, `survey`, `error` | 있음 | 같음 |
| `status` | 소문자 4종 | 대문자 5종 (§2.4) |
| `deviceType` | 있음 | **삭제** |
| `measurement` | `{ isDemo, confidence, calibrationApplied, overallScore, summary[], byRoi[], modelVersion }` | **삭제** |
| `disease` | — | **추가** |
| `recommendationStatus` | — | **추가** |
| `recommendation` | `{ status, …추천 필드 }`, 진행 중이면 `{ "status": "pending" }` | `null` 또는 추천 필드 (`status` 삭제, `inferenceMs` 추가) |
| `guidance` | — | **추가** |

이전 `GET /analyses/{id}` 완료 응답:

```json
{
  "analysisId": "01J9Z3K5V8Q2M4N6P8R0S2T4V6",
  "status": "done",
  "createdAt": "2026-10-15T09:12:33Z",
  "completedAt": "2026-10-15T09:13:31Z",
  "deviceType": "smartphone",
  "queuePosition": null,
  "estimatedWaitSec": null,
  "measurement": {
    "isDemo": false, "confidence": 0.87, "calibrationApplied": true, "overallScore": 63,
    "summary": [{ "metric": "moisture", "value": 61, "score": 61, "grade": "normal" }],
    "byRoi": [{ "roi": "forehead", "moisture": 58, "elasticity": 71, "pigmentation": 35, "pore": 52, "overallScore": 61, "grade": "normal" }],
    "modelVersion": "skin_reg_v1"
  },
  "recommendation": {
    "status": "done",
    "skinType": { "code": "combination", "label": "복합성" },
    "concerns": [{ "code": "pore", "label": "모공" }],
    "ingredients": [{ "name": "나이아신아마이드", "purpose": "…", "priority": 1 }],
    "routine": [{ "step": 1, "time": "morning", "action": "…" }],
    "reasoning": ["…", "…", "…"],
    "answer": "…", "inputNotes": [], "disclaimer": "…",
    "filtered": false, "usedFallback": false, "modelVersion": "rec_sllm_v2"
  },
  "survey": { … },
  "error": null
}
```

지금은 §1.4 예시와 같습니다.

#### 2.4 상태값

| 이전 `status` | 지금 `status` | 비고 |
|---|---|---|
| `queued` | `QUEUED` | |
| `recommending` | `GENERATING` | 이름 변경 |
| `done` | `COMPLETED` | 이름 변경 |
| — | `WITHHELD` | **신규** — 추천 보류(오류 아님), 재요청 불가 |
| `failed` | `FAILED` | |

#### 2.5 추천 상태

| 이전 분석 상태 | 이전 `recommendation` | 지금 분석 상태 | 지금 `recommendationStatus` / `recommendation` |
|---|---|---|---|
| `queued`·`recommending` | `{ "status": "pending" }` | `QUEUED`·`GENERATING` | `null` / `null` |
| `done` | `{ "status": "done", …추천 필드 }` | `COMPLETED` | `"generated"` / 추천 객체 |
| — | — | `WITHHELD` | `"uncertain"` 또는 `"no_concern"` / `null` |
| `failed` | `{ "status": "failed" }` | `FAILED` | `null` / `null` (사유는 `error`) |

#### 2.6 재요청 `POST /analyses/{id}/recommendation/retry`

| 항목 | 이전 | 지금 |
|---|---|---|
| 응답 | `{ analysisId, status: "queued", queuePosition, estimatedWaitSec }` | `AnalysisView` 전체 |
| 다시 쓰는 값 | 저장된 측정값 | 저장된 분류 결과 (사진·분류 재실행 없음) |
| 409 E4005 조건 | `failed`가 아님 | `FAILED`가 아님 (WITHHELD·COMPLETED 포함) |

#### 2.7 이력 `GET /analyses` 항목

| 이전 | 지금 |
|---|---|
| `{ analysisId, createdAt, status, overallScore, isDemo, concerns }` | `{ analysisId, createdAt, status, recommendationStatus, disease, concerns }` |

#### 2.8 에러 코드

코드와 HTTP 상태는 그대로이고 의미만 보강했습니다.

| 코드 | 이전 | 지금 |
|---|---|---|
| E2001 | 얼굴 미검출 | 같은 의미지만 AI에 아직 없음 (개발 서버 `no-face`로만 재현) |
| E2002 | 흐림·저조도·해상도 부족 | + AI가 사진을 읽지 못함(디코딩 실패) |
| E3001 | AI 응답 없음·설정 오류·60분 대기 초과 | + AI 분류기가 꺼짐 |
| E4005 | 상태상 불가능한 요청 | + WITHHELD 분석 재요청 |

#### 2.9 동작 차이

| 항목 | 이전 | 지금 |
|---|---|---|
| POST 응답의 `status` | 항상 `queued` | 저장 직후 실제 상태 (워커가 바로 집어 가면 `GENERATING`, 드물게 `WITHHELD`) |
| 폴링 기준 | 3분까지 3초, 이후 10초, **15분 뒤 중단** | 3분까지 3초, 이후 10초, **150초 후 지연 안내, 최대 30분** |
| `estimatedWaitSec` 평균 | 완료(done) 건 평균 | 완료(COMPLETED) 건 평균 — 보류는 GPU 생성이 없어 뺌 |
| 분석 1건 소요 | 측정 약 3초 + 추천 약 55초 | 분류 약 0.1초 + 추천 약 45초 (보류는 거의 즉시) |

#### 2.10 삭제된 API·열거형·스키마 (앱 타입 생성 기준)

**삭제된 추이 API** `GET /analyses/{id}/trend` — 11-29에 새 형태로 다시 추가했습니다(§1.3 14번). 10-16 전 응답:

```json
{
  "current":  { "analysisId": "01J9…", "date": "2026-10-15", "overallScore": 63, "summary": { "moisture": 61, "elasticity": 74, "pigmentation": 38, "pore": 45 } },
  "previous": { "analysisId": "01J8…", "date": "2026-09-28", "overallScore": 60, "summary": { … } },
  "delta":    { "overallScore": 3, "moisture": 7, "elasticity": 2, "pigmentation": -2, "pore": -2 }
}
```

**열거형**

| 구분 | 이전 값 | 지금 |
|---|---|---|
| 분석 `status` | `queued` `recommending` `done` `failed` | `QUEUED` `GENERATING` `COMPLETED` `WITHHELD` `FAILED` |
| `recommendation.status` | `pending` `done` `failed` | 삭제 → `recommendationStatus`: `generated` `uncertain` `no_concern` |
| `labelEn` | — | 신규: `psoriasis` `atopic` `acne` `normal` `rosacea` `seborrheic` |
| `deviceType` | `smartphone` `tablet` `camera` | 삭제 |
| `metric` | `moisture` `elasticity` `pigmentation` `pore` | 삭제 |
| `roi` | `full_face` `forehead` `glabella` `eye_left` `eye_right` `cheek_left` `cheek_right` `lip` `chin` | 삭제 |
| `grade` | `good` `normal` `care` | 삭제 |
| 그대로 | `skinType`, `concerns`(고민 8종), `routine.time`, `gender`, `ageBand`, 수준(`low`·`medium`·`high`) | 변경 없음 |

**OpenAPI 스키마 (`/api/docs-json`)** — swift-openapi-generator 등으로 타입을 다시 만들면 이렇게 바뀝니다.

| 이전 | 지금 |
|---|---|
| `AnalysisCreated` (POST·재요청 응답) | `AnalysisView` |
| `AnalysisDetail` (GET 응답) | `AnalysisView` |
| `ApiEnvelopeAnalysisCreated`, `ApiEnvelopeAnalysisDetail` (봉투) | `ApiEnvelopeAnalysisView` |
| `Measurement`, `SummaryItem`, `RoiScore` | 삭제 → 11-29 `Measurement`·`MetricScore`·`RoiScore`·`MeasurementSummary`로 다시 추가 (필드 새로 정함) |
| `AnalysisTrend`, `TrendPoint`, `TrendSummary`, `TrendDelta`, `ApiEnvelopeAnalysisTrend` | 삭제 → 11-29 `TrendView`·`TrendPoint`·`TrendScores`·`TrendDelta`·`ApiEnvelopeTrendView`로 다시 추가 |
| — | `Disease` (신규) |
| `Recommendation` | 이름 같음. `status` 삭제, `inferenceMs` 추가, 필드 자체가 nullable |
| `ListItem` | 이름 같음. `overallScore`·`isDemo` → `recommendationStatus`·`disease` |
| `AnalysisSubmission` (multipart 본문) | 이름 같음. `deviceType` 삭제, 필수는 `image`·`survey` |

#### 2.11 개발용 fixture

| 이전 | 지금 |
|---|---|
| `ok` `no-face` `rec-timeout` `rec-slow` `ai-down` | + **`uncertain`**, **`no-concern`** (보류 화면 재현용). `ok` 응답은 새 형태(아토피 0.9 → COMPLETED) |

#### 2.12 백엔드·배포 (앱 영향 없음)

| 항목 | 이전 | 지금 |
|---|---|---|
| DB 마이그레이션 | V1 | V2 추가. 처음 적용될 때 **기존 분석 기록을 모두 삭제**(계정·토큰은 유지), `skin_metrics` 테이블·회귀 컬럼 삭제, 분류 컬럼·`recommendation_status`·`guidance` 추가, `measure_ms` → `classify_ms` |
| DB `analyses.status` 값 | 소문자 4종 | 대문자 5종 (API 값과 같음) |
| 환경변수 | `AI_SKIN_TIMEOUT_MS` | `AI_CLASSIFY_TIMEOUT_MS` (기본값 20000 같음) |
| 백엔드 → AI 호출 | `/infer/skin-metrics`(동기) → `/infer/recommend`(워커) | `/infer/disease`(동기) → `/infer/disease-recommend`(워커) |
| AI로 보내는 추천 요청 | `metrics`(측정값, 데모면 null) + 설문 | 저장한 분류 JSON 전체 + 설문, `metrics` 없음 |
| 설문 변환 | `skinType` 한글 라벨, 고민 없으면 키 생략 | `skinType` 코드 그대로, `selfReportedConcerns`는 없어도 `[]` |
| AI 가용 판단 | `/health` `status: ok` | `status: ok` + `disease_loaded: true` |
| 성능 집계 SQL | `measure_ms`, `status='done'` | `classify_ms`, `status='COMPLETED'`, 목표: 분류 p95 ≤ 3초, 추천 p95 ≤ 120초 |

---

## 3. 앱에서 할 일

### 3.1 10-16 전환 — 완료

iOS 앱이 2026-10-17에 반영했습니다(skincare-frontend `docs/patch/02_pipeline-revision-checklist.md`): `deviceType` 제거, `AnalysisView` 통일, 대문자 상태 5종·`WITHHELD`, 측정·추이 화면 제거, `Disease`·`recommendationStatus`·`guidance`, 보류 화면, 이력 DTO, 폴링 30분, 목 서버.

### 3.2 11월 추가 변경

2026-11-29 skincare-frontend 원격 기준입니다. 11-27·11-28에 `fix/ai-response-flow`가 PR #2·#3으로 `chore/ios-project-setup`에 합쳐져 iOS 브랜치 갈라짐은 해결됐습니다. 앱 빌드·화면은 각 담당자가 확인합니다.

| 항목 | iOS·Android (`chore/ios-project-setup`) |
|---|---|
| `quality_rejected` 보류·`generation` 출처 표시 (11-12) | 있음 |
| `avoidIngredients` 입력 (11-12) | 있음 |
| `disease.explanation` 히트맵 (11-13) | 있음 |
| `symptomProfile` 설문 (11-17) | 있음 |
| `X-Client: android` (11-18) | Android 있음 |
| `captureView`·`sideCaptureAvailable` 측면 촬영 (11-24) | 있음 |
| `POST /knowledge/search` 피부 자료 검색 (11-24) | 있음 — **운영 백엔드에 11-29 develop 배포 후 동작**(그 전 운영은 404) |
| `ingredients[].evidence` 성분 출처 (11-24) | 있음 |

- [ ] 앱 코드가 skincare-frontend `develop`·`main`에 없습니다(README만). `chore/ios-project-setup`을 `develop`에 올립니다
- [ ] (선택) 앱 개발 실행 인자 `-FixtureScenario`에 `quality-rejected` 추가 — 품질 보류 화면 확인용
- [ ] 피부 추적(11-29): F01 홈·F05 기록·F06 추적·F07 인사이트·F08 성분 후보, 로컬 일일 기록 제거, `MockServer`에 `tracking-*` — 기준은 skincare-docs `docs/new_new기획.md` 2·4절
- [ ] 피부 상태 측정(11-29): `measurement` 디코딩(선택 필드, 구버전 `null`), 결과 리포트 "피부 상태" 섹션, 이력 "피부 점수 NN", "이전 측정과 비교" 화면(`/trend`의 `comparable`로 링크 표시), 목 서버, `-FixtureScenario`에 `measure-real`·`measure-fail` — 화면 기준은 skincare-docs `docs/추가기획_20261129.md` 1.3·1.6
