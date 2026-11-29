package com.aiskincare.backend.common.enums;

import com.fasterxml.jackson.annotation.JsonValue;

/** 피부 상태 지표 4종 (추가기획 1.4) — AI {@code metrics} 키 그대로. 선언 순서가 summary 순서다. */
public enum SkinMetric implements CodedEnum {
  MOISTURE("moisture", false),
  ELASTICITY("elasticity", false),
  PIGMENTATION("pigmentation", true),
  PORE("pore", true);

  private final String code;
  private final boolean lowerIsBetter;

  SkinMetric(String code, boolean lowerIsBetter) {
    this.code = code;
    this.lowerIsBetter = lowerIsBetter;
  }

  @Override
  @JsonValue
  public String code() {
    return code;
  }

  /** 색소침착·모공은 측정값이 낮을수록 좋다 → 점수는 100 − 측정값 */
  public boolean lowerIsBetter() {
    return lowerIsBetter;
  }

  public static SkinMetric fromCode(String code) {
    return CodedEnum.fromCode(SkinMetric.class, code);
  }
}
