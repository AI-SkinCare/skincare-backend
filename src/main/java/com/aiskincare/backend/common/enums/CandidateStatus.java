package com.aiskincare.backend.common.enums;

import com.fasterxml.jackson.annotation.JsonValue;

/** 성분 후보 상태 (new_new 기획 3.4) — watch 계속 살펴볼 성분, hold 판단 보류 */
public enum CandidateStatus implements CodedEnum {
  WATCH("watch"),
  HOLD("hold");

  private final String code;

  CandidateStatus(String code) {
    this.code = code;
  }

  @Override
  @JsonValue
  public String code() {
    return code;
  }

  public static CandidateStatus fromCode(String code) {
    return CodedEnum.fromCode(CandidateStatus.class, code);
  }
}
