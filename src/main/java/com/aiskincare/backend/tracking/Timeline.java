package com.aiskincare.backend.tracking;

import com.aiskincare.backend.common.enums.ProductEventType;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 15·16·17이 함께 쓰는 계산 (new_new 기획 3.1·4절): 사용자 시간대 날짜, 기간, 날의 대표 분석, 제품 이름 정규화, 제품 변화 이벤트. 정렬·날짜 계산은
 * 서버에서만 한다.
 */
final class Timeline {
  private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("MM-dd");

  /** 연속한 두 분석의 제품 차이. key는 정규화한 이름, product는 처음 나온 표기 */
  record Event(
      LocalDate date,
      ProductEventType type,
      String key,
      String product,
      TrackingRecord analysis,
      TrackingRecord previous) {}

  private final List<TrackingRecord> all;
  private final ZoneId zone;
  private final LocalDate from;
  private final LocalDate to;
  private final Map<String, String> displayNames = new HashMap<>();
  private final List<Event> events;

  /** to = 오늘(zone), from = to − (days − 1). 양 끝 포함 */
  Timeline(List<TrackingRecord> records, ZoneId zone, LocalDate today, int days) {
    this.all =
        records.stream()
            .sorted(
                Comparator.comparing(TrackingRecord::createdAt)
                    .thenComparing(TrackingRecord::analysisId))
            .toList();
    this.zone = zone;
    this.to = today;
    this.from = today.minusDays(days - 1L);
    for (TrackingRecord r : all) {
      for (String name : r.currentProducts())
        displayNames.putIfAbsent(normalize(name), name.strip());
    }
    this.events = computeEvents();
  }

  /** 앞뒤 공백 제거 → 연속 공백 1개 → 영문 소문자. 비교에만 쓴다 */
  static String normalize(String name) {
    return name.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
  }

  static String shortDate(LocalDate date) {
    return SHORT.format(date);
  }

  List<TrackingRecord> all() {
    return all;
  }

  LocalDate from() {
    return from;
  }

  LocalDate to() {
    return to;
  }

  LocalDate date(TrackingRecord r) {
    return r.createdAt().atZone(zone).toLocalDate();
  }

  boolean inPeriod(LocalDate date) {
    return !date.isBefore(from) && !date.isAfter(to);
  }

  List<TrackingRecord> inPeriod() {
    return all.stream().filter(r -> inPeriod(date(r))).toList();
  }

  String display(String key) {
    return displayNames.getOrDefault(key, key);
  }

  /** 기간 안, 날짜 오름차순 — 그날 유효한 분석 중 가장 늦게 찍은 것 */
  TreeMap<LocalDate, TrackingRecord> representatives() {
    TreeMap<LocalDate, TrackingRecord> out = new TreeMap<>();
    for (TrackingRecord r : inPeriod()) {
      if (r.valid()) out.put(date(r), r); // 시간순이라 뒤의 것이 덮는다
    }
    return out;
  }

  /** 전체 기록의 이벤트(시간순) */
  List<Event> events() {
    return events;
  }

  List<Event> eventsInPeriod() {
    return events.stream().filter(e -> inPeriod(e.date())).toList();
  }

  /**
   * 제품을 적은 분석만 시간순으로 이어 비교한다 — 비워 낸 분석은 미입력이라 건너뛴다. 첫 분석의 제품은 "추가"로 치지 않는다. 같은 쌍 안에서는 추가(뒤 분석 순서) →
   * 중단(앞 분석 순서).
   */
  private List<Event> computeEvents() {
    List<Event> out = new ArrayList<>();
    TrackingRecord previous = null;
    for (TrackingRecord current : all) {
      if (!current.productsAnswered()) continue;
      if (previous != null) {
        Set<String> before = keys(previous);
        Set<String> after = keys(current);
        LocalDate date = date(current);
        for (String key : after) {
          if (!before.contains(key)) {
            out.add(new Event(date, ProductEventType.ADDED, key, display(key), current, previous));
          }
        }
        for (String key : before) {
          if (!after.contains(key)) {
            out.add(
                new Event(date, ProductEventType.STOPPED, key, display(key), current, previous));
          }
        }
      }
      previous = current;
    }
    return out;
  }

  static Set<String> keys(TrackingRecord r) {
    Set<String> out = new LinkedHashSet<>();
    r.currentProducts().forEach(name -> out.add(normalize(name)));
    return out;
  }
}
