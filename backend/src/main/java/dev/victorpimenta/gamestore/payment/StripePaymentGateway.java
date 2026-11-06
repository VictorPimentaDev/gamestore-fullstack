package dev.victorpimenta.gamestore.payment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stripe.StripeClient;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.checkout.Session;
import com.stripe.net.RequestOptions;
import com.stripe.net.Webhook;
import com.stripe.param.checkout.SessionCreateParams;
import com.stripe.param.checkout.SessionCreateParams.LineItem;
import com.stripe.param.checkout.SessionCreateParams.LineItem.PriceData;
import com.stripe.param.checkout.SessionCreateParams.LineItem.PriceData.ProductData;
import dev.victorpimenta.gamestore.common.ApiException;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Stripe Checkout, test mode only: live keys stop the application from starting, and live responses
 * and events are refused. Changing that needs a deliberate code change, not a configuration value.
 */
@Component
@ConditionalOnProperty(name = "app.payment.provider", havingValue = "stripe")
class StripePaymentGateway implements PaymentGateway {

  private static final ObjectMapper JSON = new ObjectMapper();

  private final StripeClient client;
  private final String webhookSecret;

  StripePaymentGateway(
      @Value("${app.payment.stripe.secret-key}") String secretKey,
      @Value("${app.payment.stripe.webhook-secret}") String webhookSecret,
      @Value("${app.payment.stripe.api-base}") String apiBase) {
    if (!secretKey.startsWith("sk_test_") && !secretKey.startsWith("rk_test_")) {
      throw new IllegalStateException(
          "STRIPE_SECRET_KEY must be a Stripe test-mode key (sk_test_... or rk_test_...)");
    }
    if (webhookSecret.isBlank()) {
      throw new IllegalStateException("STRIPE_WEBHOOK_SECRET is required with the stripe provider");
    }
    this.webhookSecret = webhookSecret;
    this.client =
        StripeClient.builder()
            .setApiKey(secretKey)
            .setApiBase(apiBase)
            .setConnectTimeout(5_000)
            .setReadTimeout(20_000)
            .setMaxNetworkRetries(2)
            .build();
  }

  @Override
  public PaymentSession createSession(PaymentRequest request) {
    SessionCreateParams.Builder params =
        SessionCreateParams.builder()
            .setMode(SessionCreateParams.Mode.PAYMENT)
            .addAllowedPaymentMethodType(SessionCreateParams.AllowedPaymentMethodType.CARD)
            .setClientReferenceId(request.orderId().toString())
            .setCustomerEmail(request.email())
            .setSuccessUrl(request.successUrl())
            .setCancelUrl(request.cancelUrl())
            .setExpiresAt(request.expiresAt().getEpochSecond());
    String currency = request.currency().toLowerCase(Locale.ROOT);
    for (Line line : request.lines()) {
      params.addLineItem(
          LineItem.builder()
              .setQuantity((long) line.quantity())
              .setPriceData(
                  PriceData.builder()
                      .setCurrency(currency)
                      .setUnitAmount((long) line.unitPriceCents())
                      .setProductData(ProductData.builder().setName(line.title()).build())
                      .build())
              .build());
    }
    // One order, one session. Stripe rejects a reused key whose parameters differ, so everything
    // above must be a pure function of the order.
    RequestOptions options =
        RequestOptions.builder().setIdempotencyKey("order-" + request.orderId()).build();
    Session session;
    try {
      session = client.v1().checkout().sessions().create(params.build(), options);
    } catch (StripeException e) {
      throw new PaymentGatewayException("Stripe refused to create a checkout session", e);
    }
    if (Boolean.TRUE.equals(session.getLivemode())) {
      throw new PaymentGatewayException("Stripe answered in live mode; only test mode is allowed");
    }
    return new PaymentSession(session.getId(), session.getUrl());
  }

  @Override
  public void expireSession(String sessionId) {
    try {
      client.v1().checkout().sessions().expire(sessionId);
    } catch (StripeException e) {
      throw new PaymentGatewayException("Stripe refused to expire a checkout session", e);
    }
  }

  @Override
  public String mode() {
    return "test";
  }

  /**
   * Verifies the signature and its 5-minute timestamp window before reading anything. Returns empty
   * for events this store does not act on. The payload is read as plain JSON because the typed SDK
   * model comes back empty whenever the webhook's API version differs from the SDK's.
   */
  Optional<PaymentEvent> parseWebhook(String payload, String signatureHeader) {
    if (signatureHeader == null) {
      throw invalidSignature();
    }
    try {
      Webhook.Signature.verifyHeader(payload, signatureHeader, webhookSecret, Webhook.DEFAULT_TOLERANCE);
    } catch (SignatureVerificationException e) {
      throw invalidSignature();
    }
    JsonNode event;
    try {
      event = JSON.readTree(payload);
    } catch (JsonProcessingException e) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PAYLOAD", "The event is not valid JSON");
    }
    if (event.path("livemode").asBoolean(false)) {
      throw new ApiException(
          HttpStatus.BAD_REQUEST, "LIVE_MODE_REFUSED", "This store only accepts test-mode events");
    }
    JsonNode session = event.path("data").path("object");
    return typeOf(event.path("type").asText(), session)
        .flatMap(
            type ->
                orderIdOf(session)
                    .map(
                        orderId ->
                            new PaymentEvent(
                                event.path("id").asText(),
                                type,
                                orderId,
                                session.path("amount_total").asLong(),
                                session.path("currency").asText(""))));
  }

  // ponytail: sessions are card-only, so the async_payment_* events cannot fire; add them with any delayed method.
  private static Optional<PaymentEvent.Type> typeOf(String eventType, JsonNode session) {
    return switch (eventType) {
      case "checkout.session.completed" ->
          "paid".equals(session.path("payment_status").asText())
              ? Optional.of(PaymentEvent.Type.PAID)
              : Optional.empty();
      case "checkout.session.expired" -> Optional.of(PaymentEvent.Type.EXPIRED);
      default -> Optional.empty();
    };
  }

  private static Optional<UUID> orderIdOf(JsonNode session) {
    try {
      return Optional.of(UUID.fromString(session.path("client_reference_id").asText()));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  private static ApiException invalidSignature() {
    return new ApiException(
        HttpStatus.BAD_REQUEST, "INVALID_SIGNATURE", "The event signature could not be verified");
  }
}
