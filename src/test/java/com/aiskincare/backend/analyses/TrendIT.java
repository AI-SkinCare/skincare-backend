package com.aiskincare.backend.analyses;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiskincare.backend.recommendation.RecommendationWorker;
import com.aiskincare.backend.support.Factories;
import com.aiskincare.backend.support.Factories.LoggedIn;
import com.aiskincare.backend.support.IntegrationTestBase;
import com.aiskincare.backend.support.TestHttp;
import com.aiskincare.backend.support.TestHttp.Res;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** GET /analyses/{id}/trend — 이전 측정과 비교 (추가기획 1.4, API 14) */
class TrendIT extends IntegrationTestBase {
  @Autowired RecommendationWorker worker;

  /** 제출하고 추천까지 끝낸다 — 다음 제출이 진행 중 제한(E4004)에 걸리지 않게 */
  private String submitDone(LoggedIn me, String scenario) {
    String id = factories.submitOk(me, scenario);
    worker.tick();
    return id;
  }

  private String submitDone(LoggedIn me, String scenario, String captureView) {
    var survey = Factories.defaultSurvey();
    survey.put("captureView", captureView);
    Res res =
        factories.submit(
            me, Factories.FACE, "face.png", TestHttp.json().writeValueAsString(survey), scenario);
    assertThat(res.status()).isEqualTo(202);
    worker.tick();
    return res.data().get("analysisId").stringValue();
  }

  private Res trend(LoggedIn me, String id) {
    return http.get("/api/v1/analyses/" + id + "/trend").bearer(me.accessToken()).send();
  }

  private JsonNode trendData(LoggedIn me, String id) {
    Res res = trend(me, id);
    assertThat(res.status()).isEqualTo(200);
    return res.data();
  }

  /** 1.4 비교 예시의 이전 값(종합 60)으로 바꾼다 */
  private void setPreviousExample(String id) {
    jdbc.sql(
            """
            UPDATE analysis_measurements
            SET metrics = CAST(:metrics AS jsonb), overall_score = 60
            WHERE analysis_id = :id
            """)
        .param(
            "metrics",
            TestHttp.json()
                .writeValueAsString(
                    Map.of(
                        "full_face",
                        Map.of(
                            "moisture",
                            0.54,
                            "elasticity",
                            0.72,
                            "pigmentation",
                            0.40,
                            "pore",
                            0.47))))
        .param("id", id)
        .update();
  }

  @Test
  @DisplayName("비교 가능: 직전 실측과 좋은 방향 점수 차이 — 1.4 예시(▲3, 수분 7, 나머지 2)")
  void comparable() {
    LoggedIn me = factories.userWithToken();
    String previous = submitDone(me, "measure-real");
    setPreviousExample(previous);
    String current = submitDone(me, "measure-real");

    JsonNode data = trendData(me, current);
    assertThat(data.get("comparable").booleanValue()).isTrue();
    assertThat(data.get("reason").isNull()).isTrue();
    assertThat(data.get("current").get("analysisId").stringValue()).isEqualTo(current);
    assertThat(data.get("current").get("createdAt").stringValue()).endsWith("Z");
    assertThat(data.get("current").get("overallScore").intValue()).isEqualTo(63);
    assertThat(data.get("current").get("scores").toString())
        .isEqualTo("{\"moisture\":61,\"elasticity\":74,\"pigmentation\":62,\"pore\":55}");
    assertThat(data.get("previous").get("analysisId").stringValue()).isEqualTo(previous);
    assertThat(data.get("previous").get("overallScore").intValue()).isEqualTo(60);
    assertThat(data.get("previous").get("scores").toString())
        .isEqualTo("{\"moisture\":54,\"elasticity\":72,\"pigmentation\":60,\"pore\":53}");
    assertThat(data.get("delta").toString())
        .isEqualTo(
            "{\"overallScore\":3,\"moisture\":7,\"elasticity\":2,\"pigmentation\":2,\"pore\":2}");
  }

  @Test
  @DisplayName("이전 측정 없음: comparable false / no_previous, current는 있고 previous·delta null")
  void noPrevious() {
    LoggedIn me = factories.userWithToken();
    String id = submitDone(me, "measure-real");
    JsonNode data = trendData(me, id);
    assertThat(data.get("comparable").booleanValue()).isFalse();
    assertThat(data.get("reason").stringValue()).isEqualTo("no_previous");
    assertThat(data.get("current").get("overallScore").intValue()).isEqualTo(63);
    assertThat(data.get("previous").isNull()).isTrue();
    assertThat(data.get("delta").isNull()).isTrue();
  }

  @Test
  @DisplayName("데모 값: 이번이 데모면 current_is_demo(current null), 이전 데모 측정은 비교 대상에서 뺀다")
  void demoExcluded() {
    LoggedIn me = factories.userWithToken();
    String demo = submitDone(me, null);
    JsonNode self = trendData(me, demo);
    assertThat(self.get("reason").stringValue()).isEqualTo("current_is_demo");
    assertThat(self.get("current").isNull()).isTrue();

    String real = submitDone(me, "measure-real");
    assertThat(trendData(me, real).get("reason").stringValue()).isEqualTo("no_previous");
  }

