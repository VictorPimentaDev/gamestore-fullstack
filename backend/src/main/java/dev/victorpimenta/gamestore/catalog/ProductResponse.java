package dev.victorpimenta.gamestore.catalog;

import java.time.LocalDate;
import java.util.UUID;

record ProductResponse(
    UUID id,
    String slug,
    String title,
    String summary,
    String description,
    String genre,
    String platform,
    int priceCents,
    String currency,
    int stock,
    String coverUrl,
    boolean active,
    LocalDate releasedOn,
    long version) {

  static ProductResponse of(Product p) {
    return new ProductResponse(
        p.getId(),
        p.getSlug(),
        p.getTitle(),
        p.getSummary(),
        p.getDescription(),
        p.getGenre(),
        p.getPlatform(),
        p.getPriceCents(),
        Product.CURRENCY,
        p.getStock(),
        p.getCoverUrl(),
        p.isActive(),
        p.getReleasedOn(),
        p.getVersion());
  }
}
