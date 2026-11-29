package com.aiskincare.backend.common.enums;

import com.fasterxml.jackson.annotation.JsonValue;

/** AI_MODE=fixture 시나리오 (TRD §12.7) */
public enum FixtureScenario implements CodedEnum {
  OK("ok"),
  UNCERTAIN("uncertain"),
  NO_CONCERN("no-concern"),
  QUALITY_REJECTED("quality-rejected"),
  NO_FACE("no-face"),
  REC_TIMEOUT("rec-timeout"),
  REC_SLOW("rec-slow"),
  AI_DOWN("ai-down"),
  /** 분류·추천은 ok와 같고, 피부 측정만 실제 모델 형태(데모 아님, 5개 부위) */
  MEASURE_REAL("measure-real"),
  /** 분류·추천은 ok와 같고, 피부 측정만 실패 */
  MEASURE_FAIL("measure-fail"),
  /** 피부 추적(GET /tracking·/insights·/ingredient-candidates)만 — 합성 기록 (new_new 기획 3.5) */
  TRACKING_RICH("tracking-rich"),
  TRACKING_SPARSE("tracking-sparse"),
  TRACKING_SIMULTANEOUS("tracking-simultaneous"),
  TRACKING_DEMO("tracking-demo"),
  TRACKING_EMPTY("tracking-empty");

  /** 추적 API에서만 쓰는 시나리오 */
  public boolean tracking() {
    return code.startsWith("tracking-");
  }

  private final String code;

  FixtureScenario(String code) {
    this.code = code;
  }

  @Override
  @JsonValue
  public String code() {
    return code;
  }

  public static FixtureScenario fromCode(String code) {
    return CodedEnum.fromCode(FixtureScenario.class, code);
  }
}
