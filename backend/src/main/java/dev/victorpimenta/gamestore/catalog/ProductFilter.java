package dev.victorpimenta.gamestore.catalog;

import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.util.StringUtils;

// ponytail: LIKE scans the table, fine for a store-sized catalog; add a pg_trgm index if it grows to many thousands.
record ProductFilter(
    String q,
    String genre,
    String platform,
    Integer minPriceCents,
    Integer maxPriceCents,
    boolean inStockOnly,
    boolean activeOnly) {

  static ProductFilter adminSearch(String q) {
    return new ProductFilter(q, null, null, null, null, false, false);
  }

  Specification<Product> toSpecification() {
    return (root, query, cb) -> {
      List<Predicate> all = new ArrayList<>();
      if (activeOnly) {
        all.add(cb.isTrue(root.get("active")));
      }
      if (StringUtils.hasText(q)) {
        String pattern = "%" + escapeLike(q.strip().toLowerCase(Locale.ROOT)) + "%";
        all.add(
            cb.or(
                cb.like(cb.lower(root.get("title")), pattern, '\\'),
                cb.like(cb.lower(root.get("summary")), pattern, '\\'),
                cb.like(cb.lower(root.get("description")), pattern, '\\')));
      }
      if (StringUtils.hasText(genre)) {
        all.add(cb.equal(root.get("genre"), genre));
      }
      if (StringUtils.hasText(platform)) {
        all.add(cb.equal(root.get("platform"), platform));
      }
      if (minPriceCents != null) {
        all.add(cb.greaterThanOrEqualTo(root.get("priceCents"), minPriceCents));
      }
      if (maxPriceCents != null) {
        all.add(cb.lessThanOrEqualTo(root.get("priceCents"), maxPriceCents));
      }
      if (inStockOnly) {
        all.add(cb.greaterThan(root.get("stock"), 0));
      }
      return cb.and(all.toArray(Predicate[]::new));
    };
  }

  private static String escapeLike(String text) {
    return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }
}
