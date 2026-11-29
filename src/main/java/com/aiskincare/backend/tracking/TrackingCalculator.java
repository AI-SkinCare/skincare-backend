package com.aiskincare.backend.tracking;

import com.aiskincare.backend.common.enums.InsightReason;
import com.aiskincare.backend.common.enums.InsightStatus;
import com.aiskincare.backend.common.enums.ObservationKind;
import com.aiskincare.backend.common.enums.ProductEventType;
import com.aiskincare.backend.common.enums.TrackingMetric;
import com.aiskincare.backend.common.enums.TrackingPeriod;
import com.aiskincare.backend.common.util.TimeUtil;
import com.aiskincare.backend.tracking.Timeline.Event;
import com.aiskincare.backend.tracking.dto.TrackingResponses.DayGroup;
import com.aiskincare.backend.tracking.dto.TrackingResponses.DaySpan;
import com.aiskincare.backend.tracking.dto.TrackingResponses.Evidence;
import com.aiskincare.backend.tracking.dto.TrackingResponses.InsightBasis;
import com.aiskincare.backend.tracking.dto.TrackingResponses.InsightView;
import com.aiskincare.backend.tracking.dto.TrackingResponses.MetricOption;
import com.aiskincare.backend.tracking.dto.TrackingResponses.Observation;
import com.aiskincare.backend.tracking.dto.TrackingResponses.ProductEvent;
import com.aiskincare.backend.tracking.dto.TrackingResponses.TrackingAnalysis;
import com.aiskincare.backend.tracking.dto.TrackingResponses.TrackingDay;
import com.aiskincare.backend.tracking.dto.TrackingResponses.TrackingPoint;
import com.aiskincare.backend.tracking.dto.TrackingResponses.TrackingView;
import com.aiskincare.backend.tracking.dto.TrackingResponses.WithheldReason;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * 피부 추적(15)·인사이트(16) 계산 (new_new 기획 3.2·3.3). 인사이트 문장은 규칙 + 고정 문장 틀이다(LLM 생성 없음). 문장에 원인·효과
 * 표현("때문에·효과·개선·악화·치료")을 쓰지 않고 관찰만 쓴다.
 */
final class TrackingCalculator {
  private TrackingCalculator() {}

  static int days(TrackingPeriod period) {
    return period == TrackingPeriod.THIRTY_DAYS ? 30 : 7;
  }

  // ── 15 ──

  static TrackingView tracking(
      Timeline timeline,
      TrackingPeriod period,
      TrackingMetric metric,
      String tz,
      TrackingProperties props) {
    var available = props.availableMetrics();
    List<MetricOption> metrics = new ArrayList<>();
    for (TrackingMetric m : TrackingMetric.values()) {
      metrics.add(new MetricOption(m, m.label(), available.contains(m)));
    }

    List<TrackingPoint> points = new ArrayList<>();
    if (available.contains(metric)) {
      timeline
          .representatives()
          .forEach(
              (date, r) -> {
                Integer value = r.value(metric);
                if (value != null)
                  points.add(new TrackingPoint(date.toString(), r.analysisId(), value));
              });
    }

    Map<LocalDate, List<TrackingRecord>> byDate =
        new TreeMap<>(java.util.Comparator.reverseOrder());
    for (TrackingRecord r : timeline.inPeriod()) {
      byDate.computeIfAbsent(timeline.date(r), d -> new ArrayList<>()).add(r);
    }
    var representatives = timeline.representatives();
    List<TrackingDay> days = new ArrayList<>();
    byDate.forEach(
        (date, records) -> {
          TrackingRecord rep = representatives.get(date);
          days.add(
              new TrackingDay(
                  date.toString(),
                  rep == null ? null : rep.analysisId(),
                  records.stream().map(TrackingCalculator::analysis).toList()));
        });

    List<ProductEvent> events =
        timeline.eventsInPeriod().stream()
            .map(
                e ->
                    new ProductEvent(
                        e.date().toString(),
                        e.type(),
                        e.product(),
                        e.analysis().analysisId(),
                        e.previous().analysisId()))
            .toList();

    return new TrackingView(
        period,
        timeline.from().toString(),
        timeline.to().toString(),
        tz,
        metric,
        metrics,
        points,
        days,
        events);
  }

