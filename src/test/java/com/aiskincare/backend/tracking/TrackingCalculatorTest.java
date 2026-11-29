package com.aiskincare.backend.tracking;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiskincare.backend.common.enums.AnalysisStatus;
import com.aiskincare.backend.common.enums.CandidateHoldReason;
import com.aiskincare.backend.common.enums.CandidateStatus;
import com.aiskincare.backend.common.enums.InsightReason;
import com.aiskincare.backend.common.enums.InsightStatus;
import com.aiskincare.backend.common.enums.MeasurementStatus;
import com.aiskincare.backend.common.enums.ProductEventType;
import com.aiskincare.backend.common.enums.SkinMetric;
import com.aiskincare.backend.common.enums.TrackingInvalidReason;
import com.aiskincare.backend.common.enums.TrackingMetric;
import com.aiskincare.backend.common.enums.TrackingPeriod;
import com.aiskincare.backend.tracking.dto.TrackingResponses.TrackingView;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** new_new 기획 3.1–3.4 계산 규칙과 4절 테스트 목록 */
class TrackingCalculatorTest {
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  private static final LocalDate TODAY = LocalDate.parse("2026-11-29");
  private static final TrackingProperties PROPS = TrackingProperties.defaults();
  private final AtomicInteger seq = new AtomicInteger();

  /** 측정한 정면 분석. 모든 지표 점수 = overall */
  private TrackingRecord rec(String createdAt, int overall, Integer sleep, String... products) {
    return new TrackingRecord(
        "A" + seq.incrementAndGet(),
        Instant.parse(createdAt),
        AnalysisStatus.COMPLETED,
        "정상",
        null,
        sleep,
        List.of(products),
        List.of(),
        MeasurementStatus.MEASURED,
        false,
        overall,
        Map.of(
            SkinMetric.MOISTURE, overall,
            SkinMetric.ELASTICITY, overall + 1,
            SkinMetric.PIGMENTATION, overall,
            SkinMetric.PORE, overall));
  }

  private TrackingRecord with(TrackingRecord r, AnalysisStatus status, String view, boolean demo) {
    return new TrackingRecord(
        r.analysisId(),
        r.createdAt(),
        status,
        r.diseaseLabel(),
        view,
        r.sleepHours(),
        r.currentProducts(),
        r.avoidIngredients(),
        r.measurementStatus(),
        demo,
        r.overallScore(),
        r.scores());
  }

  private static TrackingView view(
      List<TrackingRecord> records, ZoneId zone, TrackingMetric metric) {
    return TrackingCalculator.tracking(
        new Timeline(records, zone, TODAY, 30),
        TrackingPeriod.THIRTY_DAYS,
        metric,
        zone.getId(),
        PROPS);
  }

  @Test
  @DisplayName("기간: 7d는 오늘 포함 7일(11-23~11-29), 30d는 10-31~11-29")
  void period() {
    var t7 = new Timeline(List.of(), SEOUL, TODAY, 7);
    assertThat(t7.from()).isEqualTo(LocalDate.parse("2026-11-23"));
    var t30 = new Timeline(List.of(), SEOUL, TODAY, 30);
    assertThat(t30.from()).isEqualTo(LocalDate.parse("2026-10-31"));
  }

  @Test
  @DisplayName("시간대 경계: UTC 15:00 = KST 자정 — KST로는 다음 날, UTC로는 그날")
  void timezoneBoundary() {
    var r = rec("2026-11-27T15:00:00Z", 60, null);
    var earlier = rec("2026-11-27T14:59:59Z", 50, null);
    assertThat(view(List.of(earlier, r), SEOUL, TrackingMetric.OVERALL).points())
        .extracting("date")
        .containsExactly("2026-11-27", "2026-11-28");
    assertThat(view(List.of(earlier, r), ZoneId.of("UTC"), TrackingMetric.OVERALL).points())
        .extracting("date", "value")
        .containsExactly(org.assertj.core.groups.Tuple.tuple("2026-11-27", 60));
  }

