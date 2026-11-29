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
  MEASURE_FAIL("measure-fail");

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
