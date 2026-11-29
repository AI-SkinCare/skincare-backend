package com.aiskincare.backend.tracking;

import com.aiskincare.backend.aiclient.FixtureScenarioStore;
import com.aiskincare.backend.common.enums.TrackingMetric;
import com.aiskincare.backend.common.enums.TrackingPeriod;
import com.aiskincare.backend.common.error.ErrorCode;
import com.aiskincare.backend.common.validation.FieldIssue;
import com.aiskincare.backend.common.web.ApiEnvelope;
import com.aiskincare.backend.common.web.ApiErrorCodes;
import com.aiskincare.backend.common.web.AuthUser;
import com.aiskincare.backend.common.web.CurrentUser;
import com.aiskincare.backend.tracking.dto.TrackingResponses.IngredientCandidatesView;
import com.aiskincare.backend.tracking.dto.TrackingResponses.InsightView;
import com.aiskincare.backend.tracking.dto.TrackingResponses.TrackingView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** new_new 기획 3절 — 본인 데이터만, 모두 조회 (API 15·16·17) */
@Tag(name = "tracking")
@RestController
public class TrackingController {
  private static final String DEFAULT_TZ = "Asia/Seoul";

  private final TrackingService tracking;
  private final FixtureScenarioStore scenarios;

  public TrackingController(TrackingService tracking, FixtureScenarioStore scenarios) {
    this.tracking = tracking;
    this.scenarios = scenarios;
  }

  @Operation(summary = "피부 추적 — 기간별 날짜 그래프 + 날짜별 기록 + 제품 변화 (F01·F05·F06)")
  @ApiErrorCodes(ErrorCode.E4002)
  @GetMapping("/tracking")
  public ApiEnvelope<TrackingView> tracking(
      @CurrentUser AuthUser user,
      @Parameter(
              schema =
                  @Schema(
                      allowableValues = {"7d", "30d"},
                      defaultValue = "7d"))
          @RequestParam(required = false)
          String period,
      @Parameter(
              schema =
                  @Schema(
                      allowableValues = {
                        "overall",
                        "moisture",
                        "elasticity",
                        "pigmentation",
                        "pore"
                      },
                      defaultValue = "overall"))
          @RequestParam(required = false)
          String metric,
      @Parameter(description = "IANA 시간대", schema = @Schema(defaultValue = DEFAULT_TZ))
          @RequestParam(required = false)
          String tz,
      @Parameter(in = ParameterIn.HEADER, description = "개발·테스트용 tracking-* (production에선 무시)")
          @RequestHeader(value = FixtureScenarioStore.HEADER, required = false)
          String scenario) {
    List<FieldIssue> issues = new ArrayList<>();
    TrackingPeriod p = period(period, issues);
    TrackingMetric m = metric == null ? TrackingMetric.OVERALL : TrackingMetric.fromCode(metric);
    if (m == null) issues.add(new FieldIssue("metric", "invalid_value"));
    ZoneId zone = zone(tz, issues);
    if (!issues.isEmpty()) throw FieldIssue.exception(issues);
    return ApiEnvelope.ok(tracking.tracking(user.id(), p, m, zone, scenarios.fromHeader(scenario)));
  }

  @Operation(summary = "AI 인사이트 — 기간 안 기록 사이의 관찰과 다음 행동, 또는 보류 사유 (F07)")
  @ApiErrorCodes(ErrorCode.E4002)
  @GetMapping("/insights")
  public ApiEnvelope<InsightView> insights(
      @CurrentUser AuthUser user,
      @Parameter(
              schema =
                  @Schema(
                      allowableValues = {"7d", "30d"},
                      defaultValue = "7d"))
          @RequestParam(required = false)
          String period,
      @Parameter(description = "IANA 시간대", schema = @Schema(defaultValue = DEFAULT_TZ))
          @RequestParam(required = false)
          String tz,
      @Parameter(in = ParameterIn.HEADER, description = "개발·테스트용 tracking-* (production에선 무시)")
          @RequestHeader(value = FixtureScenarioStore.HEADER, required = false)
          String scenario) {
    List<FieldIssue> issues = new ArrayList<>();
    TrackingPeriod p = period(period, issues);
    ZoneId zone = zone(tz, issues);
    if (!issues.isEmpty()) throw FieldIssue.exception(issues);
    return ApiEnvelope.ok(tracking.insights(user.id(), p, zone, scenarios.fromHeader(scenario)));
  }

  @Operation(summary = "내 성분 후보 — 지금·최근 쓴 제품의 성분과 판단 근거 (F08)")
  @ApiErrorCodes(ErrorCode.E4002)
  @GetMapping("/ingredient-candidates")
  public ApiEnvelope<IngredientCandidatesView> candidates(
      @CurrentUser AuthUser user,
      @Parameter(description = "IANA 시간대", schema = @Schema(defaultValue = DEFAULT_TZ))
          @RequestParam(required = false)
          String tz,
      @Parameter(in = ParameterIn.HEADER, description = "개발·테스트용 tracking-* (production에선 무시)")
          @RequestHeader(value = FixtureScenarioStore.HEADER, required = false)
          String scenario) {
    List<FieldIssue> issues = new ArrayList<>();
    ZoneId zone = zone(tz, issues);
    if (!issues.isEmpty()) throw FieldIssue.exception(issues);
    return ApiEnvelope.ok(tracking.candidates(user.id(), zone, scenarios.fromHeader(scenario)));
  }

  private static TrackingPeriod period(String value, List<FieldIssue> issues) {
    if (value == null) return TrackingPeriod.SEVEN_DAYS;
    TrackingPeriod period = TrackingPeriod.fromCode(value);
    if (period == null) issues.add(new FieldIssue("period", "invalid_value"));
    return period;
  }

  /** IANA 지역 이름만 받는다 ("+09:00" 같은 오프셋은 거절) */
  private static ZoneId zone(String value, List<FieldIssue> issues) {
    String id = value == null ? DEFAULT_TZ : value;
    if (!ZoneId.getAvailableZoneIds().contains(id)) {
      issues.add(new FieldIssue("tz", "invalid_value"));
      return null;
    }
    return ZoneId.of(id);
  }
}
