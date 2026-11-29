package com.aiskincare.backend.common.enums;

import com.fasterxml.jackson.annotation.JsonValue;

/** 성분 후보 보류 사유 (new_new 기획 3.4 holdReason) */
public enum CandidateHoldReason implements CodedEnum {
  SIMULTANEOUS_CHANGES("simultaneous_changes"),
  INSUFFICIENT_RECORDS("insufficient_records"),
  AVOID_LISTED("avoid_listed");

  private final String code;

  CandidateHoldReason(String code) {
    this.code = code;
  }

  @Override
  @JsonValue
  public String code() {
    return code;
  }

  public static CandidateHoldReason fromCode(String code) {
    return CodedEnum.fromCode(CandidateHoldReason.class, code);
  }
}