  private static TrackingAnalysis analysis(TrackingRecord r) {
    return new TrackingAnalysis(
        r.analysisId(),
        TimeUtil.toIsoUtc(r.createdAt()),
        r.status(),
        r.valid(),
        r.invalidReason(),
        r.diseaseLabel(),
        r.measured() ? r.overallScore() : null,
        r.demo(),
        r.sleepHours(),
        r.currentProducts().size());
  }

  // ── 16 ──

  private record Finding(Observation observation, String nextAction) {}

  static InsightView insights(Timeline timeline, TrackingPeriod period, TrackingProperties props) {
    List<TrackingRecord> inPeriod = timeline.inPeriod();
    TreeMap<LocalDate, TrackingRecord> reps = timeline.representatives();
    var basis = new InsightBasis(inPeriod.size(), reps.size(), TrackingMetric.OVERALL);

    WithheldReason common = commonReason(inPeriod, reps.size(), props);
    List<WithheldReason> reasons = new ArrayList<>();
    List<Finding> findings = new ArrayList<>();

    List<WithheldReason> productReasons = new ArrayList<>();
    List<Finding> productFindings = products(timeline, reps, props, productReasons);

    if (common != null) {
      // 공통 조건을 못 채우면 관찰을 만들지 않는다. 동시 변경은 기록을 더 모아도 남는 문제라 함께 알린다
      reasons.add(common);
      productReasons.stream()
          .filter(r -> r.code() == InsightReason.SIMULTANEOUS_CHANGES)
          .forEach(reasons::add);
      return new InsightView(
          period,
          timeline.from().toString(),
          timeline.to().toString(),
          InsightStatus.WITHHELD,
          reasons,
          basis,
          List.of(),
          List.of(action(common.code())));
    }

    sleep(reps, props, findings, reasons);
    findings.addAll(productFindings);
    reasons.addAll(productReasons);

    boolean generated = !findings.isEmpty();
    if (!generated && reasons.isEmpty()) {
      reasons.add(
          new WithheldReason(
              InsightReason.INSUFFICIENT_RECORDS, "기록 사이에서 눈에 띄는 차이를 찾지 못했어요. 기록을 더 모아 주세요."));
    }
    Set<String> actions = new LinkedHashSet<>();
    if (generated) {
      findings.forEach(f -> actions.add(f.nextAction()));
    } else {
      reasons.forEach(r -> actions.add(action(r.code())));
    }
    actions.remove(null);
    if (actions.isEmpty()) actions.add(action(InsightReason.INSUFFICIENT_RECORDS));
    return new InsightView(
        period,
        timeline.from().toString(),
        timeline.to().toString(),
        generated ? InsightStatus.GENERATED : InsightStatus.WITHHELD,
        reasons,
        basis,
        findings.stream().map(Finding::observation).toList(),
        List.copyOf(actions));
  }

  /** 공통: 기간 안 유효한 날 ≥ minValidDays. 측정이 아예 없거나 전부 데모면 그 사유 */
  private static WithheldReason commonReason(
      List<TrackingRecord> inPeriod, int validDays, TrackingProperties props) {
    if (!inPeriod.isEmpty() && inPeriod.stream().noneMatch(TrackingRecord::measured)) {
      return new WithheldReason(
          InsightReason.NO_MEASUREMENT, "피부 상태를 측정한 기록이 없어요. 피부 점수는 정면 사진에서만 측정돼요.");
    }
    if (!inPeriod.isEmpty() && inPeriod.stream().noneMatch(r -> r.measured() && !r.demo())) {
      return new WithheldReason(
          InsightReason.DEMO_ONLY, "측정 모델이 준비 중이라 지금 기록은 데모 값이에요. 데모 값으로는 비교하지 않아요.");
    }
    if (validDays < props.minValidDays()) {
      return new WithheldReason(
          InsightReason.INSUFFICIENT_RECORDS,
          "비교할 기록이 부족해요. 피부 점수가 있는 날이 %d일 더 필요해요.".formatted(props.minValidDays() - validDays));
    }
    return null;
  }

