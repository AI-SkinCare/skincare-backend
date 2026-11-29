package com.aiskincare.backend.analyses;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiskincare.backend.recommendation.RecommendationWorker;
import com.aiskincare.backend.support.Factories;
import com.aiskincare.backend.support.Factories.LoggedIn;
import com.aiskincare.backend.support.IntegrationTestBase;
import com.aiskincare.backend.support.TestHttp;
import com.aiskincare.backend.support.TestHttp.Res;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** 피부 상태 측정 — 접수·조회·이력·재요청·삭제 (추가기획 1.4, API 7·8·9·10) */
class MeasurementIT extends IntegrationTestBase {
  @Autowired RecommendationWorker worker;

  private JsonNode detail(LoggedIn me, String id) {
    Res res = http.get("/api/v1/analyses/" + id).bearer(me.accessToken()).send();
    assertThat(res.status()).isEqualTo(200);
    return res.data();
  }

  private static List<String> keys(JsonNode node) {
    List<String> out = new ArrayList<>();
    node.propertyNames().forEach(out::add);
    return out;
  }

  private static String metric(JsonNode m) {
    return m.get("metric").stringValue()
        + ":"
        + m.get("value").intValue()
        + "/"
        + m.get("score").intValue()
        + "/"
        + m.get("grade").stringValue()
        + "/"
        + m.get("lowerIsBetter").booleanValue();
  }

  private static List<String> metrics(JsonNode summary) {
    List<String> out = new ArrayList<>();
    summary.forEach(m -> out.add(metric(m)));
    return out;
  }

  @Test
  @DisplayName("ok(stub): 202에 measured·데모 값, 1.4 데모 예시와 같은 수치 — GET도 같다")
  void stubMeasurement() {
    LoggedIn me = factories.userWithToken();
    Res created = factories.submit(me);
    assertThat(created.status()).isEqualTo(202);
    JsonNode m = created.data().get("measurement");
    assertThat(keys(m))
        .containsExactly(
            "status",
            "isDemo",
            "overallScore",
            "grade",
            "summary",
            "byRoi",
            "confidence",
            "modelVersion",
            "unavailableReason");
    assertThat(m.get("status").stringValue()).isEqualTo("measured");
    assertThat(m.get("isDemo").booleanValue()).isTrue();
    assertThat(m.get("overallScore").intValue()).isEqualTo(53);
    assertThat(m.get("grade").stringValue()).isEqualTo("normal");
    assertThat(metrics(m.get("summary")))
        .containsExactly(
            "moisture:70/70/good/false",
            "elasticity:49/49/normal/false",
            "pigmentation:43/57/normal/true",
            "pore:66/34/care/true");
    assertThat(m.get("byRoi").isEmpty()).isTrue();
    assertThat(m.get("confidence").doubleValue()).isZero();
    assertThat(m.get("modelVersion").stringValue()).isEqualTo("skin_reg_stub");
    assertThat(m.get("unavailableReason").isNull()).isTrue();

    String id = created.data().get("analysisId").stringValue();
    assertThat(detail(me, id).get("measurement")).isEqualTo(m);
  }

  @Test
  @DisplayName("measure-real: 데모 아님, 5개 부위만 정해진 순서로 (eye_*·lip 제외), 부위별 점수·등급")
  void realMeasurement() {
    LoggedIn me = factories.userWithToken();
    JsonNode m = factories.submit(me, "measure-real").data().get("measurement");
    assertThat(m.get("isDemo").booleanValue()).isFalse();
    assertThat(m.get("overallScore").intValue()).isEqualTo(63);
    assertThat(metrics(m.get("summary")))
        .containsExactly(
            "moisture:61/61/normal/false",
            "elasticity:74/74/good/false",
            "pigmentation:38/62/normal/true",
            "pore:45/55/normal/true");
    List<String> rois = new ArrayList<>();
    m.get("byRoi").forEach(r -> rois.add(r.get("roi").stringValue()));
    assertThat(rois).containsExactly("forehead", "glabella", "cheek_left", "cheek_right", "chin");
    JsonNode forehead = m.get("byRoi").get(0);
    assertThat(keys(forehead)).containsExactly("roi", "overallScore", "grade", "summary");
    assertThat(forehead.get("overallScore").intValue()).isEqualTo(61);
    assertThat(forehead.get("grade").stringValue()).isEqualTo("normal");
    assertThat(metric(forehead.get("summary").get(0))).isEqualTo("moisture:58/58/normal/false");
    // 턱 모공 61 → 39 = 관리 필요 경계
    JsonNode chin = m.get("byRoi").get(4);
    assertThat(metric(chin.get("summary").get(3))).isEqualTo("pore:61/39/care/true");
    assertThat(chin.get("overallScore").intValue()).isEqualTo(64);
    assertThat(m.get("confidence").doubleValue()).isEqualTo(0.87);
    assertThat(m.get("modelVersion").stringValue()).isEqualTo("skin_reg_v1");
  }

