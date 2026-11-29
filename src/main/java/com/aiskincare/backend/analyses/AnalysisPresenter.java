package com.aiskincare.backend.analyses;

import com.aiskincare.backend.aiclient.AiModels.DiseaseResult;
import com.aiskincare.backend.aiclient.AiModels.SkinMetricsResult;
import com.aiskincare.backend.analyses.AnalysisRepository.ComparableMeasurement;
import com.aiskincare.backend.analyses.AnalysisRepository.ListRow;
import com.aiskincare.backend.analyses.AnalysisRepository.MeasurementSummaryRow;
import com.aiskincare.backend.analyses.AnalysisRows.AnalysisRow;
import com.aiskincare.backend.analyses.AnalysisRows.RecommendationRow;
import com.aiskincare.backend.analyses.dto.AnalysisResponses.AnalysisError;
import com.aiskincare.backend.analyses.dto.AnalysisResponses.AnalysisView;
import com.aiskincare.backend.analyses.dto.AnalysisResponses.CodeLabel;
import com.aiskincare.backend.analyses.dto.AnalysisResponses.Disease;
import com.aiskincare.backend.analyses.dto.AnalysisResponses.ListItem;
import com.aiskincare.backend.analyses.dto.AnalysisResponses.Measurement;
import com.aiskincare.backend.analyses.dto.AnalysisResponses.MeasurementSummary;
import com.aiskincare.backend.analyses.dto.AnalysisResponses.MetricScore;
import com.aiskincare.backend.analyses.dto.AnalysisResponses.Recommendation;
import com.aiskincare.backend.analyses.dto.AnalysisResponses.RoiScore;
import com.aiskincare.backend.analyses.dto.AnalysisResponses.TrendDelta;
import com.aiskincare.backend.analyses.dto.AnalysisResponses.TrendPoint;
import com.aiskincare.backend.analyses.dto.AnalysisResponses.TrendScores;
import com.aiskincare.backend.analyses.dto.AnalysisResponses.TrendView;
import com.aiskincare.backend.common.enums.AnalysisStatus;
import com.aiskincare.backend.common.enums.MeasurementRoi;
import com.aiskincare.backend.common.enums.MeasurementStatus;
import com.aiskincare.backend.common.enums.RecommendationStatus;
import com.aiskincare.backend.common.enums.SkinMetric;
import com.aiskincare.backend.common.enums.TrendReason;
import com.aiskincare.backend.common.error.ErrorCode;
import com.aiskincare.backend.common.util.TimeUtil;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * DB 행 → API 응답 (TRD §10.2·10.4, §11.1 상태 표). 분류는 상태와 무관하게 항상, recommendationStatus·guidance는
 * COMPLETED·WITHHELD일 때만, recommendation은 COMPLETED일 때만, error는 FAILED일 때만, 대기 순번은 QUEUED일 때만 싣는다.
 */
public final class AnalysisPresenter {
  private AnalysisPresenter() {}

  public record QueueInfo(Long queuePosition, Long estimatedWaitSec) {
    public static final QueueInfo NONE = new QueueInfo(null, null);
  }

  public static Disease disease(DiseaseResult disease) {
    return disease(disease, true);
  }

  private static Disease disease(DiseaseResult disease, boolean includeExplanation) {
    return new Disease(
        disease.label().label(),
        disease.label(),
        disease.confidence(),
        disease.uncertain(),
        disease.probabilities(),
        disease.modelVersion(),
        disease.inferenceMs(),
        includeExplanation ? disease.explanation() : null);
  }

  private static boolean finished(AnalysisRow analysis) {
    return analysis.status() == AnalysisStatus.COMPLETED
        || analysis.status() == AnalysisStatus.WITHHELD;
  }

  private static RecommendationStatus recommendationStatus(AnalysisRow analysis) {
    return finished(analysis) ? analysis.recommendationStatus() : null;
  }

  public static Recommendation recommendation(AnalysisRow analysis, RecommendationRow row) {
    if (analysis.status() != AnalysisStatus.COMPLETED) return null;
    if (row == null) throw new IllegalStateException("COMPLETED 분석에 추천 행이 없습니다");
    return new Recommendation(
        new CodeLabel<>(row.skinType(), row.skinType().label()),
        row.concerns().stream().map(c -> new CodeLabel<>(c, c.label())).toList(),
        row.ingredients(),
        row.routine(),
        row.reasoning(),
        row.answer(),
        row.inputNotes(),
        row.disclaimer(),
        row.filtered(),
        row.usedFallback(),
        row.modelVersion(),
        row.inferenceMs());
  }

  private static AnalysisError error(AnalysisRow analysis) {
    if (analysis.status() != AnalysisStatus.FAILED) return null;
    ErrorCode stored = ErrorCode.fromName(analysis.errorCode());
    ErrorCode code = stored != null && stored.isAnalysisFailureCode() ? stored : ErrorCode.E4001;
    return new AnalysisError(code.name(), code.message());
  }

