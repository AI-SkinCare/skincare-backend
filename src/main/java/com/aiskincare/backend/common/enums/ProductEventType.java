package com.aiskincare.backend.common.enums;

import com.fasterxml.jackson.annotation.JsonValue;

/** 제품 변화 (new_new 기획 3.2 productEvents[].type) */
public enum ProductEventType implements CodedEnum {
  ADDED("added"),
  STOPPED("stopped");

  private final String code;

  ProductEventType(String code) {
    this.code = code;
  }

  @Override
  @JsonValue
  public String code() {
    return code;
  }

  public static ProductEventType fromCode(String code) {
    return CodedEnum.fromCode(ProductEventType.class, code);
  }
}
