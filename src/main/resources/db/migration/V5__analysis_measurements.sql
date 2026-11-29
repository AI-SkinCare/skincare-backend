-- 피부 상태 측정 (추가기획 2026-11-29 1.6). 분석 1:1, 분류를 대체하지 않고 옆에 더한다.
-- 이 기능 전에 만든 분석은 행이 없다 → API measurement: null. 사진·얼굴 이미지는 저장하지 않는다.
CREATE TABLE analysis_measurements (
  analysis_id         CHAR(26)     PRIMARY KEY REFERENCES analyses(id) ON DELETE CASCADE,
  status              VARCHAR(16)  NOT NULL
                      CHECK (status IN ('measured','unavailable','not_supported')),
  unavailable_reason  VARCHAR(20)
                      CHECK (unavailable_reason IN ('ai_error','timeout','invalid_response','side_capture')),
  is_demo             BOOLEAN      NOT NULL DEFAULT false,
  confidence          DOUBLE PRECISION CHECK (confidence BETWEEN 0 AND 1),
  calibration_applied BOOLEAN,
  model_version       VARCHAR(80),
  inference_ms        INTEGER,
  -- AI 0–1 원본 (부위 → 4개 지표). 점수·등급은 읽을 때 계산한다
  metrics             JSONB,
  -- 목록·비교용 (full_face 4개 지표의 좋은 방향 점수 평균)
  overall_score       SMALLINT     CHECK (overall_score BETWEEN 0 AND 100),
  CHECK ((status = 'measured') = (unavailable_reason IS NULL)),
  CHECK ((status = 'measured') = (metrics IS NOT NULL AND overall_score IS NOT NULL))
);
