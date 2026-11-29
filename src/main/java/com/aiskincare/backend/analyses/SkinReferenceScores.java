package com.aiskincare.backend.analyses;

import java.util.List;

/** Explanations for a self-check, calculated only from the recorded answers. */
public record SkinReferenceScores(Score hydration, Score skinCondition) {
  public record Score(int points, List<Factor> factors) {}

  public record Factor(String label, String answer, int deduction) {}

  private record Level(String answer, int index) {
    Factor factor(String label, int pointsPerLevel) {
      return new Factor(label, answer, index * pointsPerLevel);
    }
  }

  static SkinReferenceScores from(NormalizedSurvey survey) {
    if (survey == null || survey.skinCheck() == null) return null;

    var check = survey.skinCheck();
    String itch = survey.symptomProfile() == null ? null : survey.symptomProfile().itch();
    return fromAnswers(check.visibleFlakes(), check.tightness(), itch);
  }

  static Integer overallPoints(String visibleFlakes, String reportedTightness, String itchAnswer) {
    Score overall = fromAnswers(visibleFlakes, reportedTightness, itchAnswer).skinCondition();
    return overall == null ? null : overall.points();
  }

  private static SkinReferenceScores fromAnswers(
      String visibleFlakes, String reportedTightness, String itchAnswer) {
    Level flakes =
        switch (visibleFlakes) {
          case "none" -> new Level("없음", 0);
          case "mild" -> new Level("약간 보임", 1);
          case "marked" -> new Level("뚜렷하게 보임", 2);
          case null, default -> null;
        };
    Level tightness =
        switch (reportedTightness) {
          case "none" -> new Level("없음", 0);
          case "mild" -> new Level("가끔", 1);
          case "marked" -> new Level("자주", 2);
          case null, default -> null;
        };
    if (flakes == null || tightness == null) return new SkinReferenceScores(null, null);

    String flakesLabel = "사진에서 직접 확인한 건조 각질";
    String tightnessLabel = "설문에서 답한 당김·건조함";
    Score hydration = score(flakes.factor(flakesLabel, 20), tightness.factor(tightnessLabel, 30));

    Level itch =
        switch (itchAnswer) {
          case "none" -> new Level("없음", 0);
          case "occasional" -> new Level("가끔", 1);
          case "frequent" -> new Level("자주", 2);
          case null, default -> null;
        };
    Score skinCondition =
        itch == null
            ? null
            : score(
                flakes.factor(flakesLabel, 15),
                tightness.factor(tightnessLabel, 15),
                itch.factor("설문에서 답한 가려움", 20));
    return new SkinReferenceScores(hydration, skinCondition);
  }

  private static Score score(Factor... factors) {
    var details = List.of(factors);
    return new Score(100 - details.stream().mapToInt(Factor::deduction).sum(), details);
  }
}
