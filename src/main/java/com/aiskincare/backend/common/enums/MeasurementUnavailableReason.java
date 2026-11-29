package com.aiskincare.backend.common.enums;

import com.fasterxml.jackson.annotation.JsonValue;

/** measurement.unavailableReason (추가기획 1.4) — unavailable·not_supported일 때만. */
public enum MeasurementUnavailableReason implements CodedEnum {
  AI_ERROR("ai_error"),
  TIMEOUT("timeout"),
  INVALID_RESPONSE("invalid_response"),
  SIDE_CAPTURE("side_capture");

  private final String code;

  MeasurementUnavailableReason(String code) {
    this.code = code;
  }

  @Override
  @JsonValue
  public String code() {
    return code;
  }

  public static MeasurementUnavailableReason fromCode(String code) {
    return CodedEnum.fromCode(MeasurementUnavailableReason.class, code);
  }
}
