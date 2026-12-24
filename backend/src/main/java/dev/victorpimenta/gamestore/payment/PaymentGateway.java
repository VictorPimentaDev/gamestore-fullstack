package dev.victorpimenta.gamestore.payment;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PaymentGateway {

  record Line(String title, int unitPriceCents, int quantity) {}

  record PaymentRequest(
      UUID orderId,
      String email,
      String currency,
      List<Line> lines,
      String successUrl,
      String cancelUrl,
      Instant expiresAt) {}

  record PaymentSession(String id, String url) {}

  /** May open another session when repeated for one order; only the caller decides which is used. */
  PaymentSession createSession(PaymentRequest request);

  void expireSession(String sessionId);

  /** Told to the frontend so the UI can say that no real money moves. */
  String mode();
}
