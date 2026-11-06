package dev.victorpimenta.gamestore.order;

/**
 * PENDING_PAYMENT, PAID and FULFILLED hold stock. CANCELLED, PAYMENT_FAILED and NEEDS_REVIEW hold
 * none, which is what makes every release and re-reservation exact. REFUNDED never restocks: an
 * admin corrects the stock by hand if the goods came back.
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
