package com.aiskincare.backend.common.enums;

import com.fasterxml.jackson.annotation.JsonValue;

/** 인사이트 관찰 종류 (new_new 기획 3.3) */
public enum ObservationKind implements CodedEnum {
  SLEEP("sleep"),
  PRODUCT("product");

  private final String code;

  ObservationKind(String code) {
    this.code = code;
  }

  @Override
  @JsonValue
  public String code() {
    return code;
  }

  public static ObservationKind fromCode(String code) {
    return CodedEnum.fromCode(ObservationKind.class, code);
  }
}
