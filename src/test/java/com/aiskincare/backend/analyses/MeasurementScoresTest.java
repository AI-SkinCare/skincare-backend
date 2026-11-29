package com.aiskincare.backend.analyses;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiskincare.backend.common.enums.MeasurementGrade;
import com.aiskincare.backend.common.enums.SkinMetric;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 추가기획 1.4 "계산 규칙" 표 */
class MeasurementScoresTest {

  @Test
  @DisplayName("value: AI 0–1 × 100 사사오입, 0–100으로 자름 (0.384 → 38)")
  void value() {
    assertThat(MeasurementScores.value(0.384)).isEqualTo(38);
    assertThat(MeasurementScores.value(0.385)).isEqualTo(39);
    // double로는 28.4999…지만 표기된 소수 기준 사사오입
    assertThat(MeasurementScores.value(0.285)).isEqualTo(29);
    assertThat(MeasurementScores.value(0.0)).isZero();
    assertThat(MeasurementScores.value(1.0)).isEqualTo(100);
    assertThat(MeasurementScores.value(0.9999)).isEqualTo(100);
  }

  @Test
  @DisplayName("score: 색소침착·모공은 100 − value, 수분·탄력은 그대로 (색소침착 38 → 62)")
  void score() {
    assertThat(MeasurementScores.score(SkinMetric.PIGMENTATION, 38)).isEqualTo(62);
    assertThat(MeasurementScores.score(SkinMetric.PORE, 45)).isEqualTo(55);
    assertThat(MeasurementScores.score(SkinMetric.MOISTURE, 61)).isEqualTo(61);
    assertThat(MeasurementScores.score(SkinMetric.ELASTICITY, 74)).isEqualTo(74);
  }

  @Test
  @DisplayName("grade 경계: 39 care · 40 normal · 69 normal · 70 good")
  void gradeBoundaries() {
    assertThat(MeasurementScores.grade(0)).isEqualTo(MeasurementGrade.CARE);
    assertThat(MeasurementScores.grade(39)).isEqualTo(MeasurementGrade.CARE);
    assertThat(MeasurementScores.grade(40)).isEqualTo(MeasurementGrade.NORMAL);
    assertThat(MeasurementScores.grade(69)).isEqualTo(MeasurementGrade.NORMAL);
    assertThat(MeasurementScores.grade(70)).isEqualTo(MeasurementGrade.GOOD);
    assertThat(MeasurementScores.grade(100)).isEqualTo(MeasurementGrade.GOOD);
  }

  @Test
  @DisplayName("overallScore: (61+74+62+55)/4 = 63, stub 예시 210/4 = 52.5 → 53 (0.5는 올림)")
  void overall() {
    assertThat(
            MeasurementScores.overallOfRaw(
                Map.of("moisture", 0.61, "elasticity", 0.74, "pigmentation", 0.38, "pore", 0.45)))
        .isEqualTo(63);
    assertThat(
            MeasurementScores.overallOfRaw(
                Map.of(
                    "moisture", 0.702, "elasticity", 0.488, "pigmentation", 0.427, "pore", 0.661)))
        .isEqualTo(53);
    assertThat(
            MeasurementScores.overall(
                Map.of(
                    SkinMetric.MOISTURE, 40,
                    SkinMetric.ELASTICITY, 40,
                    SkinMetric.PIGMENTATION, 40,
                    SkinMetric.PORE, 41)))
        .isEqualTo(40);
  }
}
