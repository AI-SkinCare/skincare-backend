package com.aiskincare.backend.aiclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.aiskincare.backend.aiclient.AiModels.AiCallContext;
import com.aiskincare.backend.aiclient.AiModels.ClassifyInput;
import com.aiskincare.backend.aiclient.AiModels.DiseaseRecommendRequest;
import com.aiskincare.backend.aiclient.AiModels.SkinMetricsInput;
import com.aiskincare.backend.common.enums.DiseaseLabel;
import com.aiskincare.backend.common.enums.FixtureScenario;
import com.aiskincare.backend.common.enums.RecommendationStatus;
import com.aiskincare.backend.knowledge.Knowledge;
import com.aiskincare.backend.support.FakeSleeper;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** TRD §12.7 */
class FixtureAiClientTest {
  private static final ClassifyInput INPUT = new ClassifyInput(new byte[4], "image/png");
  private static final DiseaseRecommendRequest REQUEST =
      new DiseaseRecommendRequest(
          Map.of("label_en", "atopic"), Map.of("gender", "female", "ageBand", "20s"));
  private final FakeSleeper sleeper = new FakeSleeper();

  private FixtureAiClient ai(FixtureScenario scenario) {
    return new FixtureAiClient(scenario, sleeper, JsonMapper.builder().build());
  }

  private static AiCallContext ctx(FixtureScenario scenario) {
    return new AiCallContext("r", scenario);
  }

  @Test
  @DisplayName("ok: 아토피 0.9 분류, 추천 generated 1초 지연, 받은 요청 기록")
  void ok() {
    var ai = ai(FixtureScenario.OK);
    var disease = ai.classify(INPUT, ctx(null));
    assertThat(disease.label()).isEqualTo(DiseaseLabel.ATOPIC);
    assertThat(disease.uncertain()).isFalse();
    var result = ai.recommend(REQUEST, ctx(null));
    assertThat(result.status()).isEqualTo(RecommendationStatus.GENERATED);
    assertThat(result.recommendation()).isNotNull();
    assertThat(sleeper.calls()).containsExactly(FixtureAiClient.REC_DELAY);
    assertThat(ai.recommendRequests()).containsExactly(REQUEST);
  }

  @Test
  @DisplayName("uncertain: 분류 uncertain=true, 추천 보류(지연 없음)")
  void uncertain() {
    var ai = ai(FixtureScenario.OK);
    assertThat(ai.classify(INPUT, ctx(FixtureScenario.UNCERTAIN)).uncertain()).isTrue();
    var result = ai.recommend(REQUEST, ctx(FixtureScenario.UNCERTAIN));
    assertThat(result.status()).isEqualTo(RecommendationStatus.UNCERTAIN);
    assertThat(result.recommendation()).isNull();
    assertThat(sleeper.calls()).isEmpty();
  }

  @Test
  @DisplayName("no-concern: 정상 분류, 추천 no_concern 보류")
  void noConcern() {
    var ai = ai(FixtureScenario.NO_CONCERN);
    assertThat(ai.classify(INPUT, ctx(null)).label()).isEqualTo(DiseaseLabel.NORMAL);
    var result = ai.recommend(REQUEST, ctx(null));
    assertThat(result.status()).isEqualTo(RecommendationStatus.NO_CONCERN);
    assertThat(result.recommendation()).isNull();
  }

  @Test
  @DisplayName("(개정) quality-rejected: 아토피 0.9 분류, 추천 quality_rejected 보류(1초 지연)·품질 사유 보존")
  void qualityRejected() {
    var ai = ai(FixtureScenario.OK);
    var disease = ai.classify(INPUT, ctx(FixtureScenario.QUALITY_REJECTED));
    assertThat(disease.label()).isEqualTo(DiseaseLabel.ATOPIC);
    assertThat(disease.uncertain()).isFalse();
    var result = ai.recommend(REQUEST, ctx(FixtureScenario.QUALITY_REJECTED));
    assertThat(result.status()).isEqualTo(RecommendationStatus.QUALITY_REJECTED);
    assertThat(result.recommendation()).isNull();
    assertThat(result.guidance()).isNotEmpty();
    assertThat(result.generation().qualityIssues()).containsExactly("no_supported_ingredients");
    // 예시에 출처가 없으므로 모델 생성으로 추정하지 않는다
    assertThat(result.generation().origin()).isNull();
    assertThat(sleeper.calls()).containsExactly(FixtureAiClient.REC_DELAY);
  }

  @Test
  @DisplayName("(개정) health는 측면 모델도 있다고 보고하고, 측면 사진도 같은 기록으로 분류한다")
  void sideCapture() {
    var ai = ai(FixtureScenario.OK);
    assertThat(ai.health().sideDinoLoaded()).isTrue();
    var side = new ClassifyInput(new byte[4], "image/png", "side");
    assertThat(ai.classify(side, ctx(null)).label()).isEqualTo(DiseaseLabel.ATOPIC);
  }

