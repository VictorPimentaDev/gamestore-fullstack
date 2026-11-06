package dev.victorpimenta.gamestore.catalog;

import dev.victorpimenta.gamestore.common.ApiException;
import dev.victorpimenta.gamestore.common.PageResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/products")
class ProductController {

  record Facets(List<String> genres, List<String> platforms) {}

  /** Every sort ends on id so that pages stay stable when the primary key ties. */
  private static final Map<String, Sort> SORTS =
      Map.of(
          "newest", Sort.by(Sort.Order.desc("releasedOn"), Sort.Order.desc("createdAt"), Sort.Order.asc("id")),
          "title", Sort.by(Sort.Order.asc("title").ignoreCase(), Sort.Order.asc("id")),
          "price_asc", Sort.by(Sort.Order.asc("priceCents"), Sort.Order.asc("id")),
          "price_desc", Sort.by(Sort.Order.desc("priceCents"), Sort.Order.asc("id")));

  private final ProductRepository products;

  ProductController(ProductRepository products) {
    this.products = products;
  }

  @GetMapping
  PageResponse<ProductResponse> list(
      @RequestParam(required = false) String q,
      @RequestParam(required = false) String genre,
      @RequestParam(required = false) String platform,
      @RequestParam(required = false) Integer minPriceCents,
      @RequestParam(required = false) Integer maxPriceCents,
      @RequestParam(defaultValue = "false") boolean inStock,
      @RequestParam(defaultValue = "newest") String sort,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "12") @Min(1) @Max(100) int size) {
    Sort order = SORTS.get(sort);
    if (order == null) {
      throw ApiException.invalidField("sort", "must be one of " + SORTS.keySet());
    }
    ProductFilter filter =
        new ProductFilter(q, genre, platform, minPriceCents, maxPriceCents, inStock, true);
    return PageResponse.of(
        products
            .findAll(filter.toSpecification(), PageRequest.of(page, size, order))
            .map(ProductResponse::of));
  }

  @GetMapping("/facets")
  Facets facets() {
    return new Facets(
        sortedIgnoringCase(products.findActiveGenres()),
        sortedIgnoringCase(products.findActivePlatforms()));
  }

  @GetMapping("/{slug}")
  ProductResponse bySlug(@PathVariable String slug) {
    return products
        .findBySlugAndActiveTrue(slug)
        .map(ProductResponse::of)
        .orElseThrow(() -> ApiException.notFound("Product"));
  }

  private static List<String> sortedIgnoringCase(List<String> values) {
    return values.stream().sorted(String.CASE_INSENSITIVE_ORDER).toList();
  }
}
