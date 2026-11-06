package dev.victorpimenta.gamestore.order;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
    UUID id,
    OrderStatus status,
    long totalCents,
    String currency,
    Instant createdAt,
    Instant expiresAt,
    int itemCount,
    List<Item> items,
    String customerName,
    String email,
    Address address,
    String checkoutUrl) {

  record Item(UUID productId, String title, int quantity, int unitPriceCents, long lineTotalCents) {}

  record Address(String line1, String city, String region, String postalCode, String country) {}

  record Summary(
      UUID id,
      OrderStatus status,
      long totalCents,
      String currency,
      Instant createdAt,
      int itemCount,
      String email) {

    static Summary of(Order o) {
      return new Summary(
          o.getId(),
          o.getStatus(),
          o.getTotalCents(),
          o.getCurrency(),
          o.getCreatedAt(),
          o.getItemCount(),
          o.getEmail());
    }
  }

  /** Reads the lazy item list, so call it inside the transaction that loaded the order. */
  static OrderResponse of(Order o) {
    return new OrderResponse(
        o.getId(),
        o.getStatus(),
        o.getTotalCents(),
        o.getCurrency(),
        o.getCreatedAt(),
        o.getExpiresAt(),
        o.getItemCount(),
        o.getItems().stream()
            .map(
                item ->
                    new Item(
                        item.productId(),
                        item.title(),
                        item.quantity(),
                        item.unitPriceCents(),
                        (long) item.unitPriceCents() * item.quantity()))
            .toList(),
        o.getCustomerName(),
        o.getEmail(),
        new Address(
            o.getAddressLine1(),
            o.getAddressCity(),
            o.getAddressRegion(),
            o.getAddressPostalCode(),
            o.getAddressCountry()),
        o.getStatus() == OrderStatus.PENDING_PAYMENT ? o.getCheckoutUrl() : null);
  }
}