  @Test
  @DisplayName("하루 여러 분석 → 가장 늦은 유효 분석이 대표. 늦은 것이 무효면 그 전 유효 분석")
  void representative() {
    var morning = rec("2026-11-28T00:00:00Z", 55, null);
    var noon = rec("2026-11-28T03:00:00Z", 58, null);
    var evening = with(rec("2026-11-28T10:00:00Z", 70, null), AnalysisStatus.FAILED, null, false);
    TrackingView v = view(List.of(evening, morning, noon), SEOUL, TrackingMetric.OVERALL);
    assertThat(v.points())
        .extracting("analysisId", "value")
        .containsExactly(org.assertj.core.groups.Tuple.tuple(noon.analysisId(), 58));
    var day = v.days().get(0);
    assertThat(day.representativeAnalysisId()).isEqualTo(noon.analysisId());
    assertThat(day.analyses())
        .extracting("analysisId")
        .containsExactly(morning.analysisId(), noon.analysisId(), evening.analysisId());
  }

  @Test
  @DisplayName("FAILED·측면·측정 없음·데모는 점에서 빼고 기록에는 이유와 함께 남긴다")
  void invalidRecords() {
    var failed = with(rec("2026-11-20T01:00:00Z", 60, null), AnalysisStatus.FAILED, null, false);
    var side = with(rec("2026-11-21T01:00:00Z", 60, null), AnalysisStatus.COMPLETED, "side", false);
    var demo = with(rec("2026-11-22T01:00:00Z", 60, null), AnalysisStatus.COMPLETED, null, true);
    var notMeasured =
        new TrackingRecord(
            "N1",
            Instant.parse("2026-11-23T01:00:00Z"),
            AnalysisStatus.WITHHELD,
            "정상",
            "front",
            7,
            List.of(),
            List.of(),
            MeasurementStatus.UNAVAILABLE,
            false,
            null,
            null);
    var legacy =
        new TrackingRecord(
            "L1",
            Instant.parse("2026-11-24T01:00:00Z"),
            AnalysisStatus.COMPLETED,
            "정상",
            null,
            null,
            List.of(),
            List.of(),
            null,
            false,
            null,
            null);
    TrackingView v =
        view(List.of(failed, side, demo, notMeasured, legacy), SEOUL, TrackingMetric.OVERALL);
    assertThat(v.points()).isEmpty();
    List<TrackingInvalidReason> reasons = new ArrayList<>();
    v.days().forEach(d -> d.analyses().forEach(a -> reasons.add(a.invalidReason())));
    assertThat(reasons)
        .containsExactly(
            TrackingInvalidReason.NOT_MEASURED,
            TrackingInvalidReason.NOT_MEASURED,
            TrackingInvalidReason.DEMO,
            TrackingInvalidReason.SIDE_CAPTURE,
            TrackingInvalidReason.FAILED);
    assertThat(v.days().get(2).analyses().get(0).overallScore()).isEqualTo(60);
    assertThat(v.days().get(2).analyses().get(0).isDemo()).isTrue();
    assertThat(v.days()).allMatch(d -> d.representativeAnalysisId() == null);
  }