  /** 수면: sleepHours가 있는 대표 분석만, 기준 미만/이상 두 묶음이 각 minGroupDays 이상이고 평균 차이가 minDifference 이상 */
  private static void sleep(
      TreeMap<LocalDate, TrackingRecord> reps,
      TrackingProperties props,
      List<Finding> findings,
      List<WithheldReason> reasons) {
    int threshold = props.sleepThresholdHours();
    List<TrackingRecord> shortSleep = new ArrayList<>();
    List<TrackingRecord> enoughSleep = new ArrayList<>();
    reps.values().stream()
        .filter(r -> r.sleepHours() != null)
        .forEach(r -> (r.sleepHours() < threshold ? shortSleep : enoughSleep).add(r));
    if (shortSleep.size() < props.minGroupDays() || enoughSleep.size() < props.minGroupDays()) {
      reasons.add(
          new WithheldReason(
              InsightReason.NO_SLEEP_RECORDS,
              "수면 시간을 적은 기록이 더 필요해요. %d시간 미만인 날과 이상인 날이 각각 %d일 이상 있어야 비교할 수 있어요."
                  .formatted(threshold, props.minGroupDays())));
      return;
    }
    int a = average(shortSleep);
    int b = average(enoughSleep);
    int diff = a - b;
    if (Math.abs(diff) < props.minDifference()) return;
    String text =
        "수면이 %d시간 미만이었던 날(%d일)의 종합 점수 평균이 그 밖의 날(%d일)보다 %d점 %s."
            .formatted(
                threshold,
                shortSleep.size(),
                enoughSleep.size(),
                Math.abs(diff),
                diff < 0 ? "낮았어요" : "높았어요");
    List<String> ids = new ArrayList<>();
    reps.values().stream()
        .filter(r -> r.sleepHours() != null)
        .forEach(r -> ids.add(r.analysisId()));
    var evidence =
        new Evidence(
            new DayGroup("수면 %d시간 미만".formatted(threshold), shortSleep.size(), a),
            new DayGroup("수면 %d시간 이상".formatted(threshold), enoughSleep.size(), b),
            null,
            null,
            null,
            null,
            null,
            ids);
    findings.add(
        new Finding(
            new Observation(ObservationKind.SLEEP, text, evidence),
            "다음 촬영 때도 설문에 어젯밤 수면 시간을 적어 주세요."));
  }

