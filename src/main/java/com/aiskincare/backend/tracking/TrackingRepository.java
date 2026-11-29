package com.aiskincare.backend.tracking;

import com.aiskincare.backend.analyses.MeasurementScores;
import com.aiskincare.backend.common.enums.AnalysisStatus;
import com.aiskincare.backend.common.enums.DiseaseLabel;
import com.aiskincare.backend.common.enums.MeasurementStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** 추적 계산용 조회 — 본인 분석 전체를 시간순으로 (IDOR: user_id 조건). 새 테이블 없음 (new_new 4절) */
@Repository
public class TrackingRepository {
  private final JdbcClient jdbc;
  private final JsonMapper json;

  public TrackingRepository(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  public List<TrackingRecord> records(long userId) {
    return jdbc.sql(
            """
            SELECT a.id, a.created_at, a.status, a.disease_label,
                   s.payload ->> 'captureView' AS capture_view,
                   s.payload ->> 'sleepHours' AS sleep_hours,
                   s.payload -> 'currentProducts' AS current_products,
                   s.payload -> 'avoidIngredients' AS avoid_ingredients,
                   m.status AS measurement_status, m.is_demo, m.overall_score,
                   m.metrics -> 'full_face' AS full_face
            FROM analyses a
            JOIN surveys s ON s.analysis_id = a.id
            LEFT JOIN analysis_measurements m ON m.analysis_id = a.id
            WHERE a.user_id = :userId
            ORDER BY a.created_at, a.id
            """)
        .param("userId", userId)
        .query(this::map)
        .list();
  }

  private TrackingRecord map(ResultSet rs, int row) throws SQLException {
    MeasurementStatus measurement = MeasurementStatus.fromCode(rs.getString("measurement_status"));
    boolean measured = measurement == MeasurementStatus.MEASURED;
    String fullFace = rs.getString("full_face");
    String sleep = rs.getString("sleep_hours");
    DiseaseLabel label = DiseaseLabel.fromCode(rs.getString("disease_label"));
    return new TrackingRecord(
        rs.getString("id"),
        rs.getObject("created_at", OffsetDateTime.class).toInstant(),
        AnalysisStatus.fromCode(rs.getString("status")),
        label == null ? null : label.label(),
        rs.getString("capture_view"),
        sleep == null ? null : Integer.valueOf(sleep),
        strings(rs.getString("current_products")),
        strings(rs.getString("avoid_ingredients")),
        measurement,
        measured && rs.getBoolean("is_demo"),
        measured ? rs.getObject("overall_score", Integer.class) : null,
        measured && fullFace != null
            ? MeasurementScores.scores(
                json.readValue(fullFace, new TypeReference<Map<String, Double>>() {}))
            : null);
  }

  private List<String> strings(String value) {
    if (value == null || value.equals("null")) return List.of();
    return json.readValue(value, new TypeReference<List<String>>() {});
  }
}
