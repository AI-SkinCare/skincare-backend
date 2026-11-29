package com.aiskincare.backend.tracking.dto;

import com.aiskincare.backend.common.enums.AnalysisStatus;
import com.aiskincare.backend.common.enums.CandidateHoldReason;
import com.aiskincare.backend.common.enums.CandidateStatus;
import com.aiskincare.backend.common.enums.InsightReason;
import com.aiskincare.backend.common.enums.InsightStatus;
import com.aiskincare.backend.common.enums.ObservationKind;
import com.aiskincare.backend.common.enums.ProductEventType;
import com.aiskincare.backend.common.enums.TrackingInvalidReason;
import com.aiskincare.backend.common.enums.TrackingMetric;
import com.aiskincare.backend.common.enums.TrackingPeriod;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** new_new 기획 3절 — 피부 추적(15)·인사이트(16)·성분 후보(17) 응답. 날짜는 사용자 시간대(tz)의 YYYY-MM-DD */
public final class TrackingResponses {
  private TrackingResponses() {}

  private static final String ULID_EXAMPLE = "01J9Z3K5V8Q2M4N6P8R0S2T4V6";

  // ── 15 GET /tracking ──

  public record MetricOption(
      TrackingMetric code,
      @Schema(example = "종합") String label,
      @Schema(description = "false면 그 metric으로 요청해도 points: [] — 앱은 칩을 비활성 + \"검증 중\"")
          boolean available) {}

  public record TrackingPoint(
      @Schema(example = "2026-11-24") String date,
      @Schema(example = ULID_EXAMPLE, description = "그날의 대표 분석(유효한 분석 중 가장 늦게 찍은 것)")
          String analysisId,
      @Schema(example = "61", description = "좋은 방향 점수 0–100 (결과 화면과 같은 값)") int value) {}

  public record TrackingAnalysis(
      @Schema(example = ULID_EXAMPLE) String analysisId,
      @Schema(example = "2026-11-29T00:12:33Z") String createdAt,
      AnalysisStatus status,
      boolean valid,
      @Schema(nullable = true, description = "valid=false일 때만") TrackingInvalidReason invalidReason,
      @Schema(example = "아토피", description = "분류 참고 라벨(한글)") String diseaseLabel,
      @Schema(nullable = true, example = "63", description = "측정했으면 종합 점수(데모 포함), 아니면 null")
          Integer overallScore,
      boolean isDemo,
      @Schema(nullable = true, example = "6", description = "그 분석 설문 sleepHours")
          Integer sleepHours,
      @Schema(example = "3", description = "그 분석 설문 currentProducts 개수") int productCount) {}

  public record TrackingDay(
      @Schema(example = "2026-11-29") String date,
      @Schema(nullable = true, description = "그날 유효한 분석이 없으면 null") String representativeAnalysisId,
      @Schema(description = "그날 분석, 시간 오름차순") List<TrackingAnalysis> analyses) {}

  public record ProductEvent(
      @Schema(example = "2026-11-24", description = "뒤 분석의 날짜") String date,
      ProductEventType type,
      @Schema(example = "레티놀 세럼", description = "그 제품이 처음 나온 분석의 표기") String product,
      @Schema(example = ULID_EXAMPLE) String analysisId,
      @Schema(example = ULID_EXAMPLE, description = "비교한 앞 분석 — 실제 변경 시점은 두 분석 사이 어딘가")
          String previousAnalysisId) {}

  public record TrackingView(
      TrackingPeriod period,
      @Schema(example = "2026-10-31") String from,
      @Schema(example = "2026-11-29") String to,
      @Schema(example = "Asia/Seoul") String tz,
      TrackingMetric metric,
      @Schema(description = "항상 5개, 종합·수분·탄력·색소침착·모공 순서") List<MetricOption> metrics,
      @Schema(description = "유효한 분석이 있는 날만, 날짜 오름차순, 하루 최대 1개. 없는 날은 넣지 않는다")
          List<TrackingPoint> points,
      @Schema(description = "분석이 있는 날만, 날짜 내림차순. 유효하지 않은 분석도 포함") List<TrackingDay> days,
      @Schema(description = "기간 안 연속한 두 분석의 currentProducts 차이. 날짜 오름차순")
          List<ProductEvent> productEvents) {}

  // ── 16 GET /insights ──

  public record WithheldReason(
      InsightReason code, @Schema(description = "화면에 그대로 표시하는 문장") String message) {}

  public record InsightBasis(
      @Schema(example = "9", description = "기간 안 분석 수") int analysisCount,
      @Schema(example = "7", description = "기간 안 유효한 날 수") int validDayCount,
      TrackingMetric metric) {}

  public record DayGroup(
      @Schema(example = "수면 6시간 미만") String label,
      @Schema(example = "3") int days,
      @Schema(example = "57") int average) {}

  public record DaySpan(@Schema(example = "3") int days, @Schema(example = "58") int average) {}

  /** kind=sleep이면 groupA·groupB, kind=product면 product·eventDate·type·before·after */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record Evidence(
      DayGroup groupA,
      DayGroup groupB,
      String product,
      String eventDate,
      ProductEventType type,
      DaySpan before,
      DaySpan after,
      @Schema(description = "근거로 쓴 대표 분석") List<String> analysisIds) {}

  public record Observation(ObservationKind kind, String text, Evidence evidence) {}

  public record InsightView(
      TrackingPeriod period,
      @Schema(example = "2026-10-31") String from,
      @Schema(example = "2026-11-29") String to,
      InsightStatus status,
      @Schema(description = "보류 사유. generated여도 일부 관찰이 보류되면 남는다")
          List<WithheldReason> withheldReasons,
      InsightBasis basis,
      List<Observation> observations,
      @Schema(description = "다음 행동 문장. 항상 1개 이상") List<String> nextActions) {}

  // ── 17 GET /ingredient-candidates ──

  public record CandidateProduct(
      @Schema(example = "비타 토너", description = "설문에 쓴 이름") String name,
      @Schema(example = "○○ 비타 토너 200ml", description = "전성분 데이터의 제품명") String matchedProduct,
      @Schema(example = "2026-11-10") String usedFrom,
      @Schema(example = "2026-11-29") String usedTo,
      @Schema(example = "6") int analysisCount) {}

  public record Candidate(
      @Schema(example = "나이아신아마이드") String ingredient,
      CandidateStatus status,
      @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(nullable = true, description = "hold일 때만")
          CandidateHoldReason holdReason,
      String reason,
      List<CandidateProduct> products,
      List<String> analysisIds) {}

  public record UnmatchedProduct(
      @Schema(example = "엄마가 준 크림") String name, @Schema(example = "2026-11-29") String lastSeen) {}

  public record IngredientCandidatesView(
      @Schema(example = "2026-11-29") String asOf,
      @Schema(description = "watch → hold, 그 안에서 analysisCount 내림차순") List<Candidate> candidates,
      @Schema(description = "전성분을 찾지 못한 제품 — 성분 판단에 쓰지 않는다")
          List<UnmatchedProduct> unmatchedProducts) {}
}