  @Test
  @DisplayName("(개정) 지식 검색: kind별 기록을 검증해 돌려주고, ai-down이면 connection")
  void knowledge() {
    var ai = ai(FixtureScenario.OK);
    for (String kind : new String[] {"guide", "research", "label"}) {
      var answer = ai.searchKnowledge(new Knowledge.Query("보습제", kind), ctx(null));
      assertThat(answer.kind()).isEqualTo(kind);
      assertThat(answer.sources()).isNotEmpty();
    }
    AiError error =
        catchThrowableOfType(
            AiError.class,
            () ->
                ai(FixtureScenario.AI_DOWN)
                    .searchKnowledge(new Knowledge.Query("보습제", null), ctx(null)));
    assertThat(error.kind()).isEqualTo(AiError.Kind.CONNECTION);
  }

  @Test
  @DisplayName("no-face: 분류 422 E2001")
  void noFace() {
    AiError error =
        catchThrowableOfType(
            AiError.class,
            () -> ai(FixtureScenario.OK).classify(INPUT, ctx(FixtureScenario.NO_FACE)));
    assertThat(error.kind()).isEqualTo(AiError.Kind.HTTP);
    assertThat(error.status()).isEqualTo(422);
    assertThat(error.code()).isEqualTo("E2001");
  }

  @Test
  @DisplayName("rec-timeout: 추천 504 E3002 즉시")
  void recTimeout() {
    AiError error =
        catchThrowableOfType(
            AiError.class, () -> ai(FixtureScenario.REC_TIMEOUT).recommend(REQUEST, ctx(null)));
    assertThat(error.status()).isEqualTo(504);
    assertThat(error.code()).isEqualTo("E3002");
    assertThat(sleeper.calls()).isEmpty();
  }

  @Test
  @DisplayName("rec-slow: 60초 지연 후 generated")
  void recSlow() {
    var result = ai(FixtureScenario.OK).recommend(REQUEST, ctx(FixtureScenario.REC_SLOW));
    assertThat(result.status()).isEqualTo(RecommendationStatus.GENERATED);
    assertThat(sleeper.calls()).containsExactly(FixtureAiClient.REC_SLOW_DELAY);
  }

  @Test
  @DisplayName("ai-down: 분류·추천·health 모두 connection")
  void aiDown() {
    var ai = ai(FixtureScenario.AI_DOWN);
    assertThatThrownBy(() -> ai.classify(INPUT, ctx(null))).isInstanceOf(AiError.class);
    assertThat(catchThrowableOfType(AiError.class, () -> ai.recommend(REQUEST, ctx(null))).kind())
        .isEqualTo(AiError.Kind.CONNECTION);
    assertThat(catchThrowableOfType(AiError.class, ai::health).kind())
        .isEqualTo(AiError.Kind.CONNECTION);
  }

  @Test
  @DisplayName("health는 env 시나리오만 따르고 분류기가 로드된 것으로 답한다")
  void healthFollowsEnv() {
    var health = ai(FixtureScenario.NO_FACE).health();
    assertThat(health.status()).isEqualTo("ok");
    assertThat(health.diseaseLoaded()).isTrue();
  }

  private static final SkinMetricsInput SKIN = new SkinMetricsInput(new byte[4], "image/png");

  @Test
  @DisplayName("(추가기획) 피부 측정: 기본은 stub(데모 값, full_face만), measure-real은 9개 부위·데모 아님")
  void skinMetrics() {
    var ai = ai(FixtureScenario.OK);
    var stub = ai.skinMetrics(SKIN, ctx(null));
    assertThat(stub.stub()).isTrue();
    assertThat(stub.metrics()).containsOnlyKeys("full_face");
    assertThat(ai.skinMetrics(SKIN, ctx(FixtureScenario.UNCERTAIN)).stub()).isTrue();
    var real = ai.skinMetrics(SKIN, ctx(FixtureScenario.MEASURE_REAL));
    assertThat(real.stub()).isFalse();
    assertThat(real.metrics()).hasSize(9);
    assertThat(real.modelVersion()).isEqualTo("skin_reg_v1");
  }

  @Test
  @DisplayName("(추가기획) measure-fail은 측정만 http 오류, ai-down은 connection")
  void skinMetricsFailures() {
    var ai = ai(FixtureScenario.OK);
    AiError fail =
        catchThrowableOfType(
            AiError.class, () -> ai.skinMetrics(SKIN, ctx(FixtureScenario.MEASURE_FAIL)));
    assertThat(fail.kind()).isEqualTo(AiError.Kind.HTTP);
    AiError down =
        catchThrowableOfType(
            AiError.class, () -> ai.skinMetrics(SKIN, ctx(FixtureScenario.AI_DOWN)));
    assertThat(down.kind()).isEqualTo(AiError.Kind.CONNECTION);
  }

  @Test
  @DisplayName("(추가기획) measure-real·measure-fail의 분류·추천은 ok와 같다")
  void measureScenariosKeepPipeline() {
    var ai = ai(FixtureScenario.OK);
    var ok = ai.classify(INPUT, ctx(null));
    for (var scenario :
        new FixtureScenario[] {FixtureScenario.MEASURE_REAL, FixtureScenario.MEASURE_FAIL}) {
      assertThat(ai.classify(INPUT, ctx(scenario))).isEqualTo(ok);
      assertThat(ai.recommend(REQUEST, ctx(scenario)).status())
          .isEqualTo(RecommendationStatus.GENERATED);
    }
  }
}
