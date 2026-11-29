package com.aiskincare.backend.tracking;

/** 고정 문장 틀의 조사. 한글로 끝나면 받침으로 고르고, 그 밖(영문 등)은 "을(를)"처럼 둘 다 쓴다 */
final class KoreanText {
  private KoreanText() {}

  /** 을/를 */
  static String object(String word) {
    return word + particle(word, "을", "를");
  }

  /** 은/는 */
  static String topic(String word) {
    return word + particle(word, "은", "는");
  }

  /** 이/가 */
  static String subject(String word) {
    return word + particle(word, "이", "가");
  }

  private static String particle(String word, String withFinal, String withoutFinal) {
    if (word.isEmpty()) return withFinal + "(" + withoutFinal + ")";
    char last = word.charAt(word.length() - 1);
    if (last >= '가' && last <= '힣') {
      return (last - '가') % 28 != 0 ? withFinal : withoutFinal;
    }
    return withFinal + "(" + withoutFinal + ")";
  }
}
