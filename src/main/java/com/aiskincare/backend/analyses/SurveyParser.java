package com.aiskincare.backend.analyses;

import com.aiskincare.backend.common.enums.AgeBand;
import com.aiskincare.backend.common.enums.Concern;
import com.aiskincare.backend.common.enums.Gender;
import com.aiskincare.backend.common.enums.Level;
import com.aiskincare.backend.common.enums.SkinType;
import com.aiskincare.backend.common.validation.FieldIssue;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * multipart 필드 {@code survey}(JSON 문자열)를 파싱·검증·정규화한다 (TRD §10.1). 오류 필드는 {@code survey.gender}처럼
 * 접두를 붙인다. 모르는 키는 버린다. 원문은 어디에도 남기지 않는다.
 */
public final class SurveyParser {
  private SurveyParser() {}

  public record Result(NormalizedSurvey survey, List<FieldIssue> errors) {
    public boolean ok() {
      return errors.isEmpty();
    }
  }

  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final Set<String> ITCH = Set.of("none", "occasional", "frequent");
  private static final Set<String> FLAKING = Set.of("none", "dry", "greasy", "both");
  private static final Set<String> SKIN_CHECK_LEVELS = Set.of("none", "mild", "marked");
  private static final Set<String> ONSET =
      Set.of("under_one_week", "one_to_four_weeks", "over_four_weeks");
  private static final Set<String> AREAS =
      Set.of("forehead", "hairline_scalp", "eyebrows", "around_nose", "cheeks", "jaw_chin");

  public static Result parse(String raw) {
    if (raw == null || raw.isEmpty()) return fail("survey", "required");
    JsonNode root;
    try {
      root = MAPPER.readTree(raw);
    } catch (JacksonException e) {
      return fail("survey", "invalid_format");
    }
    if (root == null || !root.isObject()) return fail("survey", "invalid_format");

    List<FieldIssue> errors = new ArrayList<>();
    Gender gender = required(root, "gender", Gender::fromCode, errors);
    AgeBand ageBand = required(root, "ageBand", AgeBand::fromCode, errors);
    SkinType skinType = optional(root, "skinType", SkinType::fromCode, errors);
    Level water = optional(root, "waterIntakeLevel", Level::fromCode, errors);
    Level sun = optional(root, "sunExposureLevel", Level::fromCode, errors);
    Level stress = optional(root, "stressLevel", Level::fromCode, errors);

    Integer sleepHours = null;
    JsonNode sleep = root.get("sleepHours");
    if (present(sleep)) {
      if (!sleep.isIntegralNumber()) {
        errors.add(issue("sleepHours", "invalid_type"));
      } else if (!sleep.canConvertToInt() || sleep.intValue() < 0 || sleep.intValue() > 14) {
        errors.add(issue("sleepHours", "out_of_range"));
      } else {
        sleepHours = sleep.intValue();
      }
    }

    List<Concern> concerns = new ArrayList<>();
    JsonNode concernsNode = root.get("concerns");
    if (present(concernsNode)) {
      if (!concernsNode.isArray()) {
        errors.add(issue("concerns", "invalid_type"));
      } else if (concernsNode.size() > 3) {
        errors.add(issue("concerns", "too_many"));
      } else {
        var seen = new HashSet<String>();
        for (JsonNode item : concernsNode) {
          Concern concern = item.isString() ? Concern.fromCode(item.stringValue()) : null;
          if (concern == null) {
            errors.add(issue("concerns", "invalid_value"));
            break;
          }
          if (!seen.add(concern.code())) {
            errors.add(issue("concerns", "duplicate"));
            break;
          }
          concerns.add(concern);
        }
      }
    }

    List<String> products = new ArrayList<>();
    JsonNode productsNode = root.get("currentProducts");
    if (present(productsNode)) {
      if (!productsNode.isArray()) {
        errors.add(issue("currentProducts", "invalid_type"));
      } else if (productsNode.size() > 5) {
        errors.add(issue("currentProducts", "too_many"));
      } else {
        for (JsonNode item : productsNode) {
          if (!item.isString()) {
            errors.add(issue("currentProducts", "invalid_type"));
            break;
          }
          String value = item.stringValue();
          if (value.isEmpty() || value.length() > 30) {
            errors.add(issue("currentProducts", "invalid_length"));
            break;
          }
          products.add(value);
        }
      }
    }

    String note = null;
    JsonNode noteNode = root.get("note");
    if (present(noteNode)) {
      if (!noteNode.isString()) {
        errors.add(issue("note", "invalid_type"));
      } else if (noteNode.stringValue().length() > 300) {
        errors.add(issue("note", "too_long"));
      } else {
        note = noteNode.stringValue();
      }
    }

    List<String> avoidIngredients = new ArrayList<>();
    JsonNode avoid = root.get("avoidIngredients");
    if (present(avoid)) {
      if (!avoid.isArray()) errors.add(issue("avoidIngredients", "invalid_type"));
      else if (avoid.size() > 30) errors.add(issue("avoidIngredients", "too_many"));
      else
        for (JsonNode item : avoid) {
          if (!item.isString()) {
            errors.add(issue("avoidIngredients", "invalid_type"));
            break;
          }
          String name = item.stringValue().strip();
          if (name.isEmpty() || name.length() > 100) {
            errors.add(issue("avoidIngredients", "invalid_length"));
            break;
          }
          if (!avoidIngredients.contains(name)) avoidIngredients.add(name);
        }
    }
    SymptomProfile symptomProfile = parseSymptomProfile(root.get("symptomProfile"), errors);
    NormalizedSurvey.SkinCheck skinCheck = parseSkinCheck(root.get("skinCheck"), errors);
    String captureView = null;
    JsonNode angle = root.get("captureView");
    if (present(angle)) {
      if (angle.isString() && Set.of("front", "side").contains(angle.stringValue())) {
        captureView = angle.stringValue();
      } else {
        errors.add(issue("captureView", "invalid_value"));
      }
    }
    if (!errors.isEmpty()) return new Result(null, errors);
    return new Result(
        new NormalizedSurvey(
            gender,
            ageBand,
            skinType,
            sleepHours,
            water,
            sun,
            stress,
            concerns,
            products,
            note,
            avoidIngredients,
            symptomProfile,
            captureView,
            skinCheck),
        List.of());
  }

