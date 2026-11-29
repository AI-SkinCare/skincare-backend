package com.aiskincare.backend.tracking;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiskincare.backend.recommendation.RecommendationWorker;
import com.aiskincare.backend.support.Factories;
import com.aiskincare.backend.support.Factories.LoggedIn;
import com.aiskincare.backend.support.IntegrationTestBase;
import com.aiskincare.backend.support.TestHttp;
import com.aiskincare.backend.support.TestHttp.Res;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** GET /tracking·/insights·/ingredient-candidates (new_new 기획 3절, API 15·16·17) */
class TrackingIT extends IntegrationTestBase {
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

  @Autowired RecommendationWorker worker;

  private Res get(LoggedIn me, String path, String scenario) {
    var req = http.get("/api/v1" + path).bearer(me.accessToken());
    if (scenario != null) req.header("X-Fixture-Scenario", scenario);
    return req.send();
  }

  private JsonNode data(LoggedIn me, String path) {
    Res res = get(me, path, null);
    assertThat(res.status()).as(res.raw()).isEqualTo(200);
    return res.data();
  }

  private static List<String> keys(JsonNode node) {
    List<String> out = new ArrayList<>();
    node.propertyNames().forEach(out::add);
    return out;
  }

  /** measure-real(데모 아님)으로 제출하고 추천까지 끝낸 뒤 created_at을 옮긴다 */
  private String analysisAt(LoggedIn me, OffsetDateTime at, List<String> products) {
    var survey = Factories.defaultSurvey();
    survey.put("currentProducts", products);
    Res res =
        factories.submit(
            me,
            Factories.FACE,
            "face.png",
            TestHttp.json().writeValueAsString(survey),
            "measure-real");
    assertThat(res.status()).as(res.raw()).isEqualTo(202);
    worker.tick();
    String id = res.data().get("analysisId").stringValue();
    jdbc.sql("UPDATE analyses SET created_at = :at WHERE id = :id")
        .param("at", at)
        .param("id", id)
        .update();
    return id;
  }

  private static OffsetDateTime kstMidnight(LocalDate date) {
    return date.atStartOfDay(SEOUL).toOffsetDateTime().withOffsetSameInstant(ZoneOffset.UTC);
  }

  @Test
  @DisplayName("인증 없음 → 401 E1001, period·metric·tz 형식 오류 → 422 E4002 + 필드")
  void validation() {
    assertThat(http.get("/api/v1/tracking").send().errorCode()).isEqualTo("E1001");
    assertThat(http.get("/api/v1/insights").send().status()).isEqualTo(401);
    assertThat(http.get("/api/v1/ingredient-candidates").send().status()).isEqualTo(401);
    LoggedIn me = factories.userWithToken();
    Res bad = get(me, "/tracking?period=14d&metric=redness&tz=Mars/Base", null);
    assertThat(bad.status()).isEqualTo(422);
    assertThat(bad.errorCode()).isEqualTo("E4002");
    assertThat(bad.raw()).contains("\"period\"").contains("\"metric\"").contains("\"tz\"");
    assertThat(get(me, "/insights?tz=%2B09:00", null).status()).isEqualTo(422);
    assertThat(get(me, "/ingredient-candidates?tz=Nowhere", null).status()).isEqualTo(422);
  }

  @Test
  @DisplayName("기록 0건: 빈 그래프·보류·빈 후보, 기본값 7d·overall·Asia/Seoul")
  void empty() {
    LoggedIn me = factories.userWithToken();
    JsonNode t = data(me, "/tracking");
    assertThat(keys(t))
        .containsExactly(
            "period", "from", "to", "tz", "metric", "metrics", "points", "days", "productEvents");
    assertThat(t.get("period").stringValue()).isEqualTo("7d");
    assertThat(t.get("metric").stringValue()).isEqualTo("overall");
    assertThat(t.get("tz").stringValue()).isEqualTo("Asia/Seoul");
    assertThat(t.get("to").stringValue()).isEqualTo(LocalDate.now(SEOUL).toString());
    assertThat(t.get("from").stringValue()).isEqualTo(LocalDate.now(SEOUL).minusDays(6).toString());
    assertThat(t.get("points").isEmpty()).isTrue();
    assertThat(t.get("metrics").toString())
        .isEqualTo(
            "[{\"code\":\"overall\",\"label\":\"종합\",\"available\":true},"
                + "{\"code\":\"moisture\",\"label\":\"수분\",\"available\":false},"
                + "{\"code\":\"elasticity\",\"label\":\"탄력\",\"available\":true},"
                + "{\"code\":\"pigmentation\",\"label\":\"색소침착\",\"available\":true},"
                + "{\"code\":\"pore\",\"label\":\"모공\",\"available\":true}]");
    JsonNode i = data(me, "/insights");
    assertThat(keys(i))
        .containsExactly(
            "period",
            "from",
            "to",
            "status",
            "withheldReasons",
            "basis",
            "observations",
            "nextActions");
    assertThat(i.get("status").stringValue()).isEqualTo("withheld");
    assertThat(i.get("nextActions").size()).isPositive();
    assertThat(data(me, "/ingredient-candidates").toString())
        .isEqualTo(
            "{\"asOf\":\""
                + LocalDate.now(SEOUL)
                + "\",\"candidates\":[],\"unmatchedProducts\":[]}");
  }

