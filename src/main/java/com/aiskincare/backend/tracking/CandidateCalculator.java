package com.aiskincare.backend.tracking;

import com.aiskincare.backend.common.enums.CandidateHoldReason;
import com.aiskincare.backend.common.enums.CandidateStatus;
import com.aiskincare.backend.common.enums.ProductEventType;
import com.aiskincare.backend.tracking.Timeline.Event;
import com.aiskincare.backend.tracking.dto.TrackingResponses.Candidate;
import com.aiskincare.backend.tracking.dto.TrackingResponses.CandidateProduct;
import com.aiskincare.backend.tracking.dto.TrackingResponses.IngredientCandidatesView;
import com.aiskincare.backend.tracking.dto.TrackingResponses.UnmatchedProduct;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 내 성분 후보 (new_new 기획 3.4) — 전체 기록 기준. 지금 쓰는 제품(제품을 적은 가장 최근 분석)과 최근 중단한 제품의 성분만 본다. 성분 효능 판정이 아니라
 * "기록상 나눠 볼 수 있는가"만 판단한다.
 *
 * <ul>
 *   <li>hold / avoid_listed — 가장 최근 설문의 피할 성분과 같은 이름
 *   <li>hold / simultaneous_changes — 그 제품의 추가·중단 날짜 전후(windowDays) 안에 다른 제품도 바뀜
 *   <li>hold / insufficient_records — 그 성분이 든 제품이 나온 분석이 minProductAnalyses 미만
 *   <li>그 밖 watch
 * </ul>
 */
final class CandidateCalculator {
  private CandidateCalculator() {}

  /** 제품 하나가 마지막으로 연속해서 나온 구간 */
  private record Usage(
      String key, String name, IngredientCatalog.Product match, List<TrackingRecord> run) {}

  private record Change(Event event, Event other) {}

  static IngredientCandidatesView candidates(
      Timeline timeline, IngredientCatalog catalog, TrackingProperties props) {
    List<TrackingRecord> answered =
        timeline.all().stream().filter(TrackingRecord::productsAnswered).toList();
    String asOf = timeline.to().toString();
    if (answered.isEmpty()) return new IngredientCandidatesView(asOf, List.of(), List.of());

    TrackingRecord latest = answered.get(answered.size() - 1);
    Set<String> keys = new LinkedHashSet<>(Timeline.keys(latest));
    LocalDate stoppedSince = timeline.to().minusDays(props.stoppedLookbackDays() - 1L);
    for (Event e : timeline.events()) {
      if (e.type() == ProductEventType.STOPPED && !e.date().isBefore(stoppedSince))
        keys.add(e.key());
    }

    List<Usage> usages = new ArrayList<>();
    List<UnmatchedProduct> unmatched = new ArrayList<>();
    for (String key : keys) {
      List<TrackingRecord> run = lastRun(answered, key);
      Optional<IngredientCatalog.Product> match = catalog.find(key);
      if (match.isEmpty()) {
        unmatched.add(
            new UnmatchedProduct(
                timeline.display(key), timeline.date(run.get(run.size() - 1)).toString()));
      } else {
        usages.add(new Usage(key, timeline.display(key), match.get(), run));
      }
    }

    Map<String, List<Usage>> byIngredient = new LinkedHashMap<>();
    Map<String, String> ingredientNames = new LinkedHashMap<>();
    for (Usage u : usages) {
      for (String ingredient : u.match().ingredients()) {
        String key = Timeline.normalize(ingredient);
        ingredientNames.putIfAbsent(key, ingredient.strip());
        byIngredient.computeIfAbsent(key, k -> new ArrayList<>()).add(u);
      }
    }
    Set<String> avoid = new LinkedHashSet<>();
    latest.avoidIngredients().forEach(a -> avoid.add(Timeline.normalize(a)));

    List<Candidate> out = new ArrayList<>();
    byIngredient.forEach(
        (key, list) ->
            out.add(
                candidate(ingredientNames.get(key), avoid.contains(key), list, timeline, props)));
    out.sort(
        Comparator.comparing((Candidate c) -> c.status() == CandidateStatus.WATCH ? 0 : 1)
            .thenComparing(c -> -c.analysisIds().size())
            .thenComparing(Candidate::ingredient));
    return new IngredientCandidatesView(asOf, out, unmatched);
  }

