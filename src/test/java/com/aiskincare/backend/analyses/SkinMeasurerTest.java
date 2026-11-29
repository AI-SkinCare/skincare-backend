package com.aiskincare.backend.analyses;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiskincare.backend.aiclient.AiClient;
import com.aiskincare.backend.aiclient.AiError;
import com.aiskincare.backend.aiclient.AiModels.AiCallContext;
import com.aiskincare.backend.aiclient.AiModels.AiHealth;
import com.aiskincare.backend.aiclient.AiModels.ClassifyInput;
import com.aiskincare.backend.aiclient.AiModels.DiseaseRecommendRequest;
import com.aiskincare.backend.aiclient.AiModels.DiseaseRecommendResult;
import com.aiskincare.backend.aiclient.AiModels.DiseaseResult;
import com.aiskincare.backend.aiclient.AiModels.SkinMetricsInput;
import com.aiskincare.backend.aiclient.AiModels.SkinMetricsResult;
import com.aiskincare.backend.common.enums.MeasurementStatus;
import com.aiskincare.backend.common.enums.MeasurementUnavailableReason;
import com.aiskincare.backend.knowledge.Knowledge;
import com.aiskincare.backend.support.TestImages;
import com.aiskincare.backend.support.TestProps;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

/** 접수 중 피부 측정 — 재시도·실패 격리 (추가기획 1.5) */
class SkinMeasurerTest {
  private static final AiCallContext CTX = new AiCallContext("r", null);
  private static final SkinMetricsResult STUB =
      new SkinMetricsResult(
          Map.of(
              "full_face",
              Map.of("moisture", 0.702, "elasticity", 0.488, "pigmentation", 0.427, "pore", 0.661)),
          0.0,
          false,
          true,
          "skin_reg_stub",
          0);

  /** skinMetrics만 쓰는 가짜 AI. 응답·오류를 차례로 돌려준다 */
  private static final class FakeAi implements AiClient {
    final Deque<Object> replies = new ArrayDeque<>();
    final AtomicInteger calls = new AtomicInteger();

    FakeAi(Object... replies) {
      this.replies.addAll(List.of(replies));
    }

    @Override
    public SkinMetricsResult skinMetrics(SkinMetricsInput input, AiCallContext ctx) {
      calls.incrementAndGet();
      Object next = replies.poll();
      if (next instanceof AiError error) throw error;
      if (next instanceof RuntimeException e) throw e;
      return (SkinMetricsResult) next;
    }

    @Override
    public AiHealth health() {
      throw new UnsupportedOperationException();
    }

    @Override
    public Object modelInfo() {
      throw new UnsupportedOperationException();
    }

    @Override
    public Knowledge.Answer searchKnowledge(Knowledge.Query query, AiCallContext ctx) {
      throw new UnsupportedOperationException();
    }

    @Override
    public DiseaseResult classify(ClassifyInput input, AiCallContext ctx) {
      throw new UnsupportedOperationException();
    }

    @Override
    public DiseaseRecommendResult recommend(DiseaseRecommendRequest request, AiCallContext ctx) {
      throw new UnsupportedOperationException();
    }
  }

  private SkinMeasurer measurer;

  @AfterEach
  void close() {
    if (measurer != null) measurer.close();
  }

  private SkinMeasurement run(FakeAi ai, String captureView) {
    measurer = new SkinMeasurer(ai, TestProps.defaults());
    String survey =
        captureView == null
            ? "{\"gender\":\"female\",\"ageBand\":\"20s\"}"
            : "{\"gender\":\"female\",\"ageBand\":\"20s\",\"captureView\":\"" + captureView + "\"}";
    var submission =
        Submission.validate(
            new MockMultipartFile("image", "face.png", "image/png", TestImages.png(1080, 1440)),
            survey);
    var pending = measurer.start(submission, CTX);
    // 분류가 끝나 버퍼를 놓아도 측정은 계속된다
    submission.releaseImage();
    return pending.await();
  }

  @Test
  @DisplayName("성공: measured, 데모 여부·overall_score를 저장 형태로")
  void measured() {
    var ai = new FakeAi(STUB);
    SkinMeasurement m = run(ai, "front");
    assertThat(m.status()).isEqualTo(MeasurementStatus.MEASURED);
    assertThat(m.demo()).isTrue();
    assertThat(m.overallScore()).isEqualTo(53);
    assertThat(m.unavailableReason()).isNull();
    assertThat(ai.calls).hasValue(1);
  }

  @Test
  @DisplayName("연결 오류만 즉시 1회 재시도 → 두 번째 성공이면 measured")
  void retryConnectionOnce() {
    var ai = new FakeAi(AiError.of(AiError.Kind.CONNECTION), STUB);
    assertThat(run(ai, null).status()).isEqualTo(MeasurementStatus.MEASURED);
    assertThat(ai.calls).hasValue(2);

    var down = new FakeAi(AiError.of(AiError.Kind.CONNECTION), AiError.of(AiError.Kind.CONNECTION));
    SkinMeasurement failed = run(down, null);
    assertThat(failed.status()).isEqualTo(MeasurementStatus.UNAVAILABLE);
    assertThat(failed.unavailableReason()).isEqualTo(MeasurementUnavailableReason.AI_ERROR);
    assertThat(down.calls).hasValue(2);
  }

  @Test
  @DisplayName("시간 초과 → timeout, 형식 위반 → invalid_response, http 오류 → ai_error (재시도 없음)")
  void failureReasons() {
    var timeout = new FakeAi(AiError.of(AiError.Kind.TIMEOUT));
    assertThat(run(timeout, null).unavailableReason())
        .isEqualTo(MeasurementUnavailableReason.TIMEOUT);
    assertThat(timeout.calls).hasValue(1);

    var invalid = new FakeAi(AiError.invalid(List.of(new AiError.Issue("metrics", "not_object"))));
    assertThat(run(invalid, null).unavailableReason())
        .isEqualTo(MeasurementUnavailableReason.INVALID_RESPONSE);

    var http = new FakeAi(AiError.http(503, "E3001", "x"));
    assertThat(run(http, null).unavailableReason())
        .isEqualTo(MeasurementUnavailableReason.AI_ERROR);
    assertThat(http.calls).hasValue(1);
  }

  @Test
  @DisplayName("예상 못한 예외도 측정만 실패로 — 분석을 막지 않는다")
  void unexpectedException() {
    var ai = new FakeAi(new IllegalStateException("bug"));
    SkinMeasurement m = run(ai, null);
    assertThat(m.status()).isEqualTo(MeasurementStatus.UNAVAILABLE);
    assertThat(m.unavailableReason()).isEqualTo(MeasurementUnavailableReason.AI_ERROR);
  }

  @Test
  @DisplayName("측면 사진은 AI를 부르지 않고 not_supported / side_capture")
  void sideCapture() {
    var ai = new FakeAi(STUB);
    SkinMeasurement m = run(ai, "side");
    assertThat(m.status()).isEqualTo(MeasurementStatus.NOT_SUPPORTED);
    assertThat(m.unavailableReason()).isEqualTo(MeasurementUnavailableReason.SIDE_CAPTURE);
    assertThat(ai.calls).hasValue(0);
  }
}
