package com.aiskincare.backend.aiclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.aiskincare.backend.aiclient.AiModels.SkinMetricsResult;
import java.io.IOException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** POST /infer/skin-metrics 응답 검증 (AiResponseParser.skinMetrics, 추가기획 1.4·1.5) */
class SkinMetricsParserTest {
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String FULL_FACE =
      "\"full_face\":{\"moisture\":0.61,\"elasticity\":0.74,\"pigmentation\":0.38,\"pore\":0.45}";

  private static JsonNode body(String metrics) {
    return body(metrics, "0.87", "false");
  }

  private static JsonNode body(String metrics, String confidence, String stub) {
    return JSON.readTree(
        """
        {"roi_detected":["full_face"],"metrics":{%s},"confidence":%s,
         "calibration_applied":true,"is_stub":%s,"model_version":"skin_reg_v1","inference_ms":12}
        """
            .formatted(metrics, confidence, stub));
  }

  private static JsonNode fixture(String name) throws IOException {
    try (var in = new ClassPathResource("fixtures/ai/skin-metrics/" + name).getInputStream()) {
      return JSON.readTree(in);
    }
  }

  private static AiError invalid(JsonNode body) {
    AiError error = catchThrowableOfType(AiError.class, () -> AiResponseParser.skinMetrics(body));
    assertThat(error).as("AiError가 나지 않았다").isNotNull();
    assertThat(error.kind()).isEqualTo(AiError.Kind.INVALID_RESPONSE);
    return error;
  }

  @Test
  @DisplayName("stub fixture: full_face만, is_stub true, 값은 AI 원본 그대로")
  void stubFixture() throws IOException {
    SkinMetricsResult result = AiResponseParser.skinMetrics(fixture("stub.response.json"));
    assertThat(result.stub()).isTrue();
    assertThat(result.metrics()).containsOnlyKeys("full_face");
    assertThat(result.metrics().get("full_face"))
        .containsExactly(
            java.util.Map.entry("moisture", 0.702),
            java.util.Map.entry("elasticity", 0.488),
            java.util.Map.entry("pigmentation", 0.427),
            java.util.Map.entry("pore", 0.661));
    assertThat(result.modelVersion()).isEqualTo("skin_reg_stub");
    assertThat(result.confidence()).isZero();
  }

  @Test
  @DisplayName("real 예시: 9개 부위를 AI 부위 순서로, is_stub false")
  void realFixture() throws IOException {
    SkinMetricsResult result = AiResponseParser.skinMetrics(fixture("real.response.example.json"));
    assertThat(result.stub()).isFalse();
    assertThat(result.calibrationApplied()).isTrue();
    assertThat(result.metrics().keySet()).containsExactlyElementsOf(SkinMetricsResult.ROIS);
    assertThat(result.inferenceMs()).isEqualTo(132);
  }

  @Test
  @DisplayName("모르는 부위·지표 밖 키는 무시, 지표가 빠진 부위는 그 부위만 버린다")
  void lenientRois() {
    var result =
        AiResponseParser.skinMetrics(
            body(
                FULL_FACE
                    + ",\"nose\":{\"moisture\":0.5,\"elasticity\":0.5,\"pigmentation\":0.5,\"pore\":0.5}"
                    + ",\"forehead\":{\"moisture\":0.5,\"elasticity\":0.5,\"pigmentation\":0.5}"
                    + ",\"chin\":{\"moisture\":0.5,\"elasticity\":0.5,\"pigmentation\":0.5,\"pore\":0.5,\"redness\":0.9}"));
    assertThat(result.metrics().keySet()).containsExactly("full_face", "chin");
    assertThat(result.metrics().get("chin")).doesNotContainKey("redness");
  }

  @Test
  @DisplayName("full_face가 없거나 지표가 빠지면 위반")
  void fullFaceRequired() {
    var missing =
        invalid(
            body(
                "\"forehead\":{\"moisture\":0.5,\"elasticity\":0.5,\"pigmentation\":0.5,\"pore\":0.5}"));
    assertThat(missing.issues()).extracting("path").containsExactly("metrics.full_face");
    var partial =
        invalid(body("\"full_face\":{\"moisture\":0.5,\"elasticity\":0.5,\"pigmentation\":0.5}"));
    assertThat(partial.issues()).extracting("path").containsExactly("metrics.full_face.pore");
  }

  @Test
  @DisplayName("어느 부위든 지표가 0–1 밖이거나 숫자가 아니면 위반")
  void outOfRange() {
    var high =
        invalid(
            body(
                FULL_FACE
                    + ",\"chin\":{\"moisture\":1.2,\"elasticity\":0.5,\"pigmentation\":0.5,\"pore\":0.5}"));
    assertThat(high.issues())
        .extracting("path", "reason")
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple("metrics.chin.moisture", "out_of_range"));
    var text =
        invalid(
            body(
                "\"full_face\":{\"moisture\":\"0.5\",\"elasticity\":0.5,\"pigmentation\":0.5,\"pore\":-0.1}"));
    assertThat(text.issues())
        .extracting("path")
        .containsExactly("metrics.full_face.moisture", "metrics.full_face.pore");
  }

  @Test
  @DisplayName("공통 필드 위반: confidence 범위, is_stub 누락, metrics가 객체 아님")
  void commonFields() {
    assertThat(invalid(body(FULL_FACE, "1.5", "false")).issues())
        .extracting("path")
        .containsExactly("confidence");
    assertThat(invalid(body(FULL_FACE, "0.5", "null")).issues())
        .extracting("path")
        .containsExactly("is_stub");
    var notObject =
        invalid(
            JSON.readTree(
                """
                {"metrics":[],"confidence":0,"calibration_applied":false,"is_stub":true,
                 "model_version":"skin_reg_stub","inference_ms":0}
                """));
    assertThat(notObject.issues()).extracting("path").containsExactly("metrics");
  }
}
