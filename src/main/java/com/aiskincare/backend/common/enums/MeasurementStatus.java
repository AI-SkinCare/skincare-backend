package com.aiskincare.backend.common.enums;

import com.fasterxml.jackson.annotation.JsonValue;

/** measurement.status (추가기획 1.4) — 측정 여부. 분석 status와 무관하게 접수 때 정해지고 바뀌지 않는다. */
public enum MeasurementStatus implements CodedEnum {
  MEASURED("measured"),
  UNAVAILABLE("unavailable"),
  NOT_SUPPORTED("not_supported");

  private final String code;

  MeasurementStatus(String code) {
    this.code = code;
  }

  @Override
  @JsonValue
  public String code() {
    return code;
  }

  public static MeasurementStatus fromCode(String code) {
    return CodedEnum.fromCode(MeasurementStatus.class, code);
  }
}
