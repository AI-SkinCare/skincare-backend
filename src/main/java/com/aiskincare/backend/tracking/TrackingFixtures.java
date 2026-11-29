package com.aiskincare.backend.tracking;

import com.aiskincare.backend.analyses.MeasurementScores;
import com.aiskincare.backend.common.enums.AnalysisStatus;
import com.aiskincare.backend.common.enums.FixtureScenario;
import com.aiskincare.backend.common.enums.MeasurementStatus;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * new_new 기획 3.5 fixture — {@code fixtures/tracking/<시나리오>.json}의 합성 기록을 실제 계산에 넣는다. 오늘은 파일의 {@code
 * today}로 고정한다. 전성분은 fixture 전용 카탈로그를 쓴다.
 */
@Component
public class TrackingFixtures {
  record Fixture(LocalDate today, List<TrackingRecord> records) {}

  private record Measurement(String status, boolean isDemo, Map<String, Double> fullFace) {}

  private record Row(
      String analysisId,
      String createdAt,
      String status,
      String diseaseLabel,
      String captureView,
      Integer sleepHours,
      List<String> currentProducts,
      List<String> avoidIngredients,
      Measurement measurement) {}

  private record File(String today, List<Row> records) {}

  private final Map<FixtureScenario, Fixture> fixtures = new EnumMap<>(FixtureScenario.class);
  private final IngredientCatalog catalog;

  public TrackingFixtures(JsonMapper json) {
    for (FixtureScenario scenario : FixtureScenario.values()) {
      if (scenario.tracking()) fixtures.put(scenario, load(scenario.code(), json));
    }
    this.catalog = IngredientCatalog.load("fixtures/tracking/ingredient-catalog.json", json);
  }

  Fixture get(FixtureScenario scenario) {
    return fixtures.get(scenario);
  }

  IngredientCatalog catalog() {
    return catalog;
  }

  private static Fixture load(String name, JsonMapper json) {
    String path = "fixtures/tracking/" + name + ".json";
    try (var in = new ClassPathResource(path).getInputStream()) {
      File file = json.readValue(in, File.class);
      return new Fixture(
          LocalDate.parse(file.today()),
          file.records().stream().map(TrackingFixtures::record).toList());
    } catch (IOException e) {
      throw new UncheckedIOException("fixture를 읽지 못했습니다: " + path, e);
    }
  }

  private static TrackingRecord record(Row r) {
    MeasurementStatus status = MeasurementStatus.fromCode(r.measurement().status());
    boolean measured = status == MeasurementStatus.MEASURED;
    return new TrackingRecord(
        r.analysisId(),
        Instant.parse(r.createdAt()),
        AnalysisStatus.fromCode(r.status()),
        r.diseaseLabel(),
        r.captureView(),
        r.sleepHours(),
        r.currentProducts(),
        r.avoidIngredients(),
        status,
        measured && r.measurement().isDemo(),
        measured ? MeasurementScores.overallOfRaw(r.measurement().fullFace()) : null,
        measured ? new EnumMap<>(MeasurementScores.scores(r.measurement().fullFace())) : null);
  }
}
