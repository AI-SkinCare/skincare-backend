package com.aiskincare.backend.knowledge;

import com.aiskincare.backend.aiclient.AiClient;
import com.aiskincare.backend.aiclient.AiError;
import com.aiskincare.backend.aiclient.AiErrorMapper;
import com.aiskincare.backend.aiclient.AiModels.AiCallContext;
import com.aiskincare.backend.common.error.ApiException;
import com.aiskincare.backend.common.web.ApiEnvelope;
import com.aiskincare.backend.common.web.RequestIdFilter;
import com.aiskincare.backend.knowledge.Knowledge.Answer;
import com.aiskincare.backend.knowledge.Knowledge.Query;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 출처가 붙은 피부 자료 검색. 로그인한 사용자만(AuthInterceptor) 쓰고, AI 내부 토큰은 백엔드에만 있다. 검색어는 로그에 남기지 않는다. 화면이 기다리는 동기
 * 요청이므로 AI 오류는 분석 접수와 같은 규칙(503 E3001 등)으로 바꾼다.
 */
@RestController
public class KnowledgeController {
  private static final Logger log = LoggerFactory.getLogger(KnowledgeController.class);
  private final AiClient ai;

  public KnowledgeController(AiClient ai) {
    this.ai = ai;
  }

  @PostMapping("/knowledge/search")
  public ApiEnvelope<Answer> search(@Valid @RequestBody Query query, HttpServletRequest request) {
    try {
      return ApiEnvelope.ok(
          ai.searchKnowledge(query, new AiCallContext(RequestIdFilter.of(request), null)));
    } catch (AiError error) {
      var failure = AiErrorMapper.classify(error);
      log.atLevel(failure.logLevel())
          .addKeyValue("code", failure.code().name())
          .addKeyValue("ai", error.toLog())
          .log("ai_knowledge_failed");
      throw new ApiException(failure.code());
    }
  }
}
