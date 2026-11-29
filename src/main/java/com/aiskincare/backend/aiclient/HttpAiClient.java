package com.aiskincare.backend.aiclient;

import com.aiskincare.backend.aiclient.AiModels.AiCallContext;
import com.aiskincare.backend.aiclient.AiModels.AiHealth;
import com.aiskincare.backend.aiclient.AiModels.ClassifyInput;
import com.aiskincare.backend.aiclient.AiModels.DiseaseRecommendRequest;
import com.aiskincare.backend.aiclient.AiModels.DiseaseRecommendResult;
import com.aiskincare.backend.aiclient.AiModels.DiseaseResult;
import com.aiskincare.backend.aiclient.AiModels.SkinMetricsInput;
import com.aiskincare.backend.aiclient.AiModels.SkinMetricsResult;
import com.aiskincare.backend.config.Constants;
import com.aiskincare.backend.knowledge.Knowledge;
import java.net.SocketTimeoutException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** AI 서버 HTTP 클라이언트 (TRD §12.2). 재시도는 하지 않는다 — 재시도 정책은 호출하는 쪽(분류 경로·워커)이 §12.5로 정한다. */
public class HttpAiClient implements AiClient {
  /** Cloudflare Error 524 — 원 서버가 연결은 받았지만 125초 안에 응답하지 않음 */
  private static final int CLOUDFLARE_ORIGIN_TIMEOUT = 524;

  public record Options(
      String baseUrl,
      String internalToken,
      int classifyTimeoutMs,
      int recTimeoutMs,
      int skinTimeoutMs) {
    /** 측정 타임아웃을 따로 두지 않으면 분류와 같다 */
    public Options(String baseUrl, String internalToken, int classifyTimeoutMs, int recTimeoutMs) {
      this(baseUrl, internalToken, classifyTimeoutMs, recTimeoutMs, classifyTimeoutMs);
    }
  }

  private record Raw(int status, byte[] body) {}

  private final Options options;
  private final JsonMapper json;
  private final RestClient healthClient;
  private final RestClient classifyClient;
  private final RestClient recClient;
  private final RestClient skinClient;

  public HttpAiClient(Options options, JsonMapper json) {
    this.options = options;
    this.json = json;
    this.healthClient = client(Constants.AI_HEALTH_TIMEOUT);
    this.classifyClient = client(Duration.ofMillis(options.classifyTimeoutMs()));
    this.recClient = client(Duration.ofMillis(options.recTimeoutMs()));
    this.skinClient = client(Duration.ofMillis(options.skinTimeoutMs()));
  }

  private RestClient client(Duration timeout) {
    HttpClient http =
        HttpClient.newBuilder()
            .connectTimeout(Constants.AI_HEALTH_TIMEOUT)
            .version(HttpClient.Version.HTTP_1_1)
            .build();
    JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
    factory.setReadTimeout(timeout);
    return RestClient.builder().requestFactory(factory).baseUrl(options.baseUrl()).build();
  }

  @Override
  public AiHealth health() {
    // /health는 내부 토큰 없이
    return AiResponseParser.health(send(healthClient, HttpMethod.GET, "/health", null, null, null));
  }

  @Override
  public Object modelInfo() {
    return send(healthClient, HttpMethod.GET, "/model-info", authHeaders(null), null, null);
  }

  /** 앱 화면이 기다리는 동기 요청이라 추천용(130초)이 아니라 분류용 타임아웃을 쓴다. AI는 SQLite 검색 + 최대 12초 문단 선택이다. */
  @Override
  public Knowledge.Answer searchKnowledge(Knowledge.Query query, AiCallContext ctx) {
    var body =
        send(
            classifyClient,
            HttpMethod.POST,
            "/knowledge/search",
            authHeaders(ctx.requestId()),
            json.writeValueAsString(query),
            MediaType.APPLICATION_JSON);
    return AiResponseParser.knowledge(body);
  }

  /** multipart image와 선택형 설명 요청 (TRD §12.3, gradcam-contract). Content-Type은 시그니처로 판별한 값 */
  @Override
  public DiseaseResult classify(ClassifyInput input, AiCallContext ctx) {
    MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
    parts.add("include_explanation", "true");
    parts.add("image", imagePart(input.image(), input.mimeType()));
    JsonNode body =
        send(
            classifyClient,
            HttpMethod.POST,
            "side".equals(input.captureView()) ? "/infer/disease/side" : "/infer/disease",
            authHeaders(ctx.requestId()),
            parts,
            MediaType.MULTIPART_FORM_DATA);
    return AiResponseParser.disease(body);
  }

