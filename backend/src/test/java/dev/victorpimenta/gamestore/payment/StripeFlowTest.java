package dev.victorpimenta.gamestore.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import dev.victorpimenta.gamestore.IntegrationTest;
import dev.victorpimenta.gamestore.order.OrderService;
import dev.victorpimenta.gamestore.order.OrderStatus;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

/** The whole app in Stripe mode: real SDK and real signature checks, loopback instead of Stripe. */
@TestPropertySource(
    properties = {
      "app.payment.provider=stripe",
      "app.payment.stripe.secret-key=sk_test_x",
      "app.payment.stripe.webhook-secret=" + StripeFlowTest.WEBHOOK_SECRET
    })
class StripeFlowTest extends IntegrationTest {

  static final String WEBHOOK_SECRET = "whsec_test_only";
  private static final String WEBHOOK = "/api/v1/webhooks/stripe";
  // Not stopped: the cached Spring context keeps this base URL until the JVM exits.
  private static final StubStripeServer STRIPE;

  static {
    try {
      STRIPE = new StubStripeServer();
    } catch (Exception e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  @DynamicPropertySource
  static void stripeBase(DynamicPropertyRegistry registry) {
    registry.add("app.payment.stripe.api-base", STRIPE::baseUrl);
  }

  @Autowired OrderService orderService;

  private String customer;
  private UUID game;

  @BeforeEach
  void setUp() throws Exception {
    STRIPE.reset();
    customer = customerToken();
    game = insertProduct("game", 1000, 5);
  }

  private static String signature(String secret, long timestamp, String payload) throws Exception {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    byte[] digest = mac.doFinal((timestamp + "." + payload).getBytes(StandardCharsets.UTF_8));
    return "t=" + timestamp + ",v1=" + HexFormat.of().formatHex(digest);
  }

  private static String sessionEvent(
      String eventId, String type, Object orderRef, long amount, String paymentStatus, boolean livemode) {
    return """
        {"id":"%s","object":"event","type":"%s","livemode":%s,
         "data":{"object":{"id":"cs_test_stub","object":"checkout.session",
           "client_reference_id":"%s","amount_total":%d,"currency":"usd","payment_status":"%s"}}}
        """
        .formatted(eventId, type, livemode, orderRef, amount, paymentStatus);
  }

  private ResultActions deliver(String payload, String signatureHeader) throws Exception {
    var request = post(WEBHOOK).contentType(MediaType.APPLICATION_JSON).content(payload);
    if (signatureHeader != null) {
      request = request.header("Stripe-Signature", signatureHeader);
    }
    return mvc.perform(request);
  }

  private ResultActions deliverSigned(String payload) throws Exception {
    return deliver(payload, signature(WEBHOOK_SECRET, Instant.now().getEpochSecond(), payload));
  }

  private String completed(String eventId, UUID order, long amount) {
    return sessionEvent(eventId, "checkout.session.completed", order, amount, "paid", false);
  }

  private int eventRows() {
    return jdbc.sql("SELECT count(*) FROM payment_events").query(Integer.class).single();
  }

  @Test
  void checkoutOpensATestModeSessionOnce() throws Exception {
    addToCart(customer, game, 2);

    checkout(customer, "attempt-one", 2000)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.mode").value("test"))
        .andExpect(jsonPath("$.checkoutUrl").value("https://checkout.stripe.com/c/pay/cs_test_stub"));
    checkout(customer, "attempt-one", 2000).andExpect(status().isOk());

    assertThat(STRIPE.requests).hasSize(1);
    assertThat(java.net.URLDecoder.decode(STRIPE.requests.get(0).body(), StandardCharsets.UTF_8))
        .contains("[unit_amount]=1000");
  }

  @Test
  void whenTheProviderFailsTheOrderSurvivesAndAReplayRecovers() throws Exception {
    addToCart(customer, game, 2);
    STRIPE.status = 500;

    String body =
        checkout(customer, "attempt-one", 2000)
            .andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.code").value("PAYMENT_PROVIDER_ERROR"))
            .andExpect(jsonPath("$.orderId").isNotEmpty())
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID order = UUID.fromString(JsonPath.read(body, "$.orderId"));
    assertThat(statusOf(order)).isEqualTo("PENDING_PAYMENT");
    assertThat(stockOf(game)).isEqualTo(3);

    STRIPE.status = 200;
    checkout(customer, "attempt-one", 2000)
        .andExpect(status().isOk())
        .andExpect(header().string("Idempotency-Replayed", "true"))
        .andExpect(jsonPath("$.orderId").value(order.toString()))
        .andExpect(jsonPath("$.checkoutUrl").value("https://checkout.stripe.com/c/pay/cs_test_stub"));

    assertThat(stockOf(game)).isEqualTo(3);
  }

  private List<String> expireCalls() {
    return STRIPE.requests.stream()
        .map(StubStripeServer.Recorded::path)
        .filter(path -> path.endsWith("/expire"))
        .toList();
  }

  private UUID onlyOrderId() {
    return jdbc.sql("SELECT id FROM orders").query(UUID.class).single();
  }

  @Test
  void anOrderCancelledWhileItsSessionIsBeingCreatedCannotBePaid() throws Exception {
    addToCart(customer, game, 2);
    STRIPE.beforeSessionResponse =
        () -> orderService.transitionAsAdmin(onlyOrderId(), OrderStatus.CANCELLED);

    checkout(customer, "attempt-one", 2000)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("CANCELLED"))
        .andExpect(jsonPath("$.checkoutUrl").isEmpty());

    assertThat(expireCalls()).containsExactly("/v1/checkout/sessions/cs_test_stub/expire");
    assertThat(stockOf(game)).isEqualTo(5);
    assertThat(
            jdbc.sql("SELECT payment_session_id IS NULL FROM orders")
                .query(Boolean.class)
                .single())
        .isTrue();
  }

  @Test
  void onlyTheSessionAttachedFirstIsEverHandedOut() throws Exception {
    String winner = "https://checkout.stripe.com/c/pay/cs_test_winner";
    addToCart(customer, game, 2);
    STRIPE.beforeSessionResponse =
        () ->
            jdbc.sql("UPDATE orders SET payment_session_id = 'cs_test_winner', checkout_url = ?")
                .param(winner)
                .update();

    checkout(customer, "attempt-one", 2000)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.checkoutUrl").value(winner));

    assertThat(expireCalls()).containsExactly("/v1/checkout/sessions/cs_test_stub/expire");
  }

  @Test
  void aSignedCompletedEventPaysTheOrderAndAReplayChangesNothing() throws Exception {
    UUID order = placeOrder(customer, game, 2, 1000);
    String payload = completed("evt_1", order, 2000);

    deliverSigned(payload).andExpect(status().isOk());
    assertThat(statusOf(order)).isEqualTo("PAID");

    deliverSigned(payload).andExpect(status().isOk());
    assertThat(statusOf(order)).isEqualTo("PAID");
    assertThat(stockOf(game)).isEqualTo(3);
    assertThat(eventRows()).isEqualTo(1);
  }

  @Test
  void anUnsignedOrForgedEventIsRejectedWithNoEffect() throws Exception {
    UUID order = placeOrder(customer, game, 2, 1000);
    String payload = completed("evt_1", order, 2000);
    long now = Instant.now().getEpochSecond();

    deliver(payload, null)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_SIGNATURE"));
    deliver(payload, "t=1,v1=00").andExpect(status().isBadRequest());
    deliver(payload, "garbage").andExpect(status().isBadRequest());
    deliver(payload, signature("whsec_someone_else", now, payload)).andExpect(status().isBadRequest());
    // Signed for one payload, sent with another.
    deliver(completed("evt_2", order, 2000), signature(WEBHOOK_SECRET, now, payload))
        .andExpect(status().isBadRequest());
    deliver("{not json", "t=1,v1=00").andExpect(status().isBadRequest());

    assertThat(statusOf(order)).isEqualTo("PENDING_PAYMENT");
    assertThat(eventRows()).isZero();
  }

  @Test
  void aCapturedEventCannotBeReplayedAfterTheToleranceWindow() throws Exception {
    UUID order = placeOrder(customer, game, 2, 1000);
    String payload = completed("evt_1", order, 2000);
    long tenMinutesAgo = Instant.now().getEpochSecond() - 600;

    deliver(payload, signature(WEBHOOK_SECRET, tenMinutesAgo, payload))
        .andExpect(status().isBadRequest());

    assertThat(statusOf(order)).isEqualTo("PENDING_PAYMENT");
  }

  @Test
  void liveModeEventsAreRefusedEvenWhenSigned() throws Exception {
    UUID order = placeOrder(customer, game, 2, 1000);
    String payload = sessionEvent("evt_1", "checkout.session.completed", order, 2000, "paid", true);

    deliverSigned(payload)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("LIVE_MODE_REFUSED"));

    assertThat(statusOf(order)).isEqualTo("PENDING_PAYMENT");
  }