  private static Candidate candidate(
      String ingredient,
      boolean avoidListed,
      List<Usage> usages,
      Timeline timeline,
      TrackingProperties props) {
    List<CandidateProduct> products = new ArrayList<>();
    Set<String> ids = new LinkedHashSet<>();
    for (Usage u : usages) {
      LocalDate from = timeline.date(u.run().get(0));
      LocalDate to = timeline.date(u.run().get(u.run().size() - 1));
      products.add(
          new CandidateProduct(
              u.name(), u.match().name(), from.toString(), to.toString(), u.run().size()));
      u.run().forEach(r -> ids.add(r.analysisId()));
    }
    List<String> analysisIds =
        timeline.all().stream().map(TrackingRecord::analysisId).filter(ids::contains).toList();
    Usage first = usages.get(0);

    if (avoidListed) {
      return hold(
          ingredient,
          CandidateHoldReason.AVOID_LISTED,
          "피할 성분으로 적은 %s 든 제품이에요.".formatted(KoreanText.subject(ingredient)),
          products,
          analysisIds);
    }
    for (Usage u : usages) {
      Change change = simultaneous(u, timeline, props.windowDays());
      if (change != null) {
        String verb = change.event().type() == ProductEventType.ADDED ? "추가" : "중단";
        String reason =
            change.other().date().equals(change.event().date())
                ? "%s %s한 날 %s도 바뀌어 판단을 보류해요."
                    .formatted(KoreanText.object(u.name()), verb, change.other().product())
                : "%s %s한 %s 전후 %d일 안에 다른 제품도 바뀌어 판단을 보류해요."
                    .formatted(
                        KoreanText.object(u.name()),
                        verb,
                        Timeline.shortDate(change.event().date()),
                        props.windowDays());
        return hold(
            ingredient, CandidateHoldReason.SIMULTANEOUS_CHANGES, reason, products, analysisIds);
      }
    }
    if (analysisIds.size() < props.minProductAnalyses()) {
      return hold(
          ingredient,
          CandidateHoldReason.INSUFFICIENT_RECORDS,
          "%s 든 제품을 쓴 기록이 %d건이라 판단을 보류해요. %d건 더 필요해요."
              .formatted(
                  KoreanText.subject(ingredient),
                  analysisIds.size(),
                  props.minProductAnalyses() - analysisIds.size()),
          products,
          analysisIds);
    }
    return new Candidate(
        ingredient,
        CandidateStatus.WATCH,
        null,
        watchReason(first, timeline, props),
        products,
        analysisIds);
  }

  private static String watchReason(Usage u, Timeline timeline, TrackingProperties props) {
    LocalDate from = timeline.date(u.run().get(0));
    LocalDate to = timeline.date(u.run().get(u.run().size() - 1));
    boolean quiet =
        timeline.events().stream()
            .filter(e -> !e.key().equals(u.key()))
            .noneMatch(
                e ->
                    !e.date().isBefore(from.minusDays(props.windowDays()))
                        && !e.date().isAfter(to));
    if (quiet) {
      return "이 성분이 든 제품을 쓴 기간(%s~%s)에 다른 제품 변화가 없었어요."
          .formatted(Timeline.shortDate(from), Timeline.shortDate(to));
    }
    Event added = ownEvent(u, timeline, ProductEventType.ADDED);
    if (added != null) {
      return "%s 추가한 %s 전후에는 다른 제품 변화가 없었어요."
          .formatted(KoreanText.object(u.name()), Timeline.shortDate(added.date()));
    }
    return "기록을 시작한 %s부터 계속 쓴 제품이에요. 그사이 다른 제품 변화도 있었어요.".formatted(Timeline.shortDate(from));
  }

  /** 그 제품의 추가(구간 시작)·중단(구간 끝 다음) 이벤트 중 전후 windowDays 안에 다른 제품 이벤트가 있는 것 */
  private static Change simultaneous(Usage u, Timeline timeline, int window) {
    for (ProductEventType type : ProductEventType.values()) {
      Event own = ownEvent(u, timeline, type);
      if (own == null) continue;
      LocalDate d = own.date();
      Optional<Event> other =
          timeline.events().stream()
              .filter(e -> !e.key().equals(u.key()))
              .filter(
                  e ->
                      !e.date().isBefore(d.minusDays(window))
                          && e.date().isBefore(d.plusDays(window)))
              .min(Comparator.comparing((Event e) -> e.date().equals(d) ? 0 : 1));
      if (other.isPresent()) return new Change(own, other.get());
    }
    return null;
  }

  private static Event ownEvent(Usage u, Timeline timeline, ProductEventType type) {
    TrackingRecord first = u.run().get(0);
    TrackingRecord last = u.run().get(u.run().size() - 1);
    for (Event e : timeline.events()) {
      if (!e.key().equals(u.key()) || e.type() != type) continue;
      if (type == ProductEventType.ADDED && e.analysis() == first) return e;
      if (type == ProductEventType.STOPPED && e.previous() == last) return e;
    }
    return null;
  }

  /** 제품을 적은 분석 중 그 제품이 마지막으로 연속해서 나온 구간 (usedFrom·usedTo·analysisCount) */
  private static List<TrackingRecord> lastRun(List<TrackingRecord> answered, String key) {
    int end = -1;
    for (int i = answered.size() - 1; i >= 0; i--) {
      if (Timeline.keys(answered.get(i)).contains(key)) {
        end = i;
        break;
      }
    }
    int start = end;
    while (start > 0 && Timeline.keys(answered.get(start - 1)).contains(key)) start--;
    return answered.subList(start, end + 1);
  }

  private static Candidate hold(
      String ingredient,
      CandidateHoldReason reason,
      String text,
      List<CandidateProduct> products,
      List<String> analysisIds) {
    return new Candidate(ingredient, CandidateStatus.HOLD, reason, text, products, analysisIds);
  }
}
