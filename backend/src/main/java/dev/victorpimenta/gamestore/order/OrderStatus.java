package dev.victorpimenta.gamestore.order;

/**
 * Stock is held only by PENDING_PAYMENT, PAID, FULFILLED and REFUNDED. CANCELLED, PAYMENT_FAILED and
 * NEEDS_REVIEW hold none, which is what makes every release and re-reservation exact.
 */
public enum OrderStatus {
  PENDING_PAYMENT,
  PAID,
  PAYMENT_FAILED,
  CANCELLED,
  FULFILLED,
  REFUNDED,
  /** Money arrived but the order could not be honoured automatically. An admin resolves it. */
  NEEDS_REVIEW
}
