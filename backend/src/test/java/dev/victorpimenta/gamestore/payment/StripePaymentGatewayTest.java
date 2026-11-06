package dev.victorpimenta.gamestore.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.victorpimenta.gamestore.payment.PaymentGateway.Line;
import dev.victorpimenta.gamestore.payment.PaymentGateway.PaymentRequest;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class StripePaymentGatewayTest {

  private static final String KEY = "sk_test_x";
  private static final String WEBHOOK_SECRET = "whsec_test_only";
  private static final Instant EXPIRES = Instant.parse("2026-11-06T22:35:00Z");

  private static StubStripeServer stripe;

  @BeforeAll
  static void start() throws Exception {
    stripe = new StubStripeServer();
  }

  @AfterAll
  static void stop() {
    stripe.stop();
  }

  @BeforeEach
  void reset() {
    stripe.reset();
  }

  private StripePaymentGateway gateway() {
    return new StripePaymentGateway(KEY, WEBHOOK_SECRET, stripe.baseUrl());
  }

  private static PaymentRequest request(UUID orderId) {
    return new PaymentRequest(
        orderId,
        "ada@example.com",
        "USD",
        List.of(new Line("Ember Circuit", 1500, 2), new Line("Paper Comet", 999, 1)),
        "https://shop.example.com/orders/1?checkout=success",
        "https://shop.example.com/cart?checkout=cancelled&orderId=1",
        EXPIRES);
  }

  private static Map<String, String> formFields(String body) {
    return Arrays.stream(body.split("&"))
        .map(pair -> pair.split("=", 2))
        .collect(
            Collectors.toMap(
                pair -> URLDecoder.decode(pair[0], StandardCharsets.UTF_8),
                pair -> URLDecoder.decode(pair[1], StandardCharsets.UTF_8)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "sk_live_x", "rk_live_x", "pk_test_x", "secret"})
  void refusesToStartWithAnythingButATestKeyWithoutEchoingIt(String key) {
    assertThatThrownBy(() -> new StripePaymentGateway(key, WEBHOOK_SECRET, stripe.baseUrl()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("STRIPE_SECRET_KEY")
        .hasMessageNotContaining("sk_live_x")
        .hasMessageNotContaining("rk_live_x");
  }

  @ParameterizedTest
  @ValueSource(strings = {"sk_test_x", "rk_test_x"})
  void acceptsTestKeys(String key) {
    assertThatCode(() -> new StripePaymentGateway(key, WEBHOOK_SECRET, stripe.baseUrl()))
        .doesNotThrowAnyException();
  }

  @Test
  void refusesToStartWithoutAWebhookSecret() {
    assertThatThrownBy(() -> new StripePaymentGateway(KEY, "", stripe.baseUrl()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("STRIPE_WEBHOOK_SECRET");
  }

  @Test
  void createsAHostedSessionFromServerSidePrices() {
    UUID orderId = UUID.randomUUID();

    PaymentGateway.PaymentSession session = gateway().createSession(request(orderId));

    assertThat(session.id()).isEqualTo("cs_test_stub");
    assertThat(session.url()).startsWith("https://checkout.stripe.com/");
    assertThat(gateway().mode()).isEqualTo("test");

    StubStripeServer.Recorded call = stripe.requests.get(0);
    assertThat(call.method()).isEqualTo("POST");
    assertThat(call.path()).isEqualTo("/v1/checkout/sessions");
    assertThat(call.authorization()).isEqualTo("Bearer " + KEY);
    assertThat(call.idempotencyKey()).isEqualTo("order-" + orderId);

    Map<String, String> form = formFields(call.body());
    assertThat(form)
        .containsEntry("mode", "payment")
        .containsEntry("client_reference_id", orderId.toString())
        .containsEntry("customer_email", "ada@example.com")
        .containsEntry("success_url", "https://shop.example.com/orders/1?checkout=success")
        .containsEntry("cancel_url", "https://shop.example.com/cart?checkout=cancelled&orderId=1")
        .containsEntry("expires_at", String.valueOf(EXPIRES.getEpochSecond()))
        .containsEntry("allowed_payment_method_types[0]", "card")
        .containsEntry("line_items[0][quantity]", "2")
        .containsEntry("line_items[0][price_data][unit_amount]", "1500")
        .containsEntry("line_items[0][price_data][currency]", "usd")
        .containsEntry("line_items[0][price_data][product_data][name]", "Ember Circuit")
        .containsEntry("line_items[1][price_data][unit_amount]", "999");
  }

  @Test
  void aRetrySendsIdenticalParametersBecauseStripeRejectsAReusedKeyOtherwise() {
    UUID orderId = UUID.randomUUID();

    gateway().createSession(request(orderId));
    gateway().createSession(request(orderId));

    assertThat(stripe.requests.get(1).body()).isEqualTo(stripe.requests.get(0).body());
    assertThat(stripe.requests.get(1).idempotencyKey()).isEqualTo(stripe.requests.get(0).idempotencyKey());
  }

  @Test
  void aLiveModeResponseIsRefusedEvenWithATestKey() {
    stripe.livemode = true;
    assertThatThrownBy(() -> gateway().createSession(request(UUID.randomUUID())))
        .isInstanceOf(PaymentGatewayException.class);
  }

  @Test
  void providerFailuresAreReportedAsGatewayExceptions() {
    stripe.status = 500;
    assertThatThrownBy(() -> gateway().createSession(request(UUID.randomUUID())))
        .isInstanceOf(PaymentGatewayException.class);
    assertThatThrownBy(() -> gateway().expireSession("cs_test_stub"))
        .isInstanceOf(PaymentGatewayException.class);
  }

  @Test
  void expiresASession() {
    gateway().expireSession("cs_test_stub");

    assertThat(stripe.requests.get(0).method()).isEqualTo("POST");
    assertThat(stripe.requests.get(0).path()).isEqualTo("/v1/checkout/sessions/cs_test_stub/expire");
  }
}
