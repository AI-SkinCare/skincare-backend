package com.aiskincare.backend.common.enums;

import com.fasterxml.jackson.annotation.JsonValue;

/** 인사이트 상태 (new_new 기획 3.3) — 관찰이 1개 이상이면 generated */
public enum InsightStatus implements CodedEnum {
  GENERATED("generated"),
  WITHHELD("withheld");

  private final String code;

  InsightStatus(String code) {
    this.code = code;
  }

  @Override
  @JsonValue
  public String code() {
    return code;
  }

  public static InsightStatus fromCode(String code) {
    return CodedEnum.fromCode(InsightStatus.class, code);
  }
}