  private static NormalizedSurvey.SkinCheck parseSkinCheck(JsonNode node, List<FieldIssue> errors) {
    if (!present(node)) return null;
    if (!node.isObject()) {
      errors.add(issue("skinCheck", "invalid_type"));
      return null;
    }
    return new NormalizedSurvey.SkinCheck(
        optionalNestedCode(node, "skinCheck", "visibleFlakes", SKIN_CHECK_LEVELS, errors),
        optionalNestedCode(node, "skinCheck", "tightness", SKIN_CHECK_LEVELS, errors));
  }

  private static SymptomProfile parseSymptomProfile(JsonNode node, List<FieldIssue> errors) {
    if (!present(node)) return null;
    if (!node.isObject()) {
      errors.add(issue("symptomProfile", "invalid_type"));
      return null;
    }
    String itch = symptomCode(node, "itch", ITCH, errors);
    String flaking = symptomCode(node, "flaking", FLAKING, errors);
    Boolean redness = symptomBoolean(node, "recurringRedness", errors);
    Boolean plugs = symptomBoolean(node, "visiblePlugs", errors);
    String onset = symptomCode(node, "onset", ONSET, errors);
    List<String> areas = new ArrayList<>();
    JsonNode entries = node.get("areas");
    if (present(entries)) {
      String field = "symptomProfile.areas";
      if (!entries.isArray()) errors.add(issue(field, "invalid_type"));
      else if (entries.size() > AREAS.size()) errors.add(issue(field, "too_many"));
      else {
        for (JsonNode entry : entries) {
          if (!entry.isString() || !AREAS.contains(entry.stringValue())) {
            errors.add(issue(field, "invalid_value"));
            break;
          }
          if (areas.contains(entry.stringValue())) {
            errors.add(issue(field, "duplicate"));
            break;
          }
          areas.add(entry.stringValue());
        }
      }
    }
    return new SymptomProfile(itch, flaking, redness, plugs, onset, areas);
  }

  private static String symptomCode(
      JsonNode profile, String key, Set<String> allowed, List<FieldIssue> errors) {
    return optionalNestedCode(profile, "symptomProfile", key, allowed, errors);
  }

  private static String optionalNestedCode(
      JsonNode parent, String prefix, String key, Set<String> allowed, List<FieldIssue> errors) {
    JsonNode entry = parent.get(key);
    if (!present(entry)) return null;
    return parseCode(
        entry, prefix + "." + key, code -> allowed.contains(code) ? code : null, errors);
  }

  private static Boolean symptomBoolean(JsonNode profile, String key, List<FieldIssue> errors) {
    JsonNode entry = profile.get(key);
    if (!present(entry)) return null;
    if (entry.isBoolean()) return entry.booleanValue();
    errors.add(issue("symptomProfile." + key, "invalid_type"));
    return null;
  }

  private static boolean present(JsonNode node) {
    return node != null && !node.isNull();
  }

  private static <T> T required(
      JsonNode root, String field, Function<String, T> fromCode, List<FieldIssue> errors) {
    JsonNode node = root.get(field);
    if (!present(node)) {
      errors.add(issue(field, "required"));
      return null;
    }
    return parseCode(node, field, fromCode, errors);
  }

  private static <T> T optional(
      JsonNode root, String field, Function<String, T> fromCode, List<FieldIssue> errors) {
    JsonNode node = root.get(field);
    return present(node) ? parseCode(node, field, fromCode, errors) : null;
  }

  private static <T> T parseCode(
      JsonNode node, String field, Function<String, T> fromCode, List<FieldIssue> errors) {
    T value = node.isString() ? fromCode.apply(node.stringValue()) : null;
    if (value == null) errors.add(issue(field, "invalid_value"));
    return value;
  }

  private static FieldIssue issue(String field, String reason) {
    return new FieldIssue("survey." + field, reason);
  }

  private static Result fail(String field, String reason) {
    return new Result(null, List.of(new FieldIssue(field, reason)));
  }
}
