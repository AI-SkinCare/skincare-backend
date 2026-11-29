# 피부 상태 측정 fixture (`POST /infer/skin-metrics`)

`AI_MODE=fixture`에서 `FixtureAiClient`가 돌려주는 AI 응답입니다. 응답 모양은 skincare-ai `server/schemas.py`의
`SkinMetricsResponse`(315d3bc)와 같고, 값은 AI_DOCS `docs/추가기획_20261129.md` 1.4의 예시 수치에 맞췄습니다.
앱 Debug 목 응답과 실제 서버(fixture) 화면이 같게 나오도록 하기 위해서입니다.

| 파일 | 시나리오 | 내용 |
|---|---|---|
| `stub.response.json` | `ok` 등 기존 시나리오 | 지금 AI 서버의 stub(`StubSkinRegressor`) 형태. `full_face`만, `is_stub: true`. 값은 1.4 "데모 값" 예시(종합 53) |
| `real.response.example.json` | `measure-real` | 회귀 모델 연결 후의 형태를 가정한 **합성 예시**(실제 모델 출력 아님). 9개 부위, `is_stub: false`. `full_face`는 1.4 첫 예시(종합 63), 이마는 종합 61 |

`measure-fail`은 응답 없이 AI 오류(`unavailableReason: ai_error`)를 냅니다. 실제 사용자 사진에서 나온 값이 아닙니다.
