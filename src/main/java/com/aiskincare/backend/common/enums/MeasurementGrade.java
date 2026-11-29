package com.aiskincare.backend.common.enums;

import com.fasterxml.jackson.annotation.JsonValue;

/** 피부 상태 등급 (추가기획 1.4) — 점수 70–100 양호, 40–69 보통, 0–39 관리 필요. 화면은 색이 아닌 텍스트로 구분한다. */
public enum MeasurementGrade implements CodedEnum {
  GOOD("good"),
  NORMAL("normal"),
  CARE("care");

  private final String code;

  MeasurementGrade(String code) {
    this.code = code;
  }

  @Override
  @JsonValue
  public String code() {
    return code;
  }

  public static MeasurementGrade fromCode(String code) {
    return CodedEnum.fromCode(MeasurementGrade.class, code);
  }
}
