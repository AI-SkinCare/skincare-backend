package com.aiskincare.backend.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiskincare.backend.support.IntegrationTestBase;
import com.aiskincare.backend.support.TestHttp.Res;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** POST /api/v1/knowledge/search — fixture는 skincare-ai 검색 DB 실행 기록(fixtures/ai/knowledge) */
class KnowledgeIT extends IntegrationTestBase {

  private Res search(String token, Object body) {
    var req = http.post("/api/v1/knowledge/search").json(body);
    if (token != null) req.bearer(token);
    return req.send();
  }

  @Test
  @DisplayName("(개정) 로그인한 사용자: guide 검색 → 200, 답변 문단의 출처와 https 출처 목록")
  void guide() {
    var me = factories.userWithToken();
    Res res = search(me.accessToken(), Map.of("query", "보습제는 어떻게 고르나요?"));
    assertThat(res.status()).isEqualTo(200);
    var data = res.data();
    assertThat(data.get("kind").stringValue()).isEqualTo("guide");
    assertThat(data.get("origin").stringValue()).isEqualTo("retrieved");
    assertThat(data.get("asOf").stringValue()).isNotBlank();
    String answerSourceId = data.get("answerSourceId").stringValue();
    assertThat(data.get("sources").valueStream().map(s -> s.get("id").stringValue()))
        .contains(answerSourceId);
    assertThat(data.get("sources").valueStream().map(s -> s.get("url").stringValue()))
        .allSatisfy(url -> assertThat(url).startsWith("https://"));
  }

  @Test
  @DisplayName("(개정) research·label 검색은 해당 kind로 답하고 답변 출처는 비어 있다")
  void otherKinds() {
    var me = factories.userWithToken();
    for (String kind : new String[] {"research", "label"}) {
      Res res = search(me.accessToken(), Map.of("query", "아토피 세라마이드", "kind", kind));
      assertThat(res.status()).isEqualTo(200);
      assertThat(res.data().get("kind").stringValue()).isEqualTo(kind);
      assertThat(res.data().get("answerSourceId").isNull()).isTrue();
      assertThat(res.data().get("sources").size()).isPositive();
    }
  }

  @Test
  @DisplayName("(개정) 토큰 없이 검색 → 401 E1001")
  void requiresLogin() {
    Res res = search(null, Map.of("query", "보습제"));
    assertThat(res.status()).isEqualTo(401);
    assertThat(res.errorCode()).isEqualTo("E1001");
  }

  @Test
  @DisplayName("(개정) 검색어 1자·161자, 모르는 kind, 본문 없음 → 422 E4002")
  void validation() {
    var me = factories.userWithToken();
    for (Object body :
        new Object[] {
          Map.of("query", "가"),
          Map.of("query", "가".repeat(161)),
          Map.of("query", "  가  "),
          Map.of("query", "보습제", "kind", "video"),
          Map.of()
        }) {
      Res res = search(me.accessToken(), body);
      assertThat(res.status()).as(body.toString()).isEqualTo(422);
      assertThat(res.errorCode()).isEqualTo("E4002");
    }
  }
}
