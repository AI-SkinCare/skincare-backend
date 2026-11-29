package com.aiskincare.backend.analyses;

import com.aiskincare.backend.aiclient.AiClient;
import com.aiskincare.backend.aiclient.AiError;
import com.aiskincare.backend.aiclient.AiErrorMapper;
import com.aiskincare.backend.aiclient.AiModels.AiCallContext;
import com.aiskincare.backend.aiclient.AiModels.SkinMetricsInput;
import com.aiskincare.backend.common.enums.MeasurementUnavailableReason;
import com.aiskincare.backend.config.AppProperties;
import com.aiskincare.backend.config.Constants;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * 접수 중 피부 상태 측정 (추가기획 1.5). 분류와 병렬로 부르고, 실패는 {@link SkinMeasurement#unavailable}로 바꿔 분석을 막지 않는다. 측면
 * 사진은 부르지 않는다. 측정값은 로그에 남기지 않는다.
 */
@Component
public class SkinMeasurer {
  private static final Logger log = LoggerFactory.getLogger(SkinMeasurer.class);

  private final AiClient ai;
  private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

  /** 연결 재시도 1회까지 기다리는 상한 — HTTP 클라이언트 타임아웃이 먼저 끊으므로 안전망이다 */
  private final Duration waitLimit;

  public SkinMeasurer(AiClient ai, AppProperties props) {
    this.ai = ai;
    Duration attempt =
        Duration.ofMillis(props.ai().skinTimeoutMs()).plus(Constants.AI_HEALTH_TIMEOUT);
    this.waitLimit = attempt.multipliedBy(2).plusSeconds(1);
  }

  /** 측정 결과를 기다리는 핸들 */
  public interface Pending {
    /** 결과를 기다린다. 어떤 경우에도 예외를 던지지 않는다 */
    SkinMeasurement await();

    /** 분류가 실패해 결과가 필요 없을 때 */
    void cancel();
  }

  private record Done(SkinMeasurement value) implements Pending {
    @Override
    public SkinMeasurement await() {
      return value;
    }

    @Override
    public void cancel() {}
  }

  /** 이미지 참조를 지금 잡아 둔다 — 호출한 쪽은 분류 직후 버퍼를 놓아도 된다 */
  public Pending start(Submission submission, AiCallContext ctx) {
    if ("side".equals(submission.survey().captureView())) {
      return new Done(SkinMeasurement.notSupported());
    }
    var input = new SkinMetricsInput(submission.image(), submission.mimeType());
    Map<String, String> mdc = MDC.getCopyOfContextMap();
    Future<SkinMeasurement> future =
        executor.submit(
            () -> {
              if (mdc != null) MDC.setContextMap(mdc);
              try {
                return measure(input, ctx);
              } finally {
                MDC.clear();
              }
            });
    return new Pending() {
      @Override
      public SkinMeasurement await() {
        return awaitResult(future);
      }

      @Override
      public void cancel() {
        future.cancel(true);
      }
    };
  }

  /** 연결 오류만 즉시 1회 재시도 (분류와 같음) */
  SkinMeasurement measure(SkinMetricsInput input, AiCallContext ctx) {
    for (int attempt = 1; ; attempt++) {
      try {
        return SkinMeasurement.measured(ai.skinMetrics(input, ctx));
      } catch (AiError error) {
        // 분류 실패로 취소됐으면 다시 부르지도, 남기지도 않는다
        if (Thread.currentThread().isInterrupted()) {
          return SkinMeasurement.unavailable(MeasurementUnavailableReason.AI_ERROR);
        }
        if (attempt == 1 && error.kind() == AiError.Kind.CONNECTION) continue;
        var failure = AiErrorMapper.skinMetrics(error);
        log.atLevel(failure.logLevel())
            .addKeyValue("reason", failure.reason().code())
            .addKeyValue("ai", error.toLog())
            .log("ai_skin_metrics_failed");
        return SkinMeasurement.unavailable(failure.reason());
      }
    }
  }

  private SkinMeasurement awaitResult(Future<SkinMeasurement> future) {
    try {
      return future.get(waitLimit.toMillis(), TimeUnit.MILLISECONDS);
    } catch (TimeoutException e) {
      future.cancel(true);
      log.atWarn().addKeyValue("reason", "timeout").log("ai_skin_metrics_failed");
      return SkinMeasurement.unavailable(MeasurementUnavailableReason.TIMEOUT);
    } catch (ExecutionException e) {
      // 검증·변환 코드의 버그 — 측정만 실패로 두고 분석은 계속한다
      log.atError()
          .addKeyValue("error", e.getCause().getClass().getSimpleName())
          .log("ai_skin_metrics_crashed");
      return SkinMeasurement.unavailable(MeasurementUnavailableReason.AI_ERROR);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      future.cancel(true);
      return SkinMeasurement.unavailable(MeasurementUnavailableReason.AI_ERROR);
    }
  }

  @PreDestroy
  void close() {
    executor.shutdownNow();
  }
}