  @Test
  void aCompletedSessionThatIsNotPaidDoesNotPayTheOrder() throws Exception {
    UUID order = placeOrder(customer, game, 2, 1000);

    deliverSigned(sessionEvent("evt_1", "checkout.session.completed", order, 2000, "unpaid", false))
        .andExpect(status().isOk());

    assertThat(statusOf(order)).isEqualTo("PENDING_PAYMENT");
  }

  @Test
  void anAmountMismatchIsSentToReview() throws Exception {
    UUID order = placeOrder(customer, game, 2, 1000);

    deliverSigned(completed("evt_1", order, 1)).andExpect(status().isOk());

    assertThat(statusOf(order)).isEqualTo("NEEDS_REVIEW");
    assertThat(stockOf(game)).isEqualTo(5);
  }

  @Test
  void anExpiredSessionCancelsTheOrderAndReleasesTheStock() throws Exception {
    UUID order = placeOrder(customer, game, 2, 1000);

    deliverSigned(sessionEvent("evt_1", "checkout.session.expired", order, 2000, "unpaid", false))
        .andExpect(status().isOk());

    assertThat(statusOf(order)).isEqualTo("CANCELLED");
    assertThat(stockOf(game)).isEqualTo(5);
  }

  @Test
  void eventsThatAreNotOursAreAcknowledgedAndIgnored() throws Exception {
    UUID order = placeOrder(customer, game, 2, 1000);

    deliverSigned(sessionEvent("evt_1", "customer.created", order, 2000, "paid", false))
        .andExpect(status().isOk());
    deliverSigned(sessionEvent("evt_2", "checkout.session.completed", "not-a-uuid", 2000, "paid", false))
        .andExpect(status().isOk());
    deliverSigned(sessionEvent("evt_3", "checkout.session.completed", UUID.randomUUID(), 2000, "paid", false))
        .andExpect(status().isOk());

    assertThat(statusOf(order)).isEqualTo("PENDING_PAYMENT");
  }

