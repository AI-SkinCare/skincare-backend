package com.aiskincare.backend.tracking;

import com.aiskincare.backend.common.enums.FixtureScenario;
import com.aiskincare.backend.common.enums.TrackingMetric;
import com.aiskincare.backend.common.enums.TrackingPeriod;
import com.aiskincare.backend.tracking.dto.TrackingResponses.IngredientCandidatesView;
import com.aiskincare.backend.tracking.dto.TrackingResponses.InsightView;
import com.aiskincare.backend.tracking.dto.TrackingResponses.TrackingView;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * 피부 추적(15)·인사이트(16)·성분 후보(17) — 저장된 분석을 모아 계산하는 조회 API (new_new 기획 0절: 새 입력 없음). 매 요청 계산하고 캐시하지
 * 않으므로 분석 삭제·탈퇴가 바로 반영된다. 개발용 tracking-* 시나리오면 DB 대신 합성 기록을 쓴다.
 */
@Service
public class TrackingService {
  private final TrackingRepository repository;
  private final TrackingFixtures fixtures;
  private final TrackingProperties props;
  private final IngredientCatalog catalog;
  private final Clock clock;

  @Autowired
  public TrackingService(
      TrackingRepository repository,
      TrackingFixtures fixtures,
      TrackingProperties props,
      JsonMapper json) {
    this(repository, fixtures, props, json, Clock.systemUTC());
  }

  TrackingService(
      TrackingRepository repository,
      TrackingFixtures fixtures,
      TrackingProperties props,
      JsonMapper json,
      Clock clock) {
    this.repository = repository;
    this.fixtures = fixtures;
    this.props = props;
    this.catalog = IngredientCatalog.load("tracking/ingredient-catalog.json", json);
    this.clock = clock;
  }

  public TrackingView tracking(
      long userId,
      TrackingPeriod period,
      TrackingMetric metric,
      ZoneId zone,
      FixtureScenario scenario) {
    Timeline timeline = timeline(userId, zone, TrackingCalculator.days(period), scenario);
    return TrackingCalculator.tracking(timeline, period, metric, zone.getId(), props);
  }

  public InsightView insights(
      long userId, TrackingPeriod period, ZoneId zone, FixtureScenario scenario) {
    Timeline timeline = timeline(userId, zone, TrackingCalculator.days(period), scenario);
    return TrackingCalculator.insights(timeline, period, props);
  }

  /** 전체 기록 기준 — 기간은 중단 제품을 볼 범위(stoppedLookbackDays)로만 쓴다 */
  public IngredientCandidatesView candidates(long userId, ZoneId zone, FixtureScenario scenario) {
    Timeline timeline = timeline(userId, zone, props.stoppedLookbackDays(), scenario);
    IngredientCatalog source = fixture(scenario) ? fixtures.catalog() : catalog;
    return CandidateCalculator.candidates(timeline, source, props);
  }

  private Timeline timeline(long userId, ZoneId zone, int days, FixtureScenario scenario) {
    if (fixture(scenario)) {
      var fixture = fixtures.get(scenario);
      return new Timeline(fixture.records(), zone, fixture.today(), days);
    }
    List<TrackingRecord> records = repository.records(userId);
    return new Timeline(records, zone, LocalDate.now(clock.withZone(zone)), days);
  }

  private static boolean fixture(FixtureScenario scenario) {
    return scenario != null && scenario.tracking();
  }
}
