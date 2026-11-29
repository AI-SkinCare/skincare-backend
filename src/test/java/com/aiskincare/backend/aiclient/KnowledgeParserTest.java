package com.aiskincare.backend.aiclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.aiskincare.backend.knowledge.Knowledge;
import java.io.IOException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** POST /knowledge/search 응답 검증 (AiResponseParser.knowledge) */
class KnowledgeParserTest {
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private static JsonNode body(String sources, String answerSourceId, String origin) {
    return JSON.readTree(
        """
        {"kind":"guide","asOf":"2026-11-24","origin":"%s","answer":"요약",
         "answerSourceId":%s,"sources":[%s]}
        """
            .formatted(origin, answerSourceId, sources));
  }

  private static String source(String id, String url) {
    return """
        {"id":"%s","title":"t","text":"x","publisher":"p","url":"%s","date":"2024"}
        """
        .formatted(id, url);
  }

  private static AiError invalid(JsonNode body) {
    AiError error = catchThrowableOfType(AiError.class, () -> AiResponseParser.knowledge(body));
    assertThat(error).as("AiError가 나지 않았다").isNotNull();
    assertThat(error.kind()).isEqualTo(AiError.Kind.INVALID_RESPONSE);
    return error;
  }

  @Test
  @DisplayName("(개정) fixture 기록 3종이 검증을 통과하고 출처가 남는다")
  void fixtures() throws IOException {
    for (String kind : new String[] {"guide", "research", "label"}) {
      try (var in =
          new ClassPathResource("fixtures/ai/knowledge/" + kind + ".response.json")
              .getInputStream()) {
        Knowledge.Answer answer = AiResponseParser.knowledge(JSON.readTree(in));
        assertThat(answer.kind()).isEqualTo(kind);
        assertThat(answer.origin()).isEqualTo("retrieved");
        assertThat(answer.sources()).isNotEmpty();
        assertThat(answer.sources()).allSatisfy(s -> assertThat(s.url()).startsWith("https://"));
      }
    }
  }

  @Test
  @DisplayName("(개정) https가 아닌 출처(http·javascript·사용자 정보 포함)는 목록에서 뺀다")
  void dropsUnsafeSources() {
    Knowledge.Answer answer =
        AiResponseParser.knowledge(
            body(
                String.join(
                    ",",
                    source("A", "https://example.org/a"),
                    source("B", "http://example.org/b"),
                    source("C", "javascript:alert(1)"),
                    source("D", "https://user@example.org/d")),
                "\"A\"",
                "model_selected"));
    assertThat(answer.sources()).extracting("id").containsExactly("A");
    assertThat(answer.answerSourceId()).isEqualTo("A");
  }

  @Test
  @DisplayName("(개정) 답변 출처(answerSourceId)가 남은 출처에 없으면 응답 위반")
  void answerSourceMustExist() {
    invalid(body(source("B", "http://example.org/b"), "\"B\"", "retrieved"));
    invalid(body(source("A", "https://example.org/a"), "\"Z\"", "retrieved"));
  }

  @Test
  @DisplayName("(개정) 답변 출처가 없는 응답(no_match·문헌 목록)은 그대로 받는다")
  void noAnswerSource() {
    Knowledge.Answer answer =
        AiResponseParser.knowledge(body(source("A", "https://example.org/a"), "null", "no_match"));
    assertThat(answer.answerSourceId()).isNull();
    assertThat(answer.origin()).isEqualTo("no_match");
  }

  @Test
  @DisplayName("(개정) 모르는 origin·kind, sources 누락, 출처 필드 누락은 응답 위반")
  void schemaViolations() {
    invalid(body(source("A", "https://example.org/a"), "null", "generated"));
    invalid(
        JSON.readTree(
            "{\"kind\":\"video\",\"asOf\":\"2026\",\"origin\":\"retrieved\",\"answer\":\"a\",\"sources\":[]}"));
    invalid(
        JSON.readTree(
            "{\"kind\":\"guide\",\"asOf\":\"2026\",\"origin\":\"retrieved\",\"answer\":\"a\"}"));
    invalid(
        body(
            "{\"id\":\"A\",\"title\":\"t\",\"url\":\"https://example.org\"}", "null", "retrieved"));
  }
}
