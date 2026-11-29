package com.aiskincare.backend.tracking;

import com.aiskincare.backend.common.enums.TrackingMetric;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 피부 추적·인사이트·성분 후보 설정 (new_new 기획 3.3 "판단 규칙", 5절 #3). 기준값은 1차 값이고 기록이 쌓이면 조정한다. 기동 시 검증한다.
 *
 * @param metrics 그래프에 쓸 수 있는 지표 (TRACKING_METRICS). 수분은 측정 검증 전까지 뺀다(5절 #2)
 * @param minValidDays 인사이트 공통 — 기간 안 유효한 날 최소
 * @param minGroupDays 수면 묶음·제품 전후 구간의 최소 날 수
 * @param minDifference 수면 관찰을 만드는 평균 차이 최소(점)
 * @param sleepThresholdHours 이 시간 미만 / 이상으로 나눈다
 * @param windowDays 제품 이벤트 전·후 비교 구간(일)
 * @param minProductAnalyses 성분 후보 — 이보다 적은 분석에 나온 제품은 기록 부족
 * @param stoppedLookbackDays 성분 후보 — 이 기간 안에 중단한 제품까지 본다
 */
@ConfigurationProperties(prefix = "app.tracking")
public record TrackingProperties(
    List<String> metrics,
    int minValidDays,
    int minGroupDays,
    int minDifference,
    int sleepThresholdHours,
    int windowDays,
    int minProductAnalyses,
    int stoppedLookbackDays) {

  public TrackingProperties {
    List<String> problems = new ArrayList<>();
    if (metrics == null || metrics.isEmpty()) {
      problems.add("TRACKING_METRICS: 하나 이상");
    } else {
      for (String code : metrics) {
        if (TrackingMetric.fromCode(code.strip()) == null) {
          problems.add("TRACKING_METRICS: overall | moisture | elasticity | pigmentation | pore");
          break;
        }
      }
      metrics = metrics.stream().map(String::strip).toList();
    }
    if (minValidDays < 1
        || minGroupDays < 1
        || minDifference < 0
        || sleepThresholdHours < 1
        || windowDays < 1
        || minProductAnalyses < 1
        || stoppedLookbackDays < 1) {
      problems.add("app.tracking 기준값: 양수");
    }
    if (!problems.isEmpty()) {
      throw new IllegalStateException("환경변수 검증 실패:\n- " + String.join("\n- ", problems));
    }
  }

  public Set<TrackingMetric> availableMetrics() {
    Set<TrackingMetric> out = EnumSet.noneOf(TrackingMetric.class);
    metrics.forEach(code -> out.add(TrackingMetric.fromCode(code)));
    return out;
  }

  public static TrackingProperties defaults() {
    return new TrackingProperties(
        List.of("overall", "elasticity", "pigmentation", "pore"), 3, 2, 3, 6, 7, 3, 30);
  }
}
