package dev.victorpimenta.gamestore.payment;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Stands in for the provider in local demos. Whoever holds the session URL can "pay" for free. */
@Component
@ConditionalOnProperty(name = "app.payment.provider", havingValue = "mock")
class MockPaymentGateway implements PaymentGateway {

  MockPaymentGateway() {
    LoggerFactory.getLogger(MockPaymentGateway.class)
        .warn("Mock payments are on: orders can be paid for free. Local demos only.");
  }

  @Override
  public PaymentSession createSession(PaymentRequest request) {
    // The random id doubles as the capability that lets the browser open the mock page.
    String id = "mock_" + UUID.randomUUID();
    return new PaymentSession(id, "/api/v1/mock-checkout/" + id);
  }

  @Override
  public void expireSession(String sessionId) {
    // Nothing is held outside this application.
  }

  @Override
  public String mode() {
    return "mock";
  }
}
