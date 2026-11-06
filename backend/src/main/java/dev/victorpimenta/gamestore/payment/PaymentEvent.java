package dev.victorpimenta.gamestore.payment;

import java.util.UUID;

/** A fact reported by the payment provider. {@code id} is unique per event, across replays. */
public record PaymentEvent(String id, Type type, UUID orderId, long amountCents, String currency) {

  public enum Type {
    PAID,
    FAILED,
    EXPIRED
  }
}
