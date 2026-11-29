package com.aiskincare.backend.analyses;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiskincare.backend.support.Factories;
import com.aiskincare.backend.support.IntegrationTestBase;
import com.aiskincare.backend.support.TestHttp;
import com.aiskincare.backend.support.TestHttp.Res;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 측면 사진(survey.captureView=side) — fixture는 측면 모델이 있다고 보고한다 */
class SideCaptureIT extends IntegrationTestBase {

  private Res submitWithView(Factories.LoggedIn me, Object captureView) {
    var survey = Factories.defaultSurvey();
    survey.put("captureView", captureView);
    return factories.submit(
        me, Factories.FACE, "face.png", TestHttp.json().writeValueAsString(survey), null);
  }

  @Test
  @DisplayName("(개정) GET /system/status: fixture는 sideCaptureAvailable true")
  void statusReportsSide() {
    var status = http.get("/api/v1/system/status").send().data();
    assertThat(status.get("aiAvailable").booleanValue()).isTrue();
    assertThat(status.get("sideCaptureAvailable").booleanValue()).isTrue();
  }

  @Test
  @DisplayName("(개정) 측면 사진 제출 → 202, 분류 결과와 설문의 captureView가 저장·조회된다")
  void sideSubmission() {
    var me = factories.userWithToken();
    Res created = submitWithView(me, "side");
    assertThat(created.status()).isEqualTo(202);
    String id = created.data().get("analysisId").stringValue();
    assertThat(created.data().get("disease").get("labelEn").stringValue()).isNotBlank();

    var detail = http.get("/api/v1/analyses/" + id).bearer(me.accessToken()).send().data();
    assertThat(detail.get("survey").get("captureView").stringValue()).isEqualTo("side");
  }

  @Test
  @DisplayName("(개정) captureView를 보내지 않으면 survey에 키가 없다(기존 앱 호환)")
  void frontDefault() {
    var me = factories.userWithToken();
    String id = factories.submitOk(me);
    var detail = http.get("/api/v1/analyses/" + id).bearer(me.accessToken()).send().data();
    assertThat(detail.get("survey").has("captureView")).isFalse();
  }

  @Test
  @DisplayName("(개정) captureView가 front·side 밖이면 422 E4002 survey.captureView")
  void invalidView() {
    var me = factories.userWithToken();
    Res res = submitWithView(me, "scalp");
    assertThat(res.status()).isEqualTo(422);
    assertThat(res.errorCode()).isEqualTo("E4002");
    assertThat(res.raw()).contains("survey.captureView");
  }
}
