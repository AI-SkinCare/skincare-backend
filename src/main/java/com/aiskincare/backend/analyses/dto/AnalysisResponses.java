package com.aiskincare.backend.analyses.dto;

import com.aiskincare.backend.aiclient.AiModels.Explanation;
import com.aiskincare.backend.aiclient.AiModels.Generation;
import com.aiskincare.backend.aiclient.AiModels.Ingredient;
import com.aiskincare.backend.aiclient.AiModels.PhotoSkinIndex;
import com.aiskincare.backend.aiclient.AiModels.RoutineStep;
import com.aiskincare.backend.analyses.NormalizedSurvey;
import com.aiskincare.backend.analyses.SkinReferenceScores;
import com.aiskincare.backend.common.enums.AnalysisStatus;
import com.aiskincare.backend.common.enums.Concern;
import com.aiskincare.backend.common.enums.DiseaseLabel;
import com.aiskincare.backend.common.enums.MeasurementGrade;
import com.aiskincare.backend.common.enums.MeasurementRoi;
import com.aiskincare.backend.common.enums.MeasurementStatus;
import com.aiskincare.backend.common.enums.MeasurementUnavailableReason;
import com.aiskincare.backend.common.enums.RecommendationStatus;
import com.aiskincare.backend.common.enums.SkinMetric;
import com.aiskincare.backend.common.enums.SkinType;
import com.aiskincare.backend.common.enums.TrendReason;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;

/** TRD §10 응답 모양. Swagger(/api/docs-json)가 실제 계약이고 앱이 이것으로 타입을 만든다. */
public final class AnalysisResponses {
  private AnalysisResponses() {}

  private static final String ULID_EXAMPLE = "01J9Z3K5V8Q2M4N6P8R0S2T4V6";

  /** POST /infer/disease 분류 결과를 camelCase로 (개정 A.1·B.1). 참고 정보이며 진단이 아니다 */
  public record Disease(
      @Schema(example = "아토피", description = "AI 분류 라벨(한글)") String label,
      @Schema(implementation = DiseaseLabel.class) DiseaseLabel labelEn,
      @Schema(example = "0.9", description = "모델 분류 점수 0–1. 질환 확률이 아니다 — 화면엔 백분율 + '모델 분류 점수'")
          double confidence,
      @Schema(description = "점수가 AI 임계값(0.6) 미만이면 true") boolean uncertain,
      @Schema(description = "6종 라벨(한글) → 0–1, 건선·아토피·여드름·정상·주사·지루 순서")
          Map<String, Double> probabilities,
      @Schema(example = "densenet121_s2_3ea9506") String modelVersion,
      @Schema(example = "45") int inferenceMs,
      @Schema(description = "선택형 모델 참고 영역. 병변 위치·중증도 정답이 아니며 원본 얼굴을 포함하지 않음")
          Explanation explanation) {}

  public record CodeLabel<T>(
      T code, @Schema(description = "AI 라벨. 화면 표기는 앱이 code로 매핑") String label) {}

  /** recommendationStatus가 generated(COMPLETED)일 때만 있다 */
  public record Recommendation(
      CodeLabel<SkinType> skinType,
      List<CodeLabel<Concern>> concerns,
      @Schema(description = "개수 가변(0개 이상). purpose는 null일 수 있다") List<Ingredient> ingredients,
      List<RoutineStep> routine,
      @Schema(description = "생성된 설명 — 검증된 근거가 아니다") List<String> reasoning,
      String answer,
      List<String> inputNotes,
      String disclaimer,
      @Schema(description = "표현 필터 개입 여부. 화면 비표시(분석용)") boolean filtered,
      @Schema(description = "대체 답변 여부. generation.origin으로 근거 카드/규칙 기반을 구별") boolean usedFallback,
      @Schema(example = "rec_sllm_v2") String modelVersion,
      @Schema(example = "43000") int inferenceMs) {}

  public record AnalysisError(
      @Schema(allowableValues = {"E3001", "E3002", "E3003", "E4001"}) String code,
      @Schema(example = "추천을 만들지 못했어요. 다시 시도해 주세요.") String message) {}