  public static AnalysisView view(
      AnalysisRow analysis,
      NormalizedSurvey survey,
      RecommendationRow recommendation,
      QueueInfo queue) {
    return view(analysis, survey, recommendation, queue, null);
  }

  public static AnalysisView view(
      AnalysisRow analysis,
      NormalizedSurvey survey,
      RecommendationRow recommendation,
      QueueInfo queue,
      SkinMeasurement measurement) {
    boolean queued = analysis.status() == AnalysisStatus.QUEUED;
    return new AnalysisView(
        analysis.id(),
        analysis.status(),
        disease(analysis.disease()),
        recommendationStatus(analysis),
        recommendation(analysis, recommendation),
        finished(analysis) ? analysis.guidance() : List.of(),
        error(analysis),
        queued ? queue.queuePosition() : null,
        queued ? queue.estimatedWaitSec() : null,
        TimeUtil.toIsoUtc(analysis.createdAt()),
        TimeUtil.toIsoUtc(analysis.completedAt()),
        survey,
        finished(analysis) ? analysis.generation() : null,
        SkinReferenceScores.from(survey),
        measurement(measurement),
        analysis.disease().photoSkinIndex());
  }

  /** 추가기획 1.4 — 저장한 AI 원본으로 점수·등급을 계산한다. 행이 없으면(구버전) null */
  static Measurement measurement(SkinMeasurement m) {
    if (m == null) return null;
    if (!m.measured()) {
      return new Measurement(
          m.status(), false, null, null, List.of(), List.of(), null, null, m.unavailableReason());
    }
    List<RoiScore> byRoi = new ArrayList<>();
    for (MeasurementRoi roi : MeasurementRoi.values()) {
      Map<String, Double> raw = m.metrics().get(roi.code());
      if (raw == null) continue;
      int overall = MeasurementScores.overallOfRaw(raw);
      byRoi.add(new RoiScore(roi, overall, MeasurementScores.grade(overall), summary(raw)));
    }
    return new Measurement(
        m.status(),
        m.demo(),
        m.overallScore(),
        MeasurementScores.grade(m.overallScore()),
        summary(m.metrics().get(SkinMetricsResult.FULL_FACE)),
        byRoi,
        m.confidence(),
        m.modelVersion(),
        null);
  }

  private static List<MetricScore> summary(Map<String, Double> raw) {
    List<MetricScore> out = new ArrayList<>();
    for (SkinMetric metric : SkinMetric.values()) {
      int value = MeasurementScores.value(raw.get(metric.code()));
      int score = MeasurementScores.score(metric, value);
      out.add(
          new MetricScore(
              metric, value, score, MeasurementScores.grade(score), metric.lowerIsBetter()));
    }
    return out;
  }

  private static MeasurementSummary measurementSummary(MeasurementSummaryRow row) {
    if (row == null) return null;
    Integer overall = row.status() == MeasurementStatus.MEASURED ? row.overallScore() : null;
    return new MeasurementSummary(
        row.status(),
        row.status() == MeasurementStatus.MEASURED && row.demo(),
        overall,
        overall == null ? null : MeasurementScores.grade(overall));
  }

  public static ListItem listItem(ListRow row) {
    AnalysisRow analysis = row.analysis();
    return new ListItem(
        analysis.id(),
        TimeUtil.toIsoUtc(analysis.createdAt()),
        analysis.status(),
        recommendationStatus(analysis),
        disease(analysis.disease(), false),
        row.concerns(),
        row.skinConditionScore(),
        measurementSummary(row.measurement()),
        analysis.disease().photoSkinIndex());
  }

  // ── 이전 측정과 비교 (추가기획 1.4, API 14) ──

  static TrendView notComparable(TrendReason reason, TrendPoint current) {
    return new TrendView(false, reason, current, null, null);
  }

  static TrendPoint trendPoint(ComparableMeasurement m) {
    var scores = MeasurementScores.scores(m.fullFace());
    return new TrendPoint(
        m.analysisId(),
        TimeUtil.toIsoUtc(m.createdAt()),
        m.overallScore(),
        new TrendScores(
            scores.get(SkinMetric.MOISTURE),
            scores.get(SkinMetric.ELASTICITY),
            scores.get(SkinMetric.PIGMENTATION),
            scores.get(SkinMetric.PORE)));
  }

  /** delta는 좋은 방향 점수의 차이 — 양수가 항상 좋아짐 */
  static TrendView trend(ComparableMeasurement current, ComparableMeasurement previous) {
    TrendPoint now = trendPoint(current);
    TrendPoint before = trendPoint(previous);
    var delta =
        new TrendDelta(
            now.overallScore() - before.overallScore(),
            now.scores().moisture() - before.scores().moisture(),
            now.scores().elasticity() - before.scores().elasticity(),
            now.scores().pigmentation() - before.scores().pigmentation(),
            now.scores().pore() - before.scores().pore());
    return new TrendView(true, null, now, before, delta);
  }
}
