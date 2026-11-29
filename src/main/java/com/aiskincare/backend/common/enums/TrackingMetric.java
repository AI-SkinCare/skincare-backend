package com.aiskincare.backend.common.enums;

import com.fasterxml.jackson.annotation.JsonValue;

/** 피부 추적 지표 (new_new 기획 3.1) — 값은 측정의 좋은 방향 점수. 선언 순서가 metrics 응답 순서다 */
public enum TrackingMetric implements CodedEnum {
  OVERALL("overall", "종합"),
  MOISTURE("moisture", "수분"),
  ELASTICITY("elasticity", "탄력"),
  PIGMENTATION("pigmentation", "색소침착"),
  PORE("pore", "모공");

  private final String code;
  private final String label;

  TrackingMetric(String code, String label) {
    this.code = code;
    this.label = label;
  }

  @Override
  @JsonValue
  public String code() {
    return code;
  }

  public String label() {
    return label;
  }

  public static TrackingMetric fromCode(String code) {
    return CodedEnum.fromCode(TrackingMetric.class, code);
  }
}
