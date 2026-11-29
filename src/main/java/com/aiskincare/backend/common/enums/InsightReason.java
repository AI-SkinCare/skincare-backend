package com.aiskincare.backend.common.enums;

import com.fasterxml.jackson.annotation.JsonValue;

/** 인사이트 보류 사유 (new_new 기획 3.3 withheldReasons[].code) */
public enum InsightReason implements CodedEnum {
  INSUFFICIENT_RECORDS("insufficient_records"),
  NO_SLEEP_RECORDS("no_sleep_records"),
  SIMULTANEOUS_CHANGES("simultaneous_changes"),
  NO_PRODUCT_CHANGES("no_product_changes"),
  DEMO_ONLY("demo_only"),
  NO_MEASUREMENT("no_measurement");

  private final String code;

  InsightReason(String code) {
    this.code = code;
  }

  @Override
  @JsonValue
  public String code() {
    return code;
  }

  public static InsightReason fromCode(String code) {
    return CodedEnum.fromCode(InsightReason.class, code);
  }
}
