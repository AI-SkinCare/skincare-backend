package com.aiskincare.backend.common.enums;

import com.fasterxml.jackson.annotation.JsonValue;

/** GET /analyses/{id}/trend의 reason (추가기획 1.4) — comparable=false일 때만 */
public enum TrendReason implements CodedEnum {
  NO_PREVIOUS("no_previous"),
  CURRENT_NOT_MEASURED("current_not_measured"),
  CURRENT_IS_DEMO("current_is_demo");

  private final String code;

  TrendReason(String code) {
    this.code = code;
  }

  @Override
  @JsonValue
  public String code() {
    return code;
  }

  public static TrendReason fromCode(String code) {
    return CodedEnum.fromCode(TrendReason.class, code);
  }
}
