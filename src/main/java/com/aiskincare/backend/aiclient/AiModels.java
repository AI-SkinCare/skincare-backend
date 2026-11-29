package com.aiskincare.backend.aiclient;

import com.aiskincare.backend.common.enums.Concern;
import com.aiskincare.backend.common.enums.DiseaseLabel;
import com.aiskincare.backend.common.enums.FixtureScenario;
import com.aiskincare.backend.common.enums.RecommendationStatus;
import com.aiskincare.backend.common.enums.RoutineTime;
import com.aiskincare.backend.common.enums.SkinType;
import java.util.List;
import java.util.Map;

/** AI 서버 연동 모델 (TRD §12). AI 응답은 snake_case → 검증 후 이 타입들로 바꾼다. */
public final class AiModels {
  private AiModels() {}

  public record AiCallContext(String requestId, FixtureScenario scenario) {}

  /** GET /health. 분류기(disease_loaded)가 없으면 접수를 받을 수 없다 (TRD §12.6) */
  public record AiHealth(String status, boolean diseaseLoaded, boolean sideDinoLoaded) {
    public AiHealth(String status, boolean diseaseLoaded) {
      this(status, diseaseLoaded, false);
    }
  }

  public record ClassifyInput(byte[] image, String mimeType, String captureView) {
    public ClassifyInput(byte[] image, String mimeType) {
      this(image, mimeType, null);
    }
  }

  /**
   * POST /infer/disease 결과 (TRD §12.3). 값은 AI 원본 그대로 — 추천 호출·재시도 때 그대로 다시 보낸다. probabilities는
   * 라벨(한글) → 0–1, {@link DiseaseLabel} 순서.
   */
  public record DiseaseResult(
      DiseaseLabel label,
      double confidence,
      boolean uncertain,
      Map<String, Double> probabilities,
      String modelVersion,
      int inferenceMs,
      Explanation explanation,
      PhotoSkinIndex photoSkinIndex) {
    public DiseaseResult(
        DiseaseLabel label,
        double confidence,
        boolean uncertain,
        Map<String, Double> probabilities,
        String modelVersion,
        int inferenceMs,
        Explanation explanation) {
      this(
          label,
          confidence,
          uncertain,
          probabilities,
          modelVersion,
          inferenceMs,
          explanation,
          null);
    }

    public DiseaseResult(
        DiseaseLabel label,
        double confidence,
        boolean uncertain,
        Map<String, Double> probabilities,
        String modelVersion,
        int inferenceMs) {
      this(label, confidence, uncertain, probabilities, modelVersion, inferenceMs, null);
    }
  }

  public record SkinMetricsInput(byte[] image, String mimeType) {}

  /**
   * POST /infer/skin-metrics 결과 (추가기획 1.5). metrics는 부위 → 4개 지표(0–1, AI 원본). {@code full_face}는 항상
   * 있고, 4개 지표를 모두 가진 아는 부위만 {@link #ROIS} 순서로 담는다. 점수·등급은 analyses 쪽에서 계산한다.
   */
  public record SkinMetricsResult(
      Map<String, Map<String, Double>> metrics,
      double confidence,
      boolean calibrationApplied,
      boolean stub,
      String modelVersion,
      int inferenceMs) {
    public static final String FULL_FACE = "full_face";

    /** 지표 키 — 응답·저장 순서 */
    public static final List<String> METRICS =
        List.of("moisture", "elasticity", "pigmentation", "pore");

    /** AI가 아는 부위 (skincare-ai server/skin_regressor.py ROIS) — 이 밖의 부위는 무시한다 */
    public static final List<String> ROIS =
        List.of(
            FULL_FACE,
            "forehead",
            "glabella",
            "eye_left",
            "eye_right",
            "cheek_left",
            "cheek_right",
            "lip",
            "chin");
  }

  public record PhotoSkinIndex(int points, String version) {
    public static final String CURRENT_VERSION = "aihub-71645-cheek-r2-v1";
  }

  public record Explanation(
      boolean available,
      String method,
      String targetLabel,
      String modelVersion,
      String heatmapPngBase64,
      String interpretation,
      String unavailableReason) {}

  /**
   * POST /infer/disease-recommend 요청 (TRD §12.4). disease는 저장한 분류 JSON(snake_case), survey는 AI
   * 설문(미입력 키 생략). metrics는 보내지 않는다.
   */
  public record DiseaseRecommendRequest(Map<String, Object> disease, Map<String, Object> survey) {}

  public record Ingredient(
      String name,
      String purpose,
      int priority,
      String purposeSource,
      String purposeStatus,
      IngredientEvidence evidence) {
    public Ingredient(String name, String purpose, int priority) {
      this(name, purpose, priority, null, null, null);
    }

    public Ingredient(
        String name, String purpose, int priority, String purposeSource, String purposeStatus) {
      this(name, purpose, priority, purposeSource, purposeStatus, null);
    }
  }

  public record IngredientEvidence(
      String claimId,
      String version,
      String effect,
      String limitations,
      List<String> usageConditions,
      List<EvidenceSource> sources) {}

  public record EvidenceSource(String title, String url, String kind, String summary) {}

  /** AI provenance; missing legacy fields remain unknown, never inferred as model success. */
  public record Generation(
      String origin, String qualityStatus, String evidenceStatus, List<String> qualityIssues) {
    public static final Generation UNKNOWN = new Generation(null, null, null, List.of());

    public Generation {
      qualityIssues = qualityIssues == null ? List.of() : List.copyOf(qualityIssues);
    }
  }

  public record RoutineStep(int step, RoutineTime time, String action) {}

  /** 검증을 마치고 라벨을 코드로 바꾼 추천. warnings는 저장은 하되 WARN으로 남길 것 */
  public record RecommendResult(
      SkinType skinType,
      List<Concern> concerns,
      List<Ingredient> ingredients,
      List<RoutineStep> routine,
      List<String> reasoning,
      String answer,
      String disclaimer,
      boolean filtered,
      boolean usedFallback,
      List<String> inputNotes,
      String modelVersion,
      int inferenceMs,
      List<String> warnings) {}

  /**
   * /infer/disease-recommend 결과. recommendation은 generated일 때만 있고 보류(uncertain·no_concern)면 null
   */
  public record DiseaseRecommendResult(
      RecommendationStatus status,
      RecommendResult recommendation,
      List<String> guidance,
      Generation generation) {
    public DiseaseRecommendResult(
        RecommendationStatus status, RecommendResult recommendation, List<String> guidance) {
      this(status, recommendation, guidance, Generation.UNKNOWN);
    }
  }
}
