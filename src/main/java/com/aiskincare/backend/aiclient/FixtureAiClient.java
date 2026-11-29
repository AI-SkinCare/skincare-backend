package com.aiskincare.backend.aiclient;

import com.aiskincare.backend.aiclient.AiModels.AiCallContext;
import com.aiskincare.backend.aiclient.AiModels.AiHealth;
import com.aiskincare.backend.aiclient.AiModels.ClassifyInput;
import com.aiskincare.backend.aiclient.AiModels.DiseaseRecommendRequest;
import com.aiskincare.backend.aiclient.AiModels.DiseaseRecommendResult;
import com.aiskincare.backend.aiclient.AiModels.DiseaseResult;
import com.aiskincare.backend.aiclient.AiModels.SkinMetricsInput;
import com.aiskincare.backend.aiclient.AiModels.SkinMetricsResult;
import com.aiskincare.backend.common.enums.FixtureScenario;
import com.aiskincare.backend.common.util.Sleeper;
import com.aiskincare.backend.knowledge.Knowledge;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AI 서버가 꺼져 있어도 개발·테스트할 수 있게 하는 클라이언트 (TRD §12.7). 응답은 skincare-ai의 기록({@code
 * fixtures/ai/disease-pipeline/})이고 HttpAiClient와 같은 검증·변환 코드를 거친다 (계약 테스트 겸용). 분류 응답은 각 기록의 {@code
 * disease} 객체다. quality-rejected만 실제 생성 기록이 아니라 skincare-ai가 보류 화면 구현용으로 둔 합성 계약 예시다.
 *
 * <pre>
 * | 시나리오          | 분류                         | 추천                              | health |
 * | ok               | generated의 disease          | generated, 1초 지연                | ok     |
 * | uncertain        | uncertain의 disease          | uncertain (보류, 지연 없음)         | ok     |
 * | no-concern       | no_concern의 disease         | no_concern (보류, 지연 없음)        | ok     |
 * | quality-rejected | quality_rejected 예시의 disease | quality_rejected (보류, 1초 지연) | ok     |
 * | no-face     | 422 E2001 (AI에는 아직 없음) | —                          | ok     |
 * | rec-timeout | 정상                      | 504 E3002 즉시               | ok     |
 * | rec-slow    | 정상                      | 60초 지연 후 generated        | ok     |
 * | ai-down     | connection               | connection                  | 실패    |
 * | measure-real | ok와 같음               | ok와 같음                    | ok     |
 * | measure-fail | ok와 같음               | ok와 같음                    | ok     |
 * </pre>
 *
 * <p>피부 측정({@code fixtures/ai/skin-metrics/})은 기본이 stub 형태(데모 값, {@code full_face}만)이고,
 * measure-real은 회귀 모델 형태의 합성 예시(9개 부위), measure-fail은 AI 오류, ai-down은 connection이다.
 *
 * <p>health는 측면 모델(side_dino_loaded)도 있다고 보고하고, 측면 사진({@code captureView=side})도 위 표대로 분류한다 —
 * fixture로 측면 촬영 흐름을 확인할 수 있게 한다. 지식 검색은 {@code
 * fixtures/ai/knowledge/<kind>.response.json}(skincare-ai 검색 DB로 실제 실행한 기록)을 kind별로 돌려주고, ai-down이면
 * connection 오류다.
 */
public class FixtureAiClient implements AiClient {
  public static final Duration REC_DELAY = Duration.ofSeconds(1);
  public static final Duration REC_SLOW_DELAY = Duration.ofSeconds(60);
  private static final int RECORDED_LIMIT = 50;

  private final FixtureScenario defaultScenario;
  private final Sleeper sleeper;
  private final JsonMapper json;
  private final byte[] generatedBody;
  private final byte[] uncertainBody;
  private final byte[] noConcernBody;
  private final byte[] qualityRejectedBody;
  private final Map<String, byte[]> knowledgeBodies;
  private final byte[] skinStubBody;
  private final byte[] skinRealBody;

  /** 받은 추천 요청 (저장한 분류·설문 라벨이 그대로 가는지 확인용). 최근 것만 보관 */
  private final List<DiseaseRecommendRequest> recommendRequests = new ArrayList<>();

  public FixtureAiClient(FixtureScenario defaultScenario, Sleeper sleeper, JsonMapper json) {
    this.defaultScenario = defaultScenario;
    this.sleeper = sleeper;
    this.json = json;
    this.generatedBody = read("fixtures/ai/disease-pipeline/generated.response.json");
    this.uncertainBody = read("fixtures/ai/disease-pipeline/uncertain.response.json");
    this.noConcernBody = read("fixtures/ai/disease-pipeline/no_concern.response.json");
    this.qualityRejectedBody =
        read("fixtures/ai/disease-pipeline/quality_rejected.response.example.json");
    this.knowledgeBodies =
        Map.of(
            "guide", read("fixtures/ai/knowledge/guide.response.json"),
            "research", read("fixtures/ai/knowledge/research.response.json"),
            "label", read("fixtures/ai/knowledge/label.response.json"));
    this.skinStubBody = read("fixtures/ai/skin-metrics/stub.response.json");
    this.skinRealBody = read("fixtures/ai/skin-metrics/real.response.example.json");
  }

