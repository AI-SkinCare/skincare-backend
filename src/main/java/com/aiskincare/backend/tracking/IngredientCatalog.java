package com.aiskincare.backend.tracking;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;

/**
 * 제품 이름 → 전성분(주요 성분) (new_new 기획 3.4, 5절 #6). 설문에 쓴 이름을 정규화해 제품명·별칭과 <b>정확히</b> 같을 때만 매칭하고, 애매하면
 * 매칭하지 않는다(unmatchedProducts). 데이터 출처는 아직 정하지 않았다 — 운영 카탈로그({@code
 * tracking/ingredient-catalog.json})는 비어 있고, fixture 시나리오만 예시 카탈로그를 쓴다.
 */
final class IngredientCatalog {
  record Product(String name, List<String> aliases, List<String> ingredients) {
    Product {
      aliases = aliases == null ? List.of() : List.copyOf(aliases);
      ingredients = ingredients == null ? List.of() : List.copyOf(ingredients);
    }
  }

  private record File(List<Product> products) {}

  private final Map<String, Product> byName = new HashMap<>();

  private IngredientCatalog(List<Product> products) {
    for (Product p : products) {
      byName.putIfAbsent(Timeline.normalize(p.name()), p);
      p.aliases().forEach(alias -> byName.putIfAbsent(Timeline.normalize(alias), p));
    }
  }

  static IngredientCatalog load(String classpath, JsonMapper json) {
    try (var in = new ClassPathResource(classpath).getInputStream()) {
      File file = json.readValue(in, File.class);
      return new IngredientCatalog(file.products() == null ? List.of() : file.products());
    } catch (IOException e) {
      throw new UncheckedIOException("전성분 카탈로그를 읽지 못했습니다: " + classpath, e);
    }
  }

  static IngredientCatalog of(List<Product> products) {
    return new IngredientCatalog(products);
  }

  /** key는 {@link Timeline#normalize}한 이름 */
  Optional<Product> find(String key) {
    return Optional.ofNullable(byName.get(key));
  }
}
