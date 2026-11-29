# 피부 추적 fixture (`X-Fixture-Scenario: tracking-*`)

`GET /tracking`·`/insights`·`/ingredient-candidates`(new_new 기획 3.5)용 **합성 분석 기록**입니다. 응답을 손으로 쓰지 않고, 이 기록을
실제 계산 코드(`TrackingCalculator`·`CandidateCalculator`)에 넣어 만듭니다. 그래서 fixture 응답과 실제 계산 규칙이 어긋나지 않습니다.

- 오늘은 `today`(2026-11-29)로 고정이고 `period`·`metric`·`tz`는 실제처럼 반영됩니다
- `fullFace`는 AI 0–1 원본이고, 좋은 방향 점수가 각각 종합+2·−2·+1·−1이 되게 넣어 종합 점수를 정했습니다
- `analysisId`는 가짜라 `GET /analyses/{id}`로 열면 404입니다
- `ingredient-catalog.json`은 fixture 전용 예시 전성분입니다. 운영 카탈로그(`tracking/ingredient-catalog.json`)는 비어 있습니다(5절 #6 미정)

| 파일 | 내용 |
|---|---|
| `tracking-rich.json` | 30일 중 9일 분석(10건), 유효 7일(11-15 FAILED, 11-27 측면 제외, 11-24는 2건 중 늦은 것이 대표). 제품 이벤트 11-12 레티놀 세럼 추가, 11-24 수분크림 중단. 수면 관찰(6시간 미만 3일 평균 57 / 이상 4일 평균 62), 제품 관찰(레티놀 세럼 전 58 / 후 61). 성분: 나이아신아마이드·레티놀 watch, 향료 hold(피할 성분), 엄마가 준 크림 미매칭 |
| `tracking-demo.json` | rich와 같은 기록인데 측정이 모두 데모 → `points: []`, 인사이트 `demo_only` |
| `tracking-sparse.json` | 유효 2일 → `insufficient_records`. 시카 크림 2건 → `hold`/`insufficient_records` |
| `tracking-simultaneous.json` | 11-24 레티놀 세럼 추가 + 토너 중단 → `simultaneous_changes` |
| `tracking-empty.json` | 기록 없음 |