  /** POST /analyses·재요청·GET /analyses/{id}가 같이 쓰는 모양 (개정 B.1 + 기존 대기·시간·설문 필드) */
  public record AnalysisView(
      @Schema(example = ULID_EXAMPLE) String analysisId,
      @Schema(description = "작업 상태 (대문자)") AnalysisStatus status,
      @Schema(description = "접수 때 저장한 분류. 상태와 무관하게 항상 포함") Disease disease,
      @Schema(
              nullable = true,
              description =
                  "COMPLETED(generated)·WITHHELD(uncertain·no_concern·quality_rejected)일 때만")
          RecommendationStatus recommendationStatus,
      @Schema(nullable = true, description = "COMPLETED일 때만") Recommendation recommendation,
      @Schema(description = "AI 안내 문장. COMPLETED·WITHHELD일 때 채워지고 그 밖에는 []") List<String> guidance,
      @Schema(nullable = true, description = "FAILED일 때만") AnalysisError error,
      @Schema(nullable = true, description = "QUEUED일 때만. 내 앞 QUEUED 건수 + 1") Long queuePosition,
      @Schema(nullable = true, description = "QUEUED일 때만. round(queuePosition × 최근 평균 추천ms / 1000)")
          Long estimatedWaitSec,
      @Schema(example = "2026-10-16T09:12:33Z") String createdAt,
      @Schema(example = "2026-10-16T09:13:21Z", nullable = true) String completedAt,
      @Schema(description = "저장한 정규화 설문(클라이언트 코드). 앱이 다음 분석의 기본값으로 쓴다") NormalizedSurvey survey,
      @Schema(description = "AI 생성 출처와 품질 정보. not_generated는 미생성, 구버전 출처는 null")
          Generation generation,
      @JsonInclude(JsonInclude.Include.NON_NULL)
          @Schema(description = "사진에서 직접 확인한 각질과 설문을 바탕으로 계산한 100점 기준 참고 점수")
          SkinReferenceScores skinScores,
      @Schema(nullable = true, description = "피부 상태 측정(추가기획 1.4). 이 기능 전에 만든 분석만 null — 앱은 섹션을 숨긴다")
          Measurement measurement,
      @JsonInclude(JsonInclude.Include.NON_NULL)
          @Schema(description = "검증을 통과한 정면 사진 기반 피부 참고 점수와 산식 버전")
          PhotoSkinIndex photoSkinIndex) {}

  /** 지표 한 줄. 막대 길이·등급은 score(좋은 방향) 기준 */
  public record MetricScore(
      SkinMetric metric,
      @Schema(example = "38", description = "원래 측정값 0–100 (AI 0–1 × 100 사사오입)") int value,
      @Schema(example = "62", description = "좋은 방향 점수. lowerIsBetter면 100 − value") int score,
      MeasurementGrade grade,
      @Schema(description = "색소침착·모공은 true — 앱은 \"측정값 NN · 낮을수록 좋아요\" 표시") boolean lowerIsBetter) {}

  public record RoiScore(
      MeasurementRoi roi,
      @Schema(example = "61") int overallScore,
      MeasurementGrade grade,
      @Schema(description = "moisture·elasticity·pigmentation·pore 순서 4개")
          List<MetricScore> summary) {}

