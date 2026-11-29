package com.aiskincare.backend.common.enums;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * measurement.byRoi[].roi (추가기획 1.4) — 앱에 내려 주는 부위. 선언 순서가 응답 순서다. AI의 eye_*·lip은 1차에서 내려 주지 않는다.
 */
public enum MeasurementRoi implements CodedEnum {
  FOREHEAD("forehead"),
  GLABELLA("glabella"),
  CHEEK_LEFT("cheek_left"),
  CHEEK_RIGHT("cheek_right"),
  CHIN("chin");

  private final String code;

  MeasurementRoi(String code) {
    this.code = code;
  }

  @Override
  @JsonValue
  public String code() {
    return code;
  }

  public static MeasurementRoi fromCode(String code) {
    return CodedEnum.fromCode(MeasurementRoi.class, code);
  }
}
