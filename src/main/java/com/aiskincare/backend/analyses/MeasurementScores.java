package com.aiskincare.backend.analyses;

import com.aiskincare.backend.common.enums.MeasurementGrade;
import com.aiskincare.backend.common.enums.SkinMetric;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumMap;
import java.util.Map;

/**
 * 피부 상태 점수·등급 계산 (추가기획 1.4 "계산 규칙") — 백엔드 한 곳에서만 계산하고 앱은 받은 값을 그린다.
 *
 * <pre>
 * | 값            | 식                                               |
 * | value        | round(AI 0–1 원본 × 100), 0–100으로 자름           |
 * | score        | lowerIsBetter면 100 − value, 아니면 value         |
 * | overallScore | round(score 4개의 합 / 4)                         |
 * | grade        | ≥ 70 good, ≥ 40 normal, 그 밖 care               |
 * </pre>
 *
 * 반올림은 사사오입(0.5는 올림)이다. AI 값은 소수 표기 그대로 반올림한다 — {@code 0.285 × 100}은 double로 28.4999…라 {@code
 * Math.round}로는 28이 되므로, 표기된 소수(28.5)를 기준으로 29를 낸다.
 */
public final class MeasurementScores {
  private MeasurementScores() {}

  public static final int GOOD_MIN = 70;
  public static final int NORMAL_MIN = 40;

  public static int value(double raw) {
    int value =
        BigDecimal.valueOf(raw).movePointRight(2).setScale(0, RoundingMode.HALF_UP).intValue();
    return Math.clamp(value, 0, 100);
  }

  public static int score(SkinMetric metric, int value) {
    return metric.lowerIsBetter() ? 100 - value : value;
  }

  public static MeasurementGrade grade(int score) {
    if (score >= GOOD_MIN) return MeasurementGrade.GOOD;
    if (score >= NORMAL_MIN) return MeasurementGrade.NORMAL;
    return MeasurementGrade.CARE;
  }

  /** 4개 지표 원본(0–1) → 좋은 방향 점수 */
  public static Map<SkinMetric, Integer> scores(Map<String, Double> raw) {
    var out = new EnumMap<SkinMetric, Integer>(SkinMetric.class);
    for (SkinMetric metric : SkinMetric.values()) {
      out.put(metric, score(metric, value(raw.get(metric.code()))));
    }
    return out;
  }

  /** score 4개 평균. 합이 정수라 x.25·x.5·x.75만 나오므로 Math.round로 정확히 사사오입된다 */
  public static int overall(Map<SkinMetric, Integer> scores) {
    int sum = scores.values().stream().mapToInt(Integer::intValue).sum();
    return (int) Math.round(sum / 4.0);
  }

  public static int overallOfRaw(Map<String, Double> raw) {
    return overall(scores(raw));
  }
}
