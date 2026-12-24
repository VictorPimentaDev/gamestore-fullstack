package dev.victorpimenta.gamestore.catalog;

import dev.victorpimenta.gamestore.common.ApiException;
import dev.victorpimenta.gamestore.common.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Access is limited to admins by the URL rule in SecurityConfig. */
@RestController
@RequestMapping("/api/v1/admin/products")
class AdminProductController {

  record ProductRequest(
      // "facets" would be shadowed by GET /products/facets.
      @NotNull @Size(max = 120) @Pattern(regexp = "^(?!facets$)[a-z0-9]+(-[a-z0-9]+)*$")
          String slug,
      @NotBlank @Size(max = 120) String title,
      @NotBlank @Size(max = 300) String summary,
      @NotBlank @Size(max = 10000) String description,
      @NotBlank @Size(max = 40) String genre,
      @NotBlank @Size(max = 40) String platform,
      @NotNull @Min(50) @Max(99999) Integer priceCents,
      @NotNull @Min(0) @Max(1000000) Integer stock,
      // Browsers render this: only https or a same-origin path, never javascript:, data: or //host.
      @Size(max = 2000) @Pattern(regexp = "^(https://[^\\s\\\\]+|/(?!/)[^\\s\\\\]*)$")
          String coverUrl,
      @NotNull Boolean active,
      @NotNull LocalDate releasedOn,
      Long version) {}

  private final ProductRepository products;

  AdminProductController(ProductRepository products) {
    this.products = products;
  }

  @GetMapping
  PageResponse<ProductResponse> list(
      @RequestParam(required = false) String q,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
    Sort newestFirst = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"));
    return PageResponse.of(
        products
            .findAll(
                ProductFilter.adminSearch(q).toSpecification(),
                PageRequest.of(page, size, newestFirst))
            .map(ProductResponse::of));
  }

  @GetMapping("/{id}")
  ProductResponse get(@PathVariable UUID id) {
    return ProductResponse.of(find(id));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  ProductResponse create(@Valid @RequestBody ProductRequest request) {
    Product product = new Product();
    product.apply(request);
    return ProductResponse.of(saveChecked(product));
  }

  @PutMapping("/{id}")
  ProductResponse update(@PathVariable UUID id, @Valid @RequestBody ProductRequest request) {
    if (request.version() == null) {
      throw ApiException.invalidField("version", "is required");
    }
    Product product = find(id);
    if (product.getVersion() != request.version()) {
      throw new ApiException(
          HttpStatus.CONFLICT, "STALE_VERSION", "This product changed since you loaded it");
    }
    product.apply(request);
    return ProductResponse.of(saveChecked(product));
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void softDelete(@PathVariable UUID id) {
    Product product = find(id);
    product.deactivate();
    products.save(product);
  }

  private Product find(UUID id) {
    return products.findById(id).orElseThrow(() -> ApiException.notFound("Product"));
  }

  private Product saveChecked(Product product) {
    try {
      return products.saveAndFlush(product);
    } catch (DataIntegrityViolationException e) {
      throw new ApiException(HttpStatus.CONFLICT, "SLUG_TAKEN", "This slug is already in use");
    }
  }
}