  /**
   * 추가기획 1.4 — 객체가 있으면 키는 항상 모두 있다(값만 null 또는 []). 분석 status와 무관하게 접수 순간부터 같은 값이고 폴링 중에 바뀌지 않는다.
   * 점수·등급은 서버가 계산한다.
   */
  public record Measurement(
      MeasurementStatus status,
      @Schema(description = "AI stub 값이면 true — \"데모 값\" 배지 필수, 비교 대상 제외") boolean isDemo,
      @Schema(
              nullable = true,
              example = "63",
              description = "summary[].score 4개 평균(사사오입). measured가 아니면 null")
          Integer overallScore,
      @Schema(nullable = true, description = "70–100 good, 40–69 normal, 0–39 care")
          MeasurementGrade grade,
      @Schema(description = "항상 moisture·elasticity·pigmentation·pore 순서 4개. measured가 아니면 []")
          List<MetricScore> summary,
      @Schema(
              description =
                  "검출된 부위만 forehead·glabella·cheek_left·cheek_right·chin 순서. 데모 값이면 [] 일 수 있음")
          List<RoiScore> byRoi,
      @Schema(nullable = true, description = "운영 기록용, 화면 비표시") Double confidence,
      @Schema(nullable = true, example = "skin_reg_v1", description = "운영 기록용, 화면 비표시")
          String modelVersion,
      @Schema(nullable = true, description = "unavailable·not_supported일 때만")
          MeasurementUnavailableReason unavailableReason) {}

  /** 이력 목록용 요약 (summary·byRoi 제외) */
  public record MeasurementSummary(
      MeasurementStatus status,
      boolean isDemo,
      @Schema(nullable = true, example = "63") Integer overallScore,
      @Schema(nullable = true) MeasurementGrade grade) {}

  public record ListItem(
      @Schema(example = ULID_EXAMPLE) String analysisId,
      @Schema(example = "2026-10-16T09:12:33Z") String createdAt,
      AnalysisStatus status,
      @Schema(nullable = true) RecommendationStatus recommendationStatus,
      Disease disease,
      @Schema(description = "COMPLETED면 추천 고민 코드, 아니면 []") List<Concern> concerns,
      @JsonInclude(JsonInclude.Include.NON_NULL)
          @Schema(description = "피부 종합 참고 점수", minimum = "0", maximum = "100")
          Integer skinConditionScore,
      @Schema(nullable = true, description = "피부 상태 측정 요약. 측정 행이 없는 구버전 분석은 null")
          MeasurementSummary measurement,
      @JsonInclude(JsonInclude.Include.NON_NULL) PhotoSkinIndex photoSkinIndex) {}

  public record PageInfo(
      @Schema(example = "1") int page,
      @Schema(example = "20") int size,
      @Schema(example = "3") long totalItems,
      @Schema(example = "1", description = "ceil(totalItems / size), 0건이면 0") long totalPages) {}

  public record AnalysisList(List<ListItem> items, PageInfo page) {}

  /** 좋은 방향 점수(summary[].score) — 비교 화면의 막대 두 개에 그대로 쓴다 */
  public record TrendScores(
      @Schema(example = "61") int moisture,
      @Schema(example = "74") int elasticity,
      @Schema(example = "62") int pigmentation,
      @Schema(example = "55") int pore) {}

  public record TrendPoint(
      @Schema(example = ULID_EXAMPLE) String analysisId,
      @Schema(example = "2026-10-15T09:12:33Z") String createdAt,
      @Schema(example = "63") int overallScore,
      TrendScores scores) {}

  /** current − previous의 좋은 방향 점수 차이. 양수 = 좋아짐 (색소침착·모공도 같다) */
  public record TrendDelta(
      @Schema(example = "3") int overallScore,
      @Schema(example = "7") int moisture,
      @Schema(example = "2") int elasticity,
      @Schema(example = "2") int pigmentation,
      @Schema(example = "2") int pore) {}

  /**
   * GET /analyses/{id}/trend (추가기획 1.4, API 14) — {id}보다 앞선 같은 사용자의 분석 중 비교할 수 있는 가장 최근 것과 비교한다. 비교
   * 조건: measured, 데모 아님, 같은 촬영 구도. 앱은 comparable로 "이전 측정과 비교" 링크를 보일지 정한다.
   */
  public record TrendView(
      boolean comparable,
      @Schema(nullable = true, description = "comparable=false일 때만") TrendReason reason,
      @Schema(
              nullable = true,
              description = "current_not_measured·current_is_demo이면 null, no_previous면 있음")
          TrendPoint current,
      @Schema(nullable = true, description = "comparable=false면 null") TrendPoint previous,
      @Schema(nullable = true, description = "comparable=false면 null") TrendDelta delta) {}
}