  /**
   * 제품: 이벤트 날짜 전(d−window…d−1)·후(d…d+window−1) 각 minGroupDays 이상의 대표 분석. 같은 날 이벤트가 둘 이상이거나 전후 구간에
   * 다른 이벤트가 있으면 동시 변경.
   */
  private static List<Finding> products(
      Timeline timeline,
      TreeMap<LocalDate, TrackingRecord> reps,
      TrackingProperties props,
      List<WithheldReason> reasons) {
    List<Event> inPeriod = timeline.eventsInPeriod();
    if (inPeriod.isEmpty()) {
      reasons.add(
          new WithheldReason(InsightReason.NO_PRODUCT_CHANGES, "이 기간에는 사용 제품이 바뀐 기록이 없어요."));
      return List.of();
    }
    int window = props.windowDays();
    List<Finding> out = new ArrayList<>();
    Map<LocalDate, List<Event>> byDate =
        inPeriod.stream()
            .collect(Collectors.groupingBy(Event::date, LinkedHashMap::new, Collectors.toList()));
    byDate.forEach(
        (date, sameDay) -> {
          if (sameDay.size() > 1) {
            reasons.add(
                new WithheldReason(
                    InsightReason.SIMULTANEOUS_CHANGES,
                    "%s에 제품 %d개가 함께 바뀌어 어느 제품 때문인지 나눠 볼 수 없어요."
                        .formatted(Timeline.shortDate(date), sameDay.size())));
            return;
          }
          Event event = sameDay.get(0);
          boolean nearby =
              timeline.events().stream()
                  .anyMatch(
                      other ->
                          other != event
                              && !other.date().isBefore(date.minusDays(window))
                              && other.date().isBefore(date.plusDays(window)));
          if (nearby) {
            reasons.add(
                new WithheldReason(
                    InsightReason.SIMULTANEOUS_CHANGES,
                    "%s 전후 %d일 안에 다른 제품도 바뀌어 나눠 볼 수 없어요."
                        .formatted(Timeline.shortDate(date), window)));
            return;
          }
          var before = reps.subMap(date.minusDays(window), true, date, false).values();
          var after = reps.subMap(date, true, date.plusDays(window), false).values();
          String verb = event.type() == ProductEventType.ADDED ? "추가" : "중단";
          if (before.size() < props.minGroupDays() || after.size() < props.minGroupDays()) {
            reasons.add(
                new WithheldReason(
                    InsightReason.INSUFFICIENT_RECORDS,
                    "%s %s 전후로 피부 점수가 있는 날이 각각 %d일 이상 필요해요."
                        .formatted(event.product(), verb, props.minGroupDays())));
            return;
          }
          int beforeAvg = average(before);
          int afterAvg = average(after);
          String text =
              "%s한 %s 전 %d일 평균 %d점, 이후 %d일 평균 %d점이었어요."
                  .formatted(
                      KoreanText.object(event.product()) + " " + verb,
                      Timeline.shortDate(date),
                      before.size(),
                      beforeAvg,
                      after.size(),
                      afterAvg);
          List<String> ids = new ArrayList<>();
          before.forEach(r -> ids.add(r.analysisId()));
          after.forEach(r -> ids.add(r.analysisId()));
          var evidence =
              new Evidence(
                  null,
                  null,
                  event.product(),
                  date.toString(),
                  event.type(),
                  new DaySpan(before.size(), beforeAvg),
                  new DaySpan(after.size(), afterAvg),
                  ids);
          out.add(
              new Finding(
                  new Observation(ObservationKind.PRODUCT, text, evidence),
                  event.type() == ProductEventType.ADDED
                      ? KoreanText.topic(event.product()) + " 다른 제품을 바꾸지 않은 채로 1–2주 더 기록해 보세요."
                      : "다른 제품을 바꾸지 않은 채로 1–2주 더 기록해 보세요."));
        });
    return out;
  }

  private static int average(java.util.Collection<TrackingRecord> records) {
    double mean = records.stream().mapToInt(TrackingRecord::overallScore).average().orElse(0);
    return (int) Math.round(mean);
  }

  private static String action(InsightReason reason) {
    return switch (reason) {
      case INSUFFICIENT_RECORDS -> "사진을 며칠 더 찍어 기록을 모아 주세요.";
      case NO_SLEEP_RECORDS -> "다음 촬영 때 설문에 어젯밤 수면 시간을 적어 주세요.";
      case SIMULTANEOUS_CHANGES -> "제품은 한 번에 하나씩 바꾸고 1–2주 기록해 보세요.";
      case DEMO_ONLY -> "지금처럼 정면 사진을 찍어 기록을 모아 두세요. 측정 모델이 준비되면 피부 점수로 비교해 드려요.";
      case NO_MEASUREMENT -> "다음에는 정면 사진으로 찍어 주세요. 피부 점수가 함께 기록돼요.";
      case NO_PRODUCT_CHANGES -> null;
    };
  }
}
