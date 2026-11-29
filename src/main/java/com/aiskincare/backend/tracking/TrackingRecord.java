package com.aiskincare.backend.tracking;

import com.aiskincare.backend.common.enums.AnalysisStatus;
import com.aiskincare.backend.common.enums.MeasurementStatus;
import com.aiskincare.backend.common.enums.SkinMetric;
import com.aiskincare.backend.common.enums.TrackingInvalidReason;
import com.aiskincare.backend.common.enums.TrackingMetric;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 추적 계산에 쓰는 분석 1건 (new_new 기획 0절 — 새 입력 없이 저장된 설문 + AI 결과만). scores는 측정의 좋은 방향 점수이고 measured가 아니면
 * 비어 있다.
 */
public record TrackingRecord(
    String analysisId,
    Instant createdAt,
    AnalysisStatus status,
    String diseaseLabel,
    String captureView,
    Integer sleepHours,
    List<String> currentProducts,
    List<String> avoidIngredients,
    MeasurementStatus measurementStatus,
    boolean demo,
    Integer overallScore,
    Map<SkinMetric, Integer> scores) {

  public TrackingRecord {
    currentProducts = currentProducts == null ? List.of() : List.copyOf(currentProducts);
    avoidIngredients = avoidIngredients == null ? List.of() : List.copyOf(avoidIngredients);
    scores = scores == null ? Map.of() : Map.copyOf(scores);
  }

  boolean measured() {
    return measurementStatus == MeasurementStatus.MEASURED;
  }

  boolean side() {
    return "side".equals(captureView);
  }

  /** new_new 3.1 "유효한 분석" — FAILED 아님, 실측(데모 아님), 정면. 아니면 이유 */
  TrackingInvalidReason invalidReason() {
    if (status == AnalysisStatus.FAILED) return TrackingInvalidReason.FAILED;
    if (side()) return TrackingInvalidReason.SIDE_CAPTURE;
    if (!measured()) return TrackingInvalidReason.NOT_MEASURED;
    if (demo) return TrackingInvalidReason.DEMO;
    return null;
  }

  boolean valid() {
    return invalidReason() == null;
  }

  Integer value(TrackingMetric metric) {
    if (!measured()) return null;
    return switch (metric) {
      case OVERALL -> overallScore;
      case MOISTURE -> scores.get(SkinMetric.MOISTURE);
      case ELASTICITY -> scores.get(SkinMetric.ELASTICITY);
      case PIGMENTATION -> scores.get(SkinMetric.PIGMENTATION);
      case PORE -> scores.get(SkinMetric.PORE);
    };
  }

  /** 설문에 제품을 하나도 적지 않은 분석은 "다 끊음"이 아니라 미입력이다 (new_new 3.2, 5절 #4) */
  boolean productsAnswered() {
    return !currentProducts.isEmpty();
  }
}
