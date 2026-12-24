package dev.victorpimenta.gamestore.payment;

import dev.victorpimenta.gamestore.order.OrderService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** Any failure after the signature check answers 5xx, which makes Stripe deliver the event again. */
@RestController
@ConditionalOnProperty(name = "app.payment.provider", havingValue = "stripe")
class StripeWebhookController {

  private final StripePaymentGateway stripe;
  private final OrderService orders;

  StripeWebhookController(StripePaymentGateway stripe, OrderService orders) {
    this.stripe = stripe;
    this.orders = orders;
  }

  @PostMapping("/api/v1/webhooks/stripe")
  void receive(
      @RequestBody String payload,
      @RequestHeader(name = "Stripe-Signature", required = false) String signature) {
    stripe.parseWebhook(payload, signature).ifPresent(orders::applyPaymentEvent);
  }
}