  @Test
  @DisplayName("지표: available=false인 수분은 points []. 탄력은 summary 점수")
  void metrics() {
    var r = rec("2026-11-28T01:00:00Z", 60, null);
    assertThat(view(List.of(r), SEOUL, TrackingMetric.MOISTURE).points()).isEmpty();
    assertThat(view(List.of(r), SEOUL, TrackingMetric.ELASTICITY).points())
        .extracting("value")
        .containsExactly(61);
    assertThat(view(List.of(r), SEOUL, TrackingMetric.OVERALL).metrics())
        .extracting("code", "available")
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(TrackingMetric.OVERALL, true),
            org.assertj.core.groups.Tuple.tuple(TrackingMetric.MOISTURE, false),
            org.assertj.core.groups.Tuple.tuple(TrackingMetric.ELASTICITY, true),
            org.assertj.core.groups.Tuple.tuple(TrackingMetric.PIGMENTATION, true),
            org.assertj.core.groups.Tuple.tuple(TrackingMetric.PORE, true));
  }

  @Test
  @DisplayName("제품 이벤트: 첫 분석은 추가로 치지 않음, 미입력(빈 목록)은 건너뜀, 정규화 비교·처음 표기, 기간 직전 분석과 비교")
  void productEvents() {
    var beforePeriod = rec("2026-10-20T01:00:00Z", 60, null, "토너", "Vita  Serum");
    var blank = rec("2026-11-02T01:00:00Z", 60, null);
    var first = rec("2026-11-05T01:00:00Z", 60, null, " 토너 ", "vita serum");
    var changed = rec("2026-11-10T01:00:00Z", 60, null, "vita serum", "레티놀 세럼");
    TrackingView v =
        view(List.of(beforePeriod, blank, first, changed), SEOUL, TrackingMetric.OVERALL);
    assertThat(v.productEvents())
        .extracting("date", "type", "product", "analysisId", "previousAnalysisId")
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(
                "2026-11-10",
                ProductEventType.ADDED,
                "레티놀 세럼",
                changed.analysisId(),
                first.analysisId()),
            org.assertj.core.groups.Tuple.tuple(
                "2026-11-10",
                ProductEventType.STOPPED,
                "토너",
                changed.analysisId(),
                first.analysisId()));

    var only = rec("2026-11-05T01:00:00Z", 60, null, "토너");
    assertThat(view(List.of(only), SEOUL, TrackingMetric.OVERALL).productEvents()).isEmpty();
  }

  @Test
  @DisplayName(
      "인사이트: 유효 3일 미만 → insufficient_records(남은 일수), 데모뿐 → demo_only, 측정 없음 → no_measurement")
  void insightsCommon() {
    var two = List.of(rec("2026-11-27T01:00:00Z", 60, 5), rec("2026-11-28T01:00:00Z", 61, 7));
    var sparse =
        TrackingCalculator.insights(
            new Timeline(two, SEOUL, TODAY, 7), TrackingPeriod.SEVEN_DAYS, PROPS);
    assertThat(sparse.status()).isEqualTo(InsightStatus.WITHHELD);
    assertThat(sparse.withheldReasons())
        .extracting("code")
        .containsExactly(InsightReason.INSUFFICIENT_RECORDS);
    assertThat(sparse.withheldReasons().get(0).message()).contains("1일 더");
    assertThat(sparse.nextActions()).isNotEmpty();

    var demo =
        List.of(with(rec("2026-11-28T01:00:00Z", 60, 5), AnalysisStatus.COMPLETED, null, true));
    assertThat(
            TrackingCalculator.insights(
                    new Timeline(demo, SEOUL, TODAY, 7), TrackingPeriod.SEVEN_DAYS, PROPS)
                .withheldReasons())
        .extracting("code")
        .containsExactly(InsightReason.DEMO_ONLY);
  }

  @Test
  @DisplayName("인사이트 수면: 6시간 미만/이상 각 2일 이상, 차이 3점 이상이면 관찰. 문장에 원인·효과 표현 없음")
  void insightsSleep() {
    var records =
        List.of(
            rec("2026-11-23T01:00:00Z", 56, 5),
            rec("2026-11-24T01:00:00Z", 58, 5),
            rec("2026-11-25T01:00:00Z", 62, 7),
            rec("2026-11-26T01:00:00Z", 62, 8));
    var view =
        TrackingCalculator.insights(
            new Timeline(records, SEOUL, TODAY, 7), TrackingPeriod.SEVEN_DAYS, PROPS);
    assertThat(view.status()).isEqualTo(InsightStatus.GENERATED);
    var sleep = view.observations().get(0);
    assertThat(sleep.text())
        .isEqualTo("수면이 6시간 미만이었던 날(2일)의 종합 점수 평균이 그 밖의 날(2일)보다 5점 낮았어요.")
        .doesNotContain("때문", "효과", "개선", "악화", "치료");
    assertThat(sleep.evidence().groupA().average()).isEqualTo(57);
    assertThat(sleep.evidence().groupB().average()).isEqualTo(62);
    // 제품 변화가 없다는 사유는 함께 남는다
    assertThat(view.withheldReasons())
        .extracting("code")
        .containsExactly(InsightReason.NO_PRODUCT_CHANGES);
  }

  @Test
  @DisplayName("인사이트 제품: 같은 날 두 제품 변경 → simultaneous_changes, 관찰 없음")
  void insightsSimultaneous() {
    var records =
        List.of(
            rec("2026-11-23T01:00:00Z", 60, null, "토너"),
            rec("2026-11-24T01:00:00Z", 61, null, "레티놀 세럼"),
            rec("2026-11-26T01:00:00Z", 62, null, "레티놀 세럼"));
    var view =
        TrackingCalculator.insights(
            new Timeline(records, SEOUL, TODAY, 7), TrackingPeriod.SEVEN_DAYS, PROPS);
    assertThat(view.status()).isEqualTo(InsightStatus.WITHHELD);
    assertThat(view.withheldReasons())
        .extracting("code")
        .contains(InsightReason.SIMULTANEOUS_CHANGES)
        .doesNotContain(InsightReason.NO_PRODUCT_CHANGES);
    assertThat(view.observations()).isEmpty();
  }

  @Test
  @DisplayName("성분 후보: 피할 성분 → avoid_listed, 동시 변경 → simultaneous_changes, 기록 부족, 미매칭 제품")
  void candidates() {
    var catalog =
        IngredientCatalog.of(
            List.of(
                new IngredientCatalog.Product("△△ 레티놀 세럼", List.of("레티놀 세럼"), List.of("레티놀")),
                new IngredientCatalog.Product("□□ 크림", List.of("수분크림"), List.of("향료"))));
    var avoid =
        new TrackingRecord(
            "Z1",
            Instant.parse("2026-11-28T01:00:00Z"),
            AnalysisStatus.COMPLETED,
            "정상",
            null,
            null,
            List.of("레티놀 세럼", "수분크림", "엄마 크림"),
            List.of("향료"),
            MeasurementStatus.MEASURED,
            false,
            60,
            null);
    var records =
        List.of(
            rec("2026-11-20T01:00:00Z", 60, null, "토너", "수분크림", "엄마 크림"),
            rec("2026-11-24T01:00:00Z", 60, null, "레티놀 세럼", "수분크림", "엄마 크림"),
            avoid);
    var view =
        CandidateCalculator.candidates(new Timeline(records, SEOUL, TODAY, 30), catalog, PROPS);
    assertThat(view.candidates())
        .extracting("ingredient", "status", "holdReason")
        .containsExactlyInAnyOrder(
            org.assertj.core.groups.Tuple.tuple(
                "레티놀", CandidateStatus.HOLD, CandidateHoldReason.SIMULTANEOUS_CHANGES),
            org.assertj.core.groups.Tuple.tuple(
                "향료", CandidateStatus.HOLD, CandidateHoldReason.AVOID_LISTED));
    assertThat(
            view.candidates().stream()
                .filter(c -> c.ingredient().equals("레티놀"))
                .findFirst()
                .orElseThrow()
                .reason())
        .isEqualTo("레티놀 세럼을 추가한 날 토너도 바뀌어 판단을 보류해요.");
    assertThat(view.unmatchedProducts()).extracting("name").containsExactly("엄마 크림", "토너");

    var empty =
        CandidateCalculator.candidates(new Timeline(List.of(), SEOUL, TODAY, 30), catalog, PROPS);
    assertThat(empty.candidates()).isEmpty();
    assertThat(empty.unmatchedProducts()).isEmpty();
  }

  @Test
  @DisplayName("조사: 받침에 따라 을/를·은/는·이/가, 한글이 아니면 둘 다")
  void particles() {
    assertThat(KoreanText.object("레티놀 세럼")).isEqualTo("레티놀 세럼을");
    assertThat(KoreanText.object("토너")).isEqualTo("토너를");
    assertThat(KoreanText.topic("토너")).isEqualTo("토너는");
    assertThat(KoreanText.subject("향료")).isEqualTo("향료가");
    assertThat(KoreanText.object("Vita C")).isEqualTo("Vita C을(를)");
  }
}