  @Test
  @DisplayName("이번이 측정 실패·측정 없는 구버전 행이면 current_not_measured, current null")
  void currentNotMeasured() {
    LoggedIn me = factories.userWithToken();
    String failed = submitDone(me, "measure-fail");
    JsonNode data = trendData(me, failed);
    assertThat(data.get("reason").stringValue()).isEqualTo("current_not_measured");
    assertThat(data.get("current").isNull()).isTrue();

    String old = submitDone(me, "measure-real");
    jdbc.sql("DELETE FROM analysis_measurements WHERE analysis_id = :id").param("id", old).update();
    assertThat(trendData(me, old).get("reason").stringValue()).isEqualTo("current_not_measured");
  }

  @Test
  @DisplayName("촬영 구도가 다르면 비교하지 않는다 — captureView 없음은 front와 같다")
  void captureViewMustMatch() {
    LoggedIn me = factories.userWithToken();
    // 측면 측정은 1차에 없으므로, 측정됐다고 가정하고 행을 바꾼다
    String side = submitDone(me, "measure-real", "side");
    jdbc.sql(
            """
            UPDATE analysis_measurements
            SET status = 'measured', unavailable_reason = NULL, is_demo = false, overall_score = 60,
                metrics = '{"full_face":{"moisture":0.54,"elasticity":0.72,"pigmentation":0.40,"pore":0.47}}'
            WHERE analysis_id = :id
            """)
        .param("id", side)
        .update();
    String legacyFront = submitDone(me, "measure-real");
    String front = submitDone(me, "measure-real", "front");
    submitDone(me, "measure-real", "side");
    String latestSide =
        jdbc.sql("SELECT id FROM analyses ORDER BY created_at DESC, id DESC LIMIT 1")
            .query(String.class)
            .single();
    jdbc.sql(
            """
            UPDATE analysis_measurements
            SET status = 'measured', unavailable_reason = NULL, is_demo = false, overall_score = 60,
                metrics = '{"full_face":{"moisture":0.54,"elasticity":0.72,"pigmentation":0.40,"pore":0.47}}'
            WHERE analysis_id = :id
            """)
        .param("id", latestSide)
        .update();
    // 측면끼리는 비교한다
    assertThat(trendData(me, latestSide).get("previous").get("analysisId").stringValue())
        .isEqualTo(side);

    JsonNode data = trendData(me, front);
    assertThat(data.get("comparable").booleanValue()).isTrue();
    assertThat(data.get("previous").get("analysisId").stringValue()).isEqualTo(legacyFront);
    // 앞선 분석이 측면뿐이면 비교할 것이 없다
    assertThat(trendData(me, legacyFront).get("reason").stringValue()).isEqualTo("no_previous");
  }

  @Test
  @DisplayName("직전 실측을 찾는다: 실패·데모는 건너뛰고, {id}보다 뒤의 분석은 보지 않는다")
  void picksLatestEarlierComparable() {
    LoggedIn me = factories.userWithToken();
    String first = submitDone(me, "measure-real");
    String second = submitDone(me, "measure-real");
    submitDone(me, "measure-fail");
    submitDone(me, null);
    String last = submitDone(me, "measure-real");

    assertThat(trendData(me, last).get("previous").get("analysisId").stringValue())
        .isEqualTo(second);
    assertThat(trendData(me, second).get("previous").get("analysisId").stringValue())
        .isEqualTo(first);
    assertThat(trendData(me, first).get("reason").stringValue()).isEqualTo("no_previous");
  }

  @Test
  @DisplayName("남의 분석·없는 id·ULID 형식 아님 → 404 E4003, 다른 사용자의 측정과 비교하지 않는다, 토큰 없음 → 401")
  void ownership() {
    LoggedIn owner = factories.userWithToken();
    String theirs = submitDone(owner, "measure-real");
    LoggedIn other = factories.userWithToken();
    Res res = trend(other, theirs);
    assertThat(res.status()).isEqualTo(404);
    assertThat(res.errorCode()).isEqualTo("E4003");
    assertThat(trend(other, "01J9Z3K5V8Q2M4N6P8R0S2T4V6").status()).isEqualTo(404);
    assertThat(trend(other, "not-a-ulid").errorCode()).isEqualTo("E4003");

    String mine = submitDone(other, "measure-real");
    assertThat(trendData(other, mine).get("reason").stringValue()).isEqualTo("no_previous");

    Res anonymous = http.get("/api/v1/analyses/" + theirs + "/trend").send();
    assertThat(anonymous.status()).isEqualTo(401);
    assertThat(anonymous.errorCode()).isEqualTo("E1001");
  }
}