  @Test
  @DisplayName("measure-fail: unavailable / ai_error, 키는 모두 있고 값만 null·[] — 추천은 그대로 완료된다")
  void failureDoesNotBlock() {
    LoggedIn me = factories.userWithToken();
    Res created = factories.submit(me, "measure-fail");
    assertThat(created.status()).isEqualTo(202);
    JsonNode m = created.data().get("measurement");
    assertThat(m.toString())
        .isEqualTo(
            "{\"status\":\"unavailable\",\"isDemo\":false,\"overallScore\":null,\"grade\":null,"
                + "\"summary\":[],\"byRoi\":[],\"confidence\":null,\"modelVersion\":null,"
                + "\"unavailableReason\":\"ai_error\"}");
    assertThat(created.data().get("disease").get("labelEn").stringValue()).isEqualTo("atopic");

    String id = created.data().get("analysisId").stringValue();
    worker.tick();
    JsonNode done = detail(me, id);
    assertThat(done.get("status").stringValue()).isEqualTo("COMPLETED");
    assertThat(done.get("recommendationStatus").stringValue()).isEqualTo("generated");
    assertThat(done.get("measurement")).isEqualTo(m);
  }

  @Test
  @DisplayName("측면 사진: not_supported / side_capture")
  void sideCapture() {
    LoggedIn me = factories.userWithToken();
    var survey = Factories.defaultSurvey();
    survey.put("captureView", "side");
    Res created =
        factories.submit(
            me, Factories.FACE, "face.png", TestHttp.json().writeValueAsString(survey), null);
    assertThat(created.status()).isEqualTo(202);
    JsonNode m = created.data().get("measurement");
    assertThat(m.get("status").stringValue()).isEqualTo("not_supported");
    assertThat(m.get("unavailableReason").stringValue()).isEqualTo("side_capture");
    assertThat(m.get("summary").isEmpty()).isTrue();
    assertThat(m.get("overallScore").isNull()).isTrue();
  }

  @Test
  @DisplayName("DB: AI 0–1 원본과 overall_score를 저장한다")
  void stored() {
    LoggedIn me = factories.userWithToken();
    String id = factories.submitOk(me);
    var row =
        jdbc.sql(
                "SELECT status, is_demo, overall_score, metrics::text AS metrics"
                    + " FROM analysis_measurements WHERE analysis_id = :id")
            .param("id", id)
            .query()
            .singleRow();
    assertThat(row.get("status")).isEqualTo("measured");
    assertThat(row.get("is_demo")).isEqualTo(true);
    assertThat(((Number) row.get("overall_score")).intValue()).isEqualTo(53);
    assertThat((String) row.get("metrics")).contains("\"moisture\": 0.702");
  }

  @Test
  @DisplayName("재요청(10번): 다시 측정하지 않고 저장한 값을 돌려준다")
  void retryKeepsStoredMeasurement() {
    LoggedIn me = factories.userWithToken();
    Res created = factories.submit(me, "rec-timeout");
    String id = created.data().get("analysisId").stringValue();
    worker.tick();
    assertThat(statusOf(id)).isEqualTo("FAILED");
    Res retried =
        http.post("/api/v1/analyses/" + id + "/recommendation/retry")
            .bearer(me.accessToken())
            .header("X-Fixture-Scenario", "measure-real")
            .send();
    assertThat(retried.status()).isEqualTo(202);
    assertThat(retried.data().get("measurement")).isEqualTo(created.data().get("measurement"));
    assertThat(retried.data().get("measurement").get("isDemo").booleanValue()).isTrue();
  }

  @Test
  @DisplayName("이력(8번): 요약 4개 키만, 측정 행이 없는 구버전 분석은 null")
  void listSummary() {
    LoggedIn me = factories.userWithToken();
    String old = factories.submitOk(me, "measure-fail");
    worker.tick();
    jdbc.sql("DELETE FROM analysis_measurements WHERE analysis_id = :id").param("id", old).update();
    factories.submitOk(me, "measure-real");

    JsonNode items =
        http.get("/api/v1/analyses").bearer(me.accessToken()).send().data().get("items");
    JsonNode latest = items.get(0).get("measurement");
    assertThat(latest.toString())
        .isEqualTo(
            "{\"status\":\"measured\",\"isDemo\":false,\"overallScore\":63,\"grade\":\"normal\"}");
    assertThat(items.get(1).get("measurement").isNull()).isTrue();
    assertThat(detail(me, old).get("measurement").isNull()).isTrue();
  }

  @Test
  @DisplayName("이력: 측정 실패 행은 점수·등급 null")
  void listUnavailable() {
    LoggedIn me = factories.userWithToken();
    factories.submitOk(me, "measure-fail");
    JsonNode item =
        http.get("/api/v1/analyses").bearer(me.accessToken()).send().data().get("items").get(0);
    assertThat(item.get("measurement").toString())
        .isEqualTo(
            "{\"status\":\"unavailable\",\"isDemo\":false,\"overallScore\":null,\"grade\":null}");
  }

  @Test
  @DisplayName("분석 삭제 시 측정 행도 삭제된다 (CASCADE)")
  void deleteCascades() {
    LoggedIn me = factories.userWithToken();
    String id = factories.submitOk(me);
    assertThat(count("analysis_measurements")).isEqualTo(1);
    Res deleted = http.delete("/api/v1/analyses/" + id).bearer(me.accessToken()).send();
    assertThat(deleted.status()).isEqualTo(204);
    assertThat(count("analysis_measurements")).isZero();
  }
}
