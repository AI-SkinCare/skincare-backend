package com.aiskincare.backend.common.enums;

import com.fasterxml.jackson.annotation.JsonValue;

/** 피부 추적 기간 (new_new 기획 3.1) — 오늘(사용자 시간대)을 포함한 N일 */
public enum TrackingPeriod implements CodedEnum {
  SEVEN_DAYS("7d"),
  THIRTY_DAYS("30d");

  private final String code;

  TrackingPeriod(String code) {
    this.code = code;
  }

  @Override
  @JsonValue
  public String code() {
    return code;
  }

  public static TrackingPeriod fromCode(String code) {
    return CodedEnum.fromCode(TrackingPeriod.class, code);
  }
}
