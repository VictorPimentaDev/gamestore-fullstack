package dev.victorpimenta.gamestore.order;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "orders")
public class Order {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  private UUID userId;

  @Enumerated(EnumType.STRING)
  private OrderStatus status = OrderStatus.PENDING_PAYMENT;

  private long totalCents;
  private String currency;
  private int itemCount;
  private String idempotencyKey;
  private String requestHash;
  private String customerName;
  private String email;
  private String addressLine1;
  private String addressCity;
  private String addressRegion;
  private String addressPostalCode;
  private String addressCountry;
  private String paymentSessionId;
  private String checkoutUrl;
  private Instant expiresAt;
  private Instant paidAt;

  @CreationTimestamp private Instant createdAt;
  @UpdateTimestamp private Instant updatedAt;

  @ElementCollection
  @CollectionTable(name = "order_items", joinColumns = @JoinColumn(name = "order_id"))
  private List<OrderItem> items = new ArrayList<>();

  protected Order() {}

  Order(
      UUID userId,
      String idempotencyKey,
      String requestHash,
      CheckoutController.CheckoutRequest request,
      String currency,
      List<OrderItem> items,
      Instant expiresAt) {
    this.userId = userId;
    this.idempotencyKey = idempotencyKey;
    this.requestHash = requestHash;
    this.customerName = request.customerName();
    this.email = request.email();
    this.addressLine1 = request.address().line1();
    this.addressCity = request.address().city();
    this.addressRegion = request.address().region();
    this.addressPostalCode = request.address().postalCode();
    this.addressCountry = request.address().country();
    this.currency = currency;
    this.items = new ArrayList<>(items);
    this.itemCount = items.stream().mapToInt(OrderItem::quantity).sum();
    this.totalCents =
        items.stream().mapToLong(item -> (long) item.unitPriceCents() * item.quantity()).sum();
    this.expiresAt = expiresAt;
  }

  void moveTo(OrderStatus next) {
    status = next;
  }

  void markPaid(Instant now) {
    status = OrderStatus.PAID;
    paidAt = now;
  }

  UUID getId() {
    return id;
  }

  UUID getUserId() {
    return userId;
  }

  OrderStatus getStatus() {
    return status;
  }

  long getTotalCents() {
    return totalCents;
  }

  String getCurrency() {
    return currency;
  }

  int getItemCount() {
    return itemCount;
  }

  String getRequestHash() {
    return requestHash;
  }

  String getCustomerName() {
    return customerName;
  }

  String getEmail() {
    return email;
  }

  String getAddressLine1() {
    return addressLine1;
  }

  String getAddressCity() {
    return addressCity;
  }

  String getAddressRegion() {
    return addressRegion;
  }

  String getAddressPostalCode() {
    return addressPostalCode;
  }

  String getAddressCountry() {
    return addressCountry;
  }

  String getPaymentSessionId() {
    return paymentSessionId;
  }

  String getCheckoutUrl() {
    return checkoutUrl;
  }

  Instant getExpiresAt() {
    return expiresAt;
  }

  Instant getCreatedAt() {
    return createdAt;
  }

  List<OrderItem> getItems() {
    return items;
  }
}
