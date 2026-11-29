package com.aiskincare.backend.common.enums;

import com.fasterxml.jackson.annotation.JsonValue;

/** 추적 기록이 그래프에 쓰이지 않는 이유 (new_new 기획 3.2 invalidReason) */
public enum TrackingInvalidReason implements CodedEnum {
  FAILED("failed"),
  NOT_MEASURED("not_measured"),
  DEMO("demo"),
  SIDE_CAPTURE("side_capture");

  private final String code;

  TrackingInvalidReason(String code) {
    this.code = code;
  }

  @Override
  @JsonValue
  public String code() {
    return code;
  }

  public static TrackingInvalidReason fromCode(String code) {
    return CodedEnum.fromCode(TrackingInvalidReason.class, code);
  }
}
