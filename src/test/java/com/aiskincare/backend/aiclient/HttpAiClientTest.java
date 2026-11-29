package com.aiskincare.backend.aiclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.aiskincare.backend.aiclient.AiModels.AiCallContext;
import com.aiskincare.backend.aiclient.AiModels.ClassifyInput;
import com.aiskincare.backend.aiclient.AiModels.DiseaseRecommendRequest;
import com.aiskincare.backend.aiclient.AiModels.SkinMetricsInput;
import com.aiskincare.backend.common.error.ErrorCode;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import tools.jackson.databind.json.JsonMapper;

/** 오류 분류(TRD §12.2)를 실제 HTTP로 확인하는 로컬 가짜 AI 서버 */
class HttpAiClientTest {
  private record Reply(int status, String body, String contentType, long delayMs) {
    static Reply json(int status, String body) {
      return new Reply(status, body, "application/json", 0);
    }

    static Reply html(int status, String body) {
      return new Reply(status, body, "text/html", 0);
    }
  }

  private record Seen(String path, Headers headers, String body) {}

  @FunctionalInterface
  private interface Handler {
    Reply handle(String path, String body);
  }

  private final List<HttpServer> servers = new CopyOnWriteArrayList<>();
  private final List<Seen> seen = new CopyOnWriteArrayList<>();
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final DiseaseRecommendRequest REQUEST =
      new DiseaseRecommendRequest(
          Map.of("label", "아토피", "label_en", "atopic"),
          Map.of("gender", "female", "ageBand", "20s"));
  private static final AiCallContext CTX = new AiCallContext("req-123", null);

  @AfterEach
  void stop() {
    servers.forEach(s -> s.stop(0));
  }