  private static byte[] read(String path) {
    try (var in = new ClassPathResource(path).getInputStream()) {
      return in.readAllBytes();
    } catch (IOException e) {
      throw new UncheckedIOException("fixture를 읽지 못했습니다: " + path, e);
    }
  }

  public synchronized List<DiseaseRecommendRequest> recommendRequests() {
    return List.copyOf(recommendRequests);
  }

  public synchronized void clearRecordedRequests() {
    recommendRequests.clear();
  }

  /** health는 env 시나리오만 따른다 */
  @Override
  public AiHealth health() {
    if (defaultScenario == FixtureScenario.AI_DOWN) throw AiError.of(AiError.Kind.CONNECTION);
    return new AiHealth("ok", true, true);
  }

  /** 검색어와 무관하게 kind별 기록을 돌려준다. HttpAiClient와 같은 검증을 거친다 */
  @Override
  public Knowledge.Answer searchKnowledge(Knowledge.Query query, AiCallContext ctx) {
    if (scenario(ctx) == FixtureScenario.AI_DOWN) throw AiError.of(AiError.Kind.CONNECTION);
    return AiResponseParser.knowledge(
        json.readTree(knowledgeBodies.getOrDefault(query.kind(), knowledgeBodies.get("guide"))));
  }

  @Override
  public Object modelInfo() {
    if (defaultScenario == FixtureScenario.AI_DOWN) throw AiError.of(AiError.Kind.CONNECTION);
    return Map.of("mode", "fixture");
  }

  @Override
  public DiseaseResult classify(ClassifyInput input, AiCallContext ctx) {
    return switch (scenario(ctx)) {
      case NO_FACE -> throw AiError.http(422, "E2001", "얼굴을 찾지 못했어요. 정면에서 다시 찍어 주세요.");
      case AI_DOWN -> throw AiError.of(AiError.Kind.CONNECTION);
      case UNCERTAIN -> AiResponseParser.disease(diseaseOf(uncertainBody));
      case NO_CONCERN -> AiResponseParser.disease(diseaseOf(noConcernBody));
      case QUALITY_REJECTED -> AiResponseParser.disease(diseaseOf(qualityRejectedBody));
      default -> AiResponseParser.disease(diseaseOf(generatedBody));
    };
  }

  @Override
  public SkinMetricsResult skinMetrics(SkinMetricsInput input, AiCallContext ctx) {
    byte[] body =
        switch (scenario(ctx)) {
          case AI_DOWN -> throw AiError.of(AiError.Kind.CONNECTION);
          case MEASURE_FAIL -> throw AiError.http(503, "E3001", "피부 측정 모델을 쓸 수 없어요.");
          case MEASURE_REAL -> skinRealBody;
          default -> skinStubBody;
        };
    return AiResponseParser.skinMetrics(json.readTree(body));
  }

  @Override
  public DiseaseRecommendResult recommend(DiseaseRecommendRequest request, AiCallContext ctx) {
    synchronized (this) {
      recommendRequests.add(request);
      if (recommendRequests.size() > RECORDED_LIMIT) recommendRequests.remove(0);
    }
    byte[] body =
        switch (scenario(ctx)) {
          case REC_TIMEOUT -> throw AiError.http(504, "E3002", "추천을 만들지 못했어요. 다시 시도해 주세요.");
          case AI_DOWN -> throw AiError.of(AiError.Kind.CONNECTION);
          // 보류는 AI가 GPU 생성 없이 바로 응답한다
          case UNCERTAIN -> uncertainBody;
          case NO_CONCERN -> noConcernBody;
          // 품질 보류는 생성 후 검사에서도 나오므로 generated처럼 지연을 둔다
          case QUALITY_REJECTED -> {
            sleep(REC_DELAY);
            yield qualityRejectedBody;
          }
          case REC_SLOW -> {
            sleep(REC_SLOW_DELAY);
            yield generatedBody;
          }
          default -> {
            sleep(REC_DELAY);
            yield generatedBody;
          }
        };
    return AiResponseParser.diseaseRecommend(json.readTree(body));
  }

  private JsonNode diseaseOf(byte[] body) {
    return json.readTree(body).get("disease");
  }

  private FixtureScenario scenario(AiCallContext ctx) {
    return ctx.scenario() != null ? ctx.scenario() : defaultScenario;
  }

  private void sleep(Duration duration) {
    try {
      sleeper.sleep(duration);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw AiError.of(AiError.Kind.CONNECTION);
    }
  }
}
