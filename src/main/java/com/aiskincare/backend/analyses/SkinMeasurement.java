package com.aiskincare.backend.analyses;

import com.aiskincare.backend.aiclient.AiModels.SkinMetricsResult;
import com.aiskincare.backend.common.enums.MeasurementStatus;
import com.aiskincare.backend.common.enums.MeasurementUnavailableReason;
import java.util.Map;

/**
 * 저장한 피부 상태 측정 (analysis_measurements, 추가기획 1.4·1.6). metrics는 AI 0–1 원본(부위 → 4개 지표)이고 점수·등급은 읽을 때
 * {@link MeasurementScores}로 계산한다. measured가 아니면 metrics·overallScore·confidence·modelVersion은
 * null이다.
 */
public record SkinMeasurement(
    MeasurementStatus status,
    MeasurementUnavailableReason unavailableReason,
    boolean demo,
    Double confidence,
    Boolean calibrationApplied,
    String modelVersion,
    Integer inferenceMs,
    Map<String, Map<String, Double>> metrics,
    Integer overallScore) {

  public static SkinMeasurement measured(SkinMetricsResult result) {
    return new SkinMeasurement(
        MeasurementStatus.MEASURED,
        null,
        result.stub(),
        result.confidence(),
        result.calibrationApplied(),
        result.modelVersion(),
        result.inferenceMs(),
        result.metrics(),
        MeasurementScores.overallOfRaw(result.metrics().get(SkinMetricsResult.FULL_FACE)));
  }

  public static SkinMeasurement unavailable(MeasurementUnavailableReason reason) {
    return new SkinMeasurement(
        MeasurementStatus.UNAVAILABLE, reason, false, null, null, null, null, null, null);
  }

  /** 측면 사진 — AI를 부르지 않는다 */
  public static SkinMeasurement notSupported() {
    return new SkinMeasurement(
        MeasurementStatus.NOT_SUPPORTED,
        MeasurementUnavailableReason.SIDE_CAPTURE,
        false,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  public boolean measured() {
    return status == MeasurementStatus.MEASURED;
  }
}