  @Test
  @DisplayName("실제 기록: KST 자정(UTC 15:00) 경계, 하루 여러 분석 중 가장 늦은 것이 대표, 제품 이벤트")
  void realRecords() {
    LoggedIn me = factories.userWithToken();
    LocalDate today = LocalDate.now(SEOUL);
    LocalDate yesterday = today.minusDays(1);
    String early = analysisAt(me, kstMidnight(yesterday).plusHours(1), List.of("토너"));
    String late = analysisAt(me, kstMidnight(yesterday).plusHours(9), List.of("토너", "레티놀 세럼"));
    String midnight = analysisAt(me, kstMidnight(today), List.of("토너", "레티놀 세럼"));

    JsonNode t = data(me, "/tracking");
    assertThat(t.get("points").toString())
        .isEqualTo(
            "[{\"date\":\""
                + yesterday
                + "\",\"analysisId\":\""
                + late
                + "\",\"value\":63},"
                + "{\"date\":\""
                + today
                + "\",\"analysisId\":\""
                + midnight
                + "\",\"value\":63}]");
    JsonNode day = t.get("days").get(1);
    assertThat(day.get("representativeAnalysisId").stringValue()).isEqualTo(late);
    assertThat(day.get("analyses").get(0).get("analysisId").stringValue()).isEqualTo(early);
    JsonNode a = day.get("analyses").get(0);
    assertThat(keys(a))
        .containsExactly(
            "analysisId",
            "createdAt",
            "status",
            "valid",
            "invalidReason",
            "diseaseLabel",
            "overallScore",
            "isDemo",
            "sleepHours",
            "productCount");
    assertThat(a.get("diseaseLabel").stringValue()).isEqualTo("아토피");
    assertThat(a.get("sleepHours").intValue()).isEqualTo(6);
    assertThat(a.get("productCount").intValue()).isEqualTo(1);
    assertThat(t.get("productEvents").toString())
        .isEqualTo(
            "[{\"date\":\""
                + yesterday
                + "\",\"type\":\"added\",\"product\":\"레티놀 세럼\","
                + "\"analysisId\":\""
                + late
                + "\",\"previousAnalysisId\":\""
                + early
                + "\"}]");

    // UTC로 보면 KST 자정 분석(UTC 15:00)은 어제, KST 어제 새벽 분석은 그제다
    JsonNode utc = data(me, "/tracking?tz=UTC");
    assertThat(utc.get("days").get(0).get("date").stringValue()).isEqualTo(yesterday.toString());
    List<String> ids = new ArrayList<>();
    utc.get("days").get(0).get("analyses").forEach(x -> ids.add(x.get("analysisId").stringValue()));
    assertThat(ids).containsExactly(late, midnight);
    assertThat(utc.get("days").get(1).get("date").stringValue())
        .isEqualTo(yesterday.minusDays(1).toString());
  }