  private String start(Handler handler) throws IOException {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          String body =
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1);
          seen.add(
              new Seen(exchange.getRequestURI().getPath(), exchange.getRequestHeaders(), body));
          Reply reply = handler.handle(exchange.getRequestURI().getPath(), body);
          try {
            if (reply.delayMs() > 0) Thread.sleep(reply.delayMs());
            byte[] out = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", reply.contentType());
            exchange.sendResponseHeaders(reply.status(), out.length);
            exchange.getResponseBody().write(out);
          } catch (InterruptedException | IOException e) {
            // 클라이언트가 먼저 끊은 경우
          } finally {
            exchange.close();
          }
        });
    server.start();
    servers.add(server);
    return "http://127.0.0.1:" + server.getAddress().getPort();
  }

  private static HttpAiClient client(String baseUrl, int timeoutMs) {
    return new HttpAiClient(
        new HttpAiClient.Options(baseUrl, "internal-test-token", timeoutMs, timeoutMs), JSON);
  }

  private static HttpAiClient client(String baseUrl) {
    return client(baseUrl, 2000);
  }

  private static String aiError(String code) {
    return "{\"success\":false,\"error\":{\"code\":\""
        + code
        + "\",\"message\":\"x\",\"detail\":null}}";
  }

  private static AiError caught(Executable call) {
    AiError error = catchThrowableOfType(AiError.class, () -> call.execute());
    assertThat(error).as("AiError가 나지 않았다").isNotNull();
    return error;
  }

  @Test
  @DisplayName("본문에 error.code가 있는 4xx/5xx → http (status, code)")
  void httpError() throws IOException {
    String url = start((path, body) -> Reply.json(401, aiError("E1001")));
    AiError error = caught(() -> client(url).recommend(REQUEST, CTX));
    assertThat(error.kind()).isEqualTo(AiError.Kind.HTTP);
    assertThat(error.status()).isEqualTo(401);
    assertThat(error.code()).isEqualTo("E1001");
  }

  @Test
  @DisplayName("error.code 없는 5xx(Cloudflare HTML 503) → connection — E3003으로 읽지 않는다")
  void cloudflareHtml() throws IOException {
    String url = start((path, body) -> Reply.html(503, "<html>cloudflare</html>"));
    AiError error = caught(() -> client(url).recommend(REQUEST, CTX));
    assertThat(error.kind()).isEqualTo(AiError.Kind.CONNECTION);
    assertThat(error.status()).isEqualTo(503);
  }

  @Test
  @DisplayName("응답 전 연결 실패 → connection")
  void connectionRefused() throws IOException {
    String url = start((path, body) -> Reply.json(200, "{}"));
    servers.forEach(s -> s.stop(0));
    servers.clear();
    assertThat(caught(() -> client(url).health()).kind()).isEqualTo(AiError.Kind.CONNECTION);
  }

  @Test
  @DisplayName("Cloudflare 524(AI가 125초 안에 응답 안 함) → timeout — 연결 실패처럼 재시도하지 않게")
  void cloudflare524() throws IOException {
    String url = start((path, body) -> Reply.html(524, "<html>A timeout occurred</html>"));
    AiError error = caught(() -> client(url).recommend(REQUEST, CTX));
    assertThat(error.kind()).isEqualTo(AiError.Kind.TIMEOUT);
    assertThat(error.status()).isEqualTo(524);
    assertThat(AiErrorMapper.recommendRetryable(error)).isFalse();
    assertThat(AiErrorMapper.recommend(error).code()).isEqualTo(ErrorCode.E3002);
  }

  @Test
  @DisplayName("우리 타임아웃 초과 → timeout")
  void ourTimeout() throws IOException {
    String url = start((path, body) -> new Reply(200, "{}", "application/json", 500));
    assertThat(caught(() -> client(url, 50).recommend(REQUEST, CTX)).kind())
        .isEqualTo(AiError.Kind.TIMEOUT);
  }

  @Test
  @DisplayName("2xx인데 JSON이 아님 → invalid_response")
  void notJson() throws IOException {
    String url = start((path, body) -> new Reply(200, "not json", "text/plain", 0));
    assertThat(caught(() -> client(url).recommend(REQUEST, CTX)).kind())
        .isEqualTo(AiError.Kind.INVALID_RESPONSE);
  }

  @Test
  @DisplayName("2xx인데 스키마 위반 → invalid_response")
  void schemaViolation() throws IOException {
    String url = start((path, body) -> Reply.json(200, "{\"recommendation_status\":1}"));
    assertThat(caught(() -> client(url).recommend(REQUEST, CTX)).kind())
        .isEqualTo(AiError.Kind.INVALID_RESPONSE);
  }

  @Test
  @DisplayName(
      "X-Internal-Token·X-Request-Id를 보낸다. /health에는 내부 토큰을 보내지 않는다. 추천은 /infer/disease-recommend에 disease·survey만 (metrics 없음)")
  void headers() throws IOException {
    String url =
        start(
            (path, body) ->
                path.equals("/health")
                    ? Reply.json(
                        200,
                        "{\"status\":\"ok\",\"rec_loaded\":true,\"skin_loaded\":true,\"rec_backend\":\"sllm\",\"skin_backend\":\"stub\",\"disease_loaded\":true,\"disease_backend\":\"densenet\"}")
                    : Reply.json(401, aiError("E1001")));
    assertThat(client(url).health().diseaseLoaded()).isTrue();
    caught(() -> client(url).recommend(REQUEST, CTX));
    assertThat(seen.get(0).headers().getFirst("X-Internal-Token")).isNull();
    assertThat(seen.get(1).path()).isEqualTo("/infer/disease-recommend");
    assertThat(seen.get(1).headers().getFirst("X-Internal-Token")).isEqualTo("internal-test-token");
    assertThat(seen.get(1).headers().getFirst("X-Request-Id")).isEqualTo("req-123");
    var sent =
        JSON.readTree(
            new String(
                seen.get(1).body().getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8));
    assertThat(sent.has("metrics")).isFalse();
    assertThat(sent.get("disease").get("label_en").asString()).isEqualTo("atopic");
    assertThat(sent.get("disease").get("label").asString()).isEqualTo("아토피");
    assertThat(sent.get("survey").get("gender").asString()).isEqualTo("female");
  }

  @Test
  @DisplayName("분류 요청은 /infer/disease에 multipart image 하나(시그니처 Content-Type), device_type 없음")
  void classifyMultipart() throws IOException {
    String url = start((path, body) -> Reply.json(422, aiError("E2002")));
    var input = new ClassifyInput(new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47}, "image/png");
    AiError error = caught(() -> client(url).classify(input, CTX));
    assertThat(error.kind()).isEqualTo(AiError.Kind.HTTP);
    assertThat(error.status()).isEqualTo(422);
    assertThat(error.code()).isEqualTo("E2002");
    String body = seen.get(0).body();
    assertThat(seen.get(0).path()).isEqualTo("/infer/disease");
    assertThat(body).contains("name=\"image\"; filename=\"image.png\"");
    assertThat(body).contains("Content-Type: image/png");
    assertThat(body).doesNotContain("device_type");
    caught(() -> client(url).classify(new ClassifyInput(new byte[4], "image/png", "side"), CTX));
    assertThat(seen.get(1).path()).isEqualTo("/infer/disease/side");
  }

  @Test
  @DisplayName(
      "(추가기획) 피부 측정: /infer/skin-metrics에 multipart image + device_type=smartphone, 토큰·요청 ID")
  void skinMetricsMultipart() throws IOException {
    String answer =
        """
        {"roi_detected":["full_face"],
         "metrics":{"full_face":{"moisture":0.3,"elasticity":0.5,"pigmentation":0.2,"pore":0.4}},
         "confidence":0.0,"calibration_applied":false,"is_stub":true,
         "model_version":"skin_reg_stub","inference_ms":3}
        """;
    String url = start((path, body) -> Reply.json(200, answer));
    var result =
        client(url)
            .skinMetrics(
                new SkinMetricsInput(
                    new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}, "image/jpeg"),
                CTX);
    assertThat(result.stub()).isTrue();
    assertThat(result.metrics().get("full_face")).containsEntry("pore", 0.4);
    Seen request = seen.get(0);
    assertThat(request.path()).isEqualTo("/infer/skin-metrics");
    assertThat(request.headers().getFirst("X-Internal-Token")).isEqualTo("internal-test-token");
    assertThat(request.headers().getFirst("X-Request-Id")).isEqualTo("req-123");
    assertThat(request.body()).contains("name=\"device_type\"").contains("smartphone");
    assertThat(request.body()).contains("name=\"image\"; filename=\"image.jpg\"");
    assertThat(request.body()).contains("Content-Type: image/jpeg");
    assertThat(request.body()).doesNotContain("include_explanation");
  }

  @Test
  @DisplayName("(추가기획) 피부 측정은 AI_SKIN_TIMEOUT_MS를 쓴다 — 넘으면 timeout")
  void skinMetricsTimeout() throws IOException {
    String url = start((path, body) -> new Reply(200, "{}", "application/json", 1000));
    var client =
        new HttpAiClient(
            new HttpAiClient.Options(url, "internal-test-token", 5000, 5000, 200), JSON);
    AiError error =
        caught(() -> client.skinMetrics(new SkinMetricsInput(new byte[4], "image/png"), CTX));
    assertThat(error.kind()).isEqualTo(AiError.Kind.TIMEOUT);
  }

  @Test
  @DisplayName("(개정) 지식 검색: POST /knowledge/search에 토큰·요청 ID·JSON 본문, 응답은 검증 후 https 출처만")
  void knowledgeSearch() throws IOException {
    String answer =
        """
        {"kind":"guide","asOf":"2026-11-24","origin":"retrieved","answer":"요약","answerSourceId":"A",
         "sources":[
           {"id":"A","title":"t","text":"x","publisher":"p","url":"https://example.org/a","date":"2024"},
           {"id":"B","title":"t","text":"x","publisher":"p","url":"http://example.org/b","date":"2024"}]}
        """;
    String url = start((path, body) -> Reply.json(200, answer));
    var result =
        client(url)
            .searchKnowledge(
                new com.aiskincare.backend.knowledge.Knowledge.Query("보습제", null), CTX);
    assertThat(result.kind()).isEqualTo("guide");
    assertThat(result.answerSourceId()).isEqualTo("A");
    assertThat(result.sources()).extracting("id").containsExactly("A");
    Seen request = seen.get(0);
    assertThat(request.path()).isEqualTo("/knowledge/search");
    assertThat(request.headers().getFirst("X-Internal-Token")).isEqualTo("internal-test-token");
    assertThat(request.headers().getFirst("X-Request-Id")).isEqualTo("req-123");
    assertThat(
            new String(
                request.body().getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8))
        .contains("\"query\":\"보습제\"")
        .contains("\"kind\":\"guide\"");
  }

  @Test
  @DisplayName("(개정) 지식 검색은 분류용(짧은) 타임아웃을 쓴다 — 추천용 130초를 기다리지 않는다")
  void knowledgeSearchUsesClassifyTimeout() throws IOException {
    String url = start((path, body) -> new Reply(200, "{}", "application/json", 1000));
    var client =
        new HttpAiClient(new HttpAiClient.Options(url, "internal-test-token", 200, 5000), JSON);
    AiError error =
        caught(
            () ->
                client.searchKnowledge(
                    new com.aiskincare.backend.knowledge.Knowledge.Query("보습제", "guide"), CTX));
    assertThat(error.kind()).isEqualTo(AiError.Kind.TIMEOUT);
  }

  @Test
  @DisplayName("분류기 비활성(503 E3001)은 http로 읽는다 — Cloudflare HTML 503과 구분")
  void classifierDisabled() throws IOException {
    String url = start((path, body) -> Reply.json(503, aiError("E3001")));
    AiError error =
        caught(() -> client(url).classify(new ClassifyInput(new byte[4], "image/png"), CTX));
    assertThat(error.kind()).isEqualTo(AiError.Kind.HTTP);
    assertThat(AiErrorMapper.classify(error).code()).isEqualTo(ErrorCode.E3001);
  }

  @Test
  @DisplayName("AiError 메시지·toLog에 AI 응답 본문이 들어가지 않는다")
  void noBodyInError() throws IOException {
    String url =
        start(
            (path, body) ->
                Reply.json(
                    422,
                    "{\"success\":false,\"error\":{\"code\":\"E2002\",\"message\":\"사진이 어두워요\"}}"));
    AiError error = caught(() -> client(url).recommend(REQUEST, CTX));
    assertThat(error.getMessage()).isEqualTo("AI http 422 E2002");
    assertThat(error.toLog().toString()).doesNotContain("어두워요");
  }
}