  @Test
  void cancellingAlsoExpiresTheProviderSessionAndSurvivesItsFailure() throws Exception {
    UUID order = placeOrder(customer, game, 2, 1000);
    STRIPE.requests.clear();
    STRIPE.status = 500;

    mvc.perform(post("/api/v1/orders/" + order + "/cancel").header("Authorization", bearer(customer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"));

    assertThat(STRIPE.requests.get(0).path()).isEqualTo("/v1/checkout/sessions/cs_test_stub/expire");
    assertThat(stockOf(game)).isEqualTo(5);
  }

  @Test
  void aPaymentAfterCancelStillReachesTheOrder() throws Exception {
    UUID order = placeOrder(customer, game, 2, 1000);
    mvc.perform(post("/api/v1/orders/" + order + "/cancel").header("Authorization", bearer(customer)))
        .andExpect(status().isOk());

    deliverSigned(completed("evt_1", order, 2000)).andExpect(status().isOk());

    assertThat(statusOf(order)).isEqualTo("PAID");
    assertThat(stockOf(game)).isEqualTo(3);
  }

  @Test
  void theMockCheckoutDoesNotExistInStripeMode() throws Exception {
    mvc.perform(get("/api/v1/mock-checkout/cs_test_stub")).andExpect(status().isNotFound());
    mvc.perform(post("/api/v1/mock-checkout/cs_test_stub").param("outcome", "paid"))
        .andExpect(status().isNotFound());
  }
}