  @Test
  @DisplayName("데모 측정(ok)·측정 실패는 점에서 빠지고 기록에는 남는다, 남의 기록은 섞이지 않는다, 삭제는 바로 반영")
  void ownershipAndDeletion() {
    LoggedIn me = factories.userWithToken();
    String demo = factories.submitOk(me);
    worker.tick();
    String failed = factories.submitOk(me, "measure-fail");
    worker.tick();
    LoggedIn other = factories.userWithToken();
    analysisAt(other, OffsetDateTime.now(ZoneOffset.UTC), List.of("토너"));

    JsonNode t = data(me, "/tracking");
    assertThat(t.get("points").isEmpty()).isTrue();
    List<String> reasons = new ArrayList<>();
    t.get("days")
        .get(0)
        .get("analyses")
        .forEach(a -> reasons.add(a.get("invalidReason").stringValue()));
    assertThat(reasons).containsExactly("demo", "not_measured");
    assertThat(t.get("days").get(0).get("analyses").get(0).get("isDemo").booleanValue()).isTrue();
    assertThat(data(me, "/insights").get("withheldReasons").get(0).get("code").stringValue())
        .isEqualTo("demo_only");

    http.delete("/api/v1/analyses/" + demo).bearer(me.accessToken()).send();
    http.delete("/api/v1/analyses/" + failed).bearer(me.accessToken()).send();
    assertThat(data(me, "/tracking").get("days").isEmpty()).isTrue();
    assertThat(data(other, "/tracking").get("points").size()).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "fixture tracking-rich(30d): 9일·유효 7일·이벤트 2개, 인사이트 수면·제품 관찰, 성분 watch 2·hold 1·미매칭 1")
  void richFixture() {
    LoggedIn me = factories.userWithToken();
    JsonNode t = get(me, "/tracking?period=30d", "tracking-rich").data();
    assertThat(t.get("from").stringValue()).isEqualTo("2026-10-31");
    assertThat(t.get("to").stringValue()).isEqualTo("2026-11-29");
    assertThat(t.get("days").size()).isEqualTo(9);
    assertThat(t.get("points").size()).isEqualTo(7);
    assertThat(t.get("productEvents").size()).isEqualTo(2);

    JsonNode i = get(me, "/insights?period=30d", "tracking-rich").data();
    assertThat(i.get("status").stringValue()).isEqualTo("generated");
    assertThat(i.get("basis").toString())
        .isEqualTo("{\"analysisCount\":10,\"validDayCount\":7,\"metric\":\"overall\"}");
    List<String> kinds = new ArrayList<>();
    i.get("observations").forEach(o -> kinds.add(o.get("kind").stringValue()));
    assertThat(kinds).containsExactly("sleep", "product");
    JsonNode sleep = i.get("observations").get(0).get("evidence");
    assertThat(keys(sleep)).containsExactly("groupA", "groupB", "analysisIds");
    assertThat(sleep.get("groupA").toString())
        .isEqualTo("{\"label\":\"수면 6시간 미만\",\"days\":3,\"average\":57}");
    JsonNode product = i.get("observations").get(1).get("evidence");
    assertThat(keys(product))
        .containsExactly("product", "eventDate", "type", "before", "after", "analysisIds");
    assertThat(i.get("nextActions").get(1).stringValue())
        .isEqualTo("레티놀 세럼은 다른 제품을 바꾸지 않은 채로 1–2주 더 기록해 보세요.");

    JsonNode c = get(me, "/ingredient-candidates", "tracking-rich").data();
    List<String> statuses = new ArrayList<>();
    c.get("candidates").forEach(x -> statuses.add(x.get("status").stringValue()));
    assertThat(statuses).containsExactly("watch", "watch", "hold");
    assertThat(c.get("candidates").get(0).has("holdReason")).isFalse();
    assertThat(c.get("candidates").get(2).get("holdReason").stringValue())
        .isEqualTo("avoid_listed");
    assertThat(c.get("unmatchedProducts").toString())
        .isEqualTo("[{\"name\":\"엄마가 준 크림\",\"lastSeen\":\"2026-11-27\"}]");
  }

  @Test
  @DisplayName("fixture sparse·simultaneous·demo·empty: 3.5 표의 보류 사유")
  void otherFixtures() {
    LoggedIn me = factories.userWithToken();
    assertThat(reason(me, "tracking-sparse")).isEqualTo("insufficient_records");
    assertThat(reason(me, "tracking-simultaneous")).isEqualTo("simultaneous_changes");
    assertThat(reason(me, "tracking-demo")).isEqualTo("demo_only");
    assertThat(reason(me, "tracking-empty")).isEqualTo("insufficient_records");
    assertThat(get(me, "/tracking?period=30d", "tracking-demo").data().get("points").isEmpty())
        .isTrue();
    assertThat(
            get(me, "/ingredient-candidates", "tracking-simultaneous")
                .data()
                .get("candidates")
                .get(0)
                .get("holdReason")
                .stringValue())
        .isEqualTo("simultaneous_changes");
    assertThat(
            get(me, "/ingredient-candidates", "tracking-sparse")
                .data()
                .get("candidates")
                .get(0)
                .get("holdReason")
                .stringValue())
        .isEqualTo("insufficient_records");
  }

  private String reason(LoggedIn me, String scenario) {
    JsonNode i = get(me, "/insights?period=30d", scenario).data();
    assertThat(i.get("status").stringValue()).isEqualTo("withheld");
    return i.get("withheldReasons").get(0).get("code").stringValue();
  }
}