  /** multipart image + device_type(앱은 스마트폰만 지원 — 고정값). 응답은 검증만 하고 점수 계산은 analyses가 한다 */
  @Override
  public SkinMetricsResult skinMetrics(SkinMetricsInput input, AiCallContext ctx) {
    MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
    parts.add("device_type", "smartphone");
    parts.add("image", imagePart(input.image(), input.mimeType()));
    JsonNode body =
        send(
            skinClient,
            HttpMethod.POST,
            "/infer/skin-metrics",
            authHeaders(ctx.requestId()),
            parts,
            MediaType.MULTIPART_FORM_DATA);
    return AiResponseParser.skinMetrics(body);
  }

  @Override
  public DiseaseRecommendResult recommend(DiseaseRecommendRequest request, AiCallContext ctx) {
    String payload = json.writeValueAsString(request);
    JsonNode body =
        send(
            recClient,
            HttpMethod.POST,
            "/infer/disease-recommend",
            authHeaders(ctx.requestId()),
            payload,
            MediaType.APPLICATION_JSON);
    return AiResponseParser.diseaseRecommend(body);
  }

  /** 파일 이름·Content-Type은 시그니처로 판별한 형식을 따른다 */
  private static HttpEntity<ByteArrayResource> imagePart(byte[] image, String mimeType) {
    String filename = "image/png".equals(mimeType) ? "image.png" : "image.jpg";
    HttpHeaders fileHeaders = new HttpHeaders();
    fileHeaders.setContentType(MediaType.parseMediaType(mimeType));
    fileHeaders.setContentDispositionFormData("image", filename);
    return new HttpEntity<>(
        new ByteArrayResource(image) {
          @Override
          public String getFilename() {
            return filename;
          }
        },
        fileHeaders);
  }

  private Consumer<HttpHeaders> authHeaders(String requestId) {
    return headers -> {
      headers.set("X-Internal-Token", options.internalToken());
      if (requestId != null) headers.set("X-Request-Id", requestId);
    };
  }

  private JsonNode send(
      RestClient client,
      HttpMethod method,
      String path,
      Consumer<HttpHeaders> headers,
      Object body,
      MediaType contentType) {
    Raw raw;
    try {
      var spec = client.method(method).uri(path).accept(MediaType.APPLICATION_JSON);
      if (headers != null) spec = spec.headers(headers);
      if (body != null) spec = spec.contentType(contentType).body(body);
      raw =
          spec.exchange(
              (req, res) -> new Raw(res.getStatusCode().value(), res.getBody().readAllBytes()));
    } catch (RuntimeException e) {
      throw classify(e);
    }

    JsonNode parsed = parseJson(raw.body());
    int status = raw.status();
    if (status >= 400) {
      JsonNode error = parsed == null ? null : parsed.get("error");
      JsonNode code = error == null ? null : error.get("code");
      if (code != null && code.isString() && !code.stringValue().isEmpty()) {
        JsonNode message = error.get("message");
        throw AiError.http(
            status,
            code.stringValue(),
            message != null && message.isString() ? message.stringValue() : null);
      }
      // Cloudflare 524: AI는 GPU 생성을 계속하므로 504와 같이 재시도하면 안 된다 → timeout [구현 결정]
      if (status == CLOUDFLARE_ORIGIN_TIMEOUT) {
        throw new AiError(AiError.Kind.TIMEOUT, status, null, null, null);
      }
      // 본문에 error.code가 없는 5xx = Cloudflare HTML(502/521/522/523/530 등) → 연결 실패로 본다.
      // Cloudflare의 503을 AI의 503 E3003으로 읽으면 "요청이 많아요"가 잘못 뜬다.
      if (status >= 500) throw new AiError(AiError.Kind.CONNECTION, status, null, null, null);
      throw new AiError(AiError.Kind.HTTP, status, null, null, null);
    }
    if (parsed == null) {
      throw AiError.invalid(List.of(new AiError.Issue("$", "invalid_json")));
    }
    return parsed;
  }

  private JsonNode parseJson(byte[] body) {
    if (body == null || body.length == 0) return null;
    try {
      return json.readTree(body);
    } catch (JacksonException e) {
      return null;
    }
  }

  /** 응답 전 실패: 우리 타임아웃이면 timeout, 그 밖(연결 거부·DNS·TLS·연결 시간 초과)은 connection */
  private static AiError classify(RuntimeException e) {
    for (Throwable cause = e; cause != null; cause = cause.getCause()) {
      if (cause instanceof HttpConnectTimeoutException) break;
      if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException) {
        return AiError.of(AiError.Kind.TIMEOUT);
      }
    }
    return AiError.of(AiError.Kind.CONNECTION);
  }
}
