package com.aiskincare.backend.aiclient;

import com.aiskincare.backend.common.enums.MeasurementUnavailableReason;
import com.aiskincare.backend.common.error.ErrorCode;
import org.slf4j.event.Level;

/**
 * TRD §12.5 — AI 결과 → 백엔드 코드.
 *
 * <pre>
 * | AI 결과                | 분류 (POST /analyses 안)    | 추천 (워커)                       |
 * | 401 E1001             | 503 E3001 + ERROR          | FAILED E3001 + ERROR             |
 * | 413 E2003 / 415 E2004 | 그대로                      | —                                |
 * | 422 E2001 / E2002     | 그대로 (AI 문구 우선)         | —                                |
 * | 422 E4002             | 500 E4001 + ERROR          | FAILED E4001, 재시도 없음          |
 * | 503 E3001 (분류기 꺼짐) | 그대로                      | 5초 후 1회 재시도 → FAILED E3001    |
 * | 503 E3003             | 그대로                      | 5초 후 1회 재시도 → FAILED E3003    |
 * | 504 E3002             | 그대로                      | 재시도 없이 FAILED E3002           |
 * | connection            | 즉시 1회 재시도 → 503 E3001   | 5초 후 1회 재시도 → FAILED E3001    |
 * | timeout (우리 쪽·524)   | 503 E3001                  | 재시도 없이 FAILED E3002           |
 * | invalid_response      | 500 E4001 + ERROR          | FAILED E4001 + ERROR             |
 * | 그 밖의 4xx/5xx         | 500 E4001 + ERROR          | FAILED E4001 + ERROR             |
 * </pre>
 *
 * 사용자 사진 문제(E2xxx)는 INFO, AI·연결 문제는 WARN, 백엔드·계약 문제는 ERROR로 남긴다.
 *
 * <p>피부 측정(/infer/skin-metrics, 추가기획 1.5)은 실패해도 분석을 막지 않는다 — 오류 코드 대신
 * measurement.unavailableReason으로 남긴다: timeout → timeout, invalid_response →
 * invalid_response(ERROR), 그 밖 → ai_error. 연결 오류만 즉시 1회 재시도한다(분류와 같음). 401·422 E4002는 백엔드 설정·변환 문제라
 * ERROR.
 */
public final class AiErrorMapper {
  private AiErrorMapper() {}

  public record ClassifyFailure(ErrorCode code, Level logLevel, String message) {}

  public record RecommendFailure(ErrorCode code, Level logLevel) {}

  public record SkinMetricsFailure(MeasurementUnavailableReason reason, Level logLevel) {}

  private static final ClassifyFailure INTERNAL =
      new ClassifyFailure(ErrorCode.E4001, Level.ERROR, null);

  public static ClassifyFailure classify(AiError error) {
    switch (error.kind()) {
      case CONNECTION, TIMEOUT:
        return new ClassifyFailure(ErrorCode.E3001, Level.WARN, null);
      case INVALID_RESPONSE:
        return INTERNAL;
      case HTTP:
        break;
    }
    int status = error.status() == null ? 0 : error.status();
    String code = error.code();
    return switch (status) {
      // 401을 그대로 내보내면 앱이 로그아웃시킨다
      case 401 -> new ClassifyFailure(ErrorCode.E3001, Level.ERROR, null);
      case 413 -> new ClassifyFailure(ErrorCode.E2003, Level.INFO, null);
      case 415 -> new ClassifyFailure(ErrorCode.E2004, Level.INFO, null);
      case 422 ->
          "E2001".equals(code) || "E2002".equals(code)
              ? new ClassifyFailure(
                  ErrorCode.valueOf(code),
                  Level.INFO,
                  error.aiMessage() == null || error.aiMessage().isBlank()
                      ? null
                      : error.aiMessage())
              : INTERNAL; // E4002 = 백엔드 변환 버그
      case 503 ->
          "E3001".equals(code) || "E3003".equals(code)
              ? new ClassifyFailure(ErrorCode.valueOf(code), Level.WARN, null)
              : INTERNAL;
      case 504 ->
          "E3002".equals(code) ? new ClassifyFailure(ErrorCode.E3002, Level.WARN, null) : INTERNAL;
      default -> INTERNAL;
    };
  }

  /** 분류: 연결 오류만 즉시 1회 재시도 */
  public static boolean classifyRetryable(AiError error) {
    return error.kind() == AiError.Kind.CONNECTION;
  }

  public static RecommendFailure recommend(AiError error) {
    switch (error.kind()) {
      case CONNECTION:
        return new RecommendFailure(ErrorCode.E3001, Level.WARN);
      case TIMEOUT:
        return new RecommendFailure(ErrorCode.E3002, Level.WARN);
      case INVALID_RESPONSE:
        return new RecommendFailure(ErrorCode.E4001, Level.ERROR);
      case HTTP:
        break;
    }
    int status = error.status() == null ? 0 : error.status();
    if (status == 401) return new RecommendFailure(ErrorCode.E3001, Level.ERROR);
    if (status == 503 && ("E3001".equals(error.code()) || "E3003".equals(error.code()))) {
      return new RecommendFailure(ErrorCode.valueOf(error.code()), Level.WARN);
    }
    if (status == 504 && "E3002".equals(error.code())) {
      return new RecommendFailure(ErrorCode.E3002, Level.WARN);
    }
    return new RecommendFailure(ErrorCode.E4001, Level.ERROR);
  }

  /** 추천: 연결 오류·503만 5초 후 1회. 504·422·우리 쪽 타임아웃은 재시도 금지 */
  public static boolean recommendRetryable(AiError error) {
    return error.kind() == AiError.Kind.CONNECTION
        || (error.kind() == AiError.Kind.HTTP && Integer.valueOf(503).equals(error.status()));
  }

  public static SkinMetricsFailure skinMetrics(AiError error) {
    return switch (error.kind()) {
      case TIMEOUT -> new SkinMetricsFailure(MeasurementUnavailableReason.TIMEOUT, Level.WARN);
      case INVALID_RESPONSE ->
          new SkinMetricsFailure(MeasurementUnavailableReason.INVALID_RESPONSE, Level.ERROR);
      case CONNECTION -> new SkinMetricsFailure(MeasurementUnavailableReason.AI_ERROR, Level.WARN);
      case HTTP -> {
        boolean ours =
            Integer.valueOf(401).equals(error.status())
                || (Integer.valueOf(422).equals(error.status()) && "E4002".equals(error.code()));
        yield new SkinMetricsFailure(
            MeasurementUnavailableReason.AI_ERROR, ours ? Level.ERROR : Level.WARN);
      }
    };
  }
}
