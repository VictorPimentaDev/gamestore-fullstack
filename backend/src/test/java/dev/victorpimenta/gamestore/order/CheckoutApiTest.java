package dev.victorpimenta.gamestore.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import dev.victorpimenta.gamestore.IntegrationTest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;

class CheckoutApiTest extends IntegrationTest {

  private String customer;

  @BeforeEach
  void login() throws Exception {
    customer = customerToken();
  }

  private long orderCount() {
    return jdbc.sql("SELECT count(*) FROM orders").query(Long.class).single();
  }

  private void assertCartHasLines(String token, int lines) throws Exception {
    mvc.perform(get("/api/v1/cart").header("Authorization", bearer(token)))
        .andExpect(jsonPath("$.items.length()").value(lines));
  }

  @Test
  void checkoutReservesStockEmptiesTheCartAndStartsPayment() throws Exception {
    UUID a = insertProduct("a", 1500, 5);
    UUID b = insertProduct("b", 999, 1);
    addToCart(customer, a, 2);
    addToCart(customer, b, 1);

    checkout(customer, "attempt-one", 3999)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.orderId").isNotEmpty())
        .andExpect(jsonPath("$.status").value("PENDING_PAYMENT"))
        .andExpect(jsonPath("$.totalCents").value(3999))
        .andExpect(jsonPath("$.currency").value("USD"))
        .andExpect(jsonPath("$.mode").value("mock"))
        .andExpect(jsonPath("$.checkoutUrl", startsWith("/api/v1/mock-checkout/mock_")));

    assertThat(stockOf(a)).isEqualTo(3);
    assertThat(stockOf(b)).isZero();
    assertCartHasLines(customer, 0);
  }

  @Test
  void aTotalDifferentFromTheServerPriceIsRefusedWithoutSideEffects() throws Exception {
    UUID game = insertProduct("game", 1000, 5);
    addToCart(customer, game, 2);

    checkout(customer, "attempt-one", 1)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PRICE_CHANGED"))
        .andExpect(jsonPath("$.expectedTotalCents").value(1))
        .andExpect(jsonPath("$.currentTotalCents").value(2000));

    assertThat(stockOf(game)).isEqualTo(5);
    assertThat(orderCount()).isZero();
    assertCartHasLines(customer, 1);

    // The failed attempt did not consume the key.
    checkout(customer, "attempt-one", 2000).andExpect(status().isCreated());
  }

  @Test
  void aPriceChangeAfterTheCartWasShownIsCaught() throws Exception {
    UUID game = insertProduct("game", 1000, 5);
    addToCart(customer, game, 1);
    jdbc.sql("UPDATE products SET price_cents = 1100 WHERE id = ?").param(game).update();

    checkout(customer, "attempt-one", 1000)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PRICE_CHANGED"))
        .andExpect(jsonPath("$.currentTotalCents").value(1100));
  }

  @Test
  void stockIsAllOrNothing() throws Exception {
    UUID plenty = insertProduct("plenty", 1000, 5);
    UUID scarce = insertProduct("scarce", 1000, 3);
    addToCart(customer, plenty, 1);
    addToCart(customer, scarce, 3);
    jdbc.sql("UPDATE products SET stock = 2 WHERE id = ?").param(scarce).update();

    checkout(customer, "attempt-one", 4000)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("OUT_OF_STOCK"))
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].productId").value(scarce.toString()))
        .andExpect(jsonPath("$.items[0].requested").value(3))
        .andExpect(jsonPath("$.items[0].available").value(2));

    assertThat(stockOf(plenty)).isEqualTo(5);
    assertThat(stockOf(scarce)).isEqualTo(2);
    assertThat(orderCount()).isZero();
    assertCartHasLines(customer, 2);
  }

  @Test
  void aProductDeactivatedAfterEnteringTheCartCannotBeBought() throws Exception {
    UUID game = insertProduct("game", 1000, 5);
    addToCart(customer, game, 1);
    jdbc.sql("UPDATE products SET active = false WHERE id = ?").param(game).update();

    checkout(customer, "attempt-one", 1000)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("OUT_OF_STOCK"))
        .andExpect(jsonPath("$.items[0].available").value(0));
    assertThat(stockOf(game)).isEqualTo(5);
  }

  @Test
  void anEmptyCartCannotBeCheckedOut() throws Exception {
    checkout(customer, "attempt-one", 1000)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CART_EMPTY"));
  }

  @Test
  void requiresAuthentication() throws Exception {
    mvc.perform(
            post("/api/v1/checkout")
                .header("Idempotency-Key", "attempt-one")
                .contentType(MediaType.APPLICATION_JSON)
                .content(checkoutBody(1000)))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void theIdempotencyKeyIsRequired() throws Exception {
    addToCart(customer, insertProduct("game", 1000, 5), 1);
    mvc.perform(
            post("/api/v1/checkout")
                .header("Authorization", bearer(customer))
                .contentType(MediaType.APPLICATION_JSON)
                .content(checkoutBody(1000)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
    assertThat(orderCount()).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"short", "has spaces in it", "semi;colon;key"})
  void malformedIdempotencyKeysAreRefused(String key) throws Exception {
    addToCart(customer, insertProduct("game", 1000, 5), 1);
    checkout(customer, key, 1000)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
  }

  @Test
  void invalidCustomerDetailsAreRefused() throws Exception {
    addToCart(customer, insertProduct("game", 1000, 5), 1);
    mvc.perform(
            post("/api/v1/checkout")
                .header("Authorization", bearer(customer))
                .header("Idempotency-Key", "attempt-one")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"customerName":"","email":"nope",
                     "address":{"line1":"","city":"x","region":"x","postalCode":"x","country":"usa"},
                     "expectedTotalCents":0}
                    """))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[?(@.field == 'customerName')]").exists())
        .andExpect(jsonPath("$.errors[?(@.field == 'email')]").exists())
        .andExpect(jsonPath("$.errors[?(@.field == 'address.line1')]").exists())
        .andExpect(jsonPath("$.errors[?(@.field == 'address.country')]").exists())
        .andExpect(jsonPath("$.errors[?(@.field == 'expectedTotalCents')]").exists());
  }

  @Test
  void replayingTheSameKeyAndBodyReturnsTheSameOrderWithoutSideEffects() throws Exception {
    UUID game = insertProduct("game", 1000, 5);
    addToCart(customer, game, 2);

    String first =
        checkout(customer, "attempt-one", 2000)
            .andExpect(status().isCreated())
            .andExpect(header().doesNotExist("Idempotency-Replayed"))
            .andReturn()
            .getResponse()
            .getContentAsString();

    checkout(customer, "attempt-one", 2000)
        .andExpect(status().isOk())
        .andExpect(header().string("Idempotency-Replayed", "true"))
        .andExpect(jsonPath("$.orderId").value((String) JsonPath.read(first, "$.orderId")))
        .andExpect(jsonPath("$.checkoutUrl").value((String) JsonPath.read(first, "$.checkoutUrl")));

    assertThat(stockOf(game)).isEqualTo(3);
    assertThat(orderCount()).isEqualTo(1);
  }

  @Test
  void reusingAKeyWithADifferentBodyIsRefused() throws Exception {
    addToCart(customer, insertProduct("game", 1000, 5), 2);
    checkout(customer, "attempt-one", 2000).andExpect(status().isCreated());

    mvc.perform(
            post("/api/v1/checkout")
                .header("Authorization", bearer(customer))
                .header("Idempotency-Key", "attempt-one")
                .contentType(MediaType.APPLICATION_JSON)
                .content(checkoutBody(2000).replace("Ada Example", "Someone Else")))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
  }

  @Test
  void keysAreScopedPerCustomer() throws Exception {
    UUID game = insertProduct("game", 1000, 5);
    String other = customerToken();
    addToCart(customer, game, 1);
    addToCart(other, game, 1);

    String mine =
        checkout(customer, "attempt-one", 1000)
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    checkout(other, "attempt-one", 1000)
        .andExpect(status().isCreated())
        .andExpect(
            jsonPath("$.orderId")
                .value(org.hamcrest.Matchers.not((String) JsonPath.read(mine, "$.orderId"))));
    assertThat(stockOf(game)).isEqualTo(3);
  }

  private <T> List<T> runConcurrently(List<Callable<T>> tasks) throws Exception {
    try (ExecutorService pool = Executors.newFixedThreadPool(tasks.size())) {
      List<Future<T>> futures = pool.invokeAll(tasks);
      List<T> results = new ArrayList<>();
      for (Future<T> future : futures) {
        results.add(future.get());
      }
      return results;
    }
  }

  @Test
  void concurrentDuplicateSubmitsCreateExactlyOneOrder() throws Exception {
    UUID game = insertProduct("game", 1000, 10);
    addToCart(customer, game, 2);

    List<Callable<MockHttpServletResponse>> submits = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      submits.add(() -> checkout(customer, "double-click-key", 2000).andReturn().getResponse());
    }
    List<MockHttpServletResponse> responses = runConcurrently(submits);

    Set<String> orderIds = new HashSet<>();
    int created = 0;
    for (MockHttpServletResponse response : responses) {
      assertThat(response.getStatus()).isIn(200, 201);
      created += response.getStatus() == 201 ? 1 : 0;
      orderIds.add(JsonPath.read(response.getContentAsString(), "$.orderId"));
    }
    assertThat(created).isEqualTo(1);
    assertThat(orderIds).hasSize(1);
    assertThat(orderCount()).isEqualTo(1);
    assertThat(stockOf(game)).isEqualTo(8);
  }

  @Test
  void customersRacingForTheLastUnitsNeverOversell() throws Exception {
    UUID game = insertProduct("game", 1000, 10);
    int buyers = 8;
    List<String> tokens = new ArrayList<>();
    for (int i = 0; i < buyers; i++) {
      String token = customerToken();
      addToCart(token, game, 1);
      tokens.add(token);
    }
    jdbc.sql("UPDATE products SET stock = 3 WHERE id = ?").param(game).update();

    List<Callable<Integer>> attempts = new ArrayList<>();
    for (String token : tokens) {
      attempts.add(
          () ->
              checkout(token, UUID.randomUUID().toString(), 1000)
                  .andReturn()
                  .getResponse()
                  .getStatus());
    }
    List<Integer> statuses = runConcurrently(attempts);

    assertThat(statuses.stream().filter(s -> s == 201)).hasSize(3);
    assertThat(statuses.stream().filter(s -> s == 409)).hasSize(buyers - 3);
    assertThat(stockOf(game)).isZero();
    assertThat(orderCount()).isEqualTo(3);
  }

  @Test
  void opposingCartsDoNotDeadlock() throws Exception {
    List<UUID> games = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      games.add(insertProduct("game-" + i, 100, 100));
    }
    List<Callable<Integer>> attempts = new ArrayList<>();
    for (int buyer = 0; buyer < 8; buyer++) {
      String token = customerToken();
      List<UUID> order = new ArrayList<>(games);
      if (buyer % 2 == 0) {
        java.util.Collections.reverse(order);
      }
      for (UUID game : order) {
        addToCart(token, game, 1);
      }
      attempts.add(
          () -> checkout(token, UUID.randomUUID().toString(), 600).andReturn().getResponse().getStatus());
    }

    assertThat(runConcurrently(attempts)).containsOnly(201);
    assertThat(stockOf(games.get(0))).isEqualTo(92);
  }

  @Test
  void aCartOverTheLineCapCannotBeCheckedOut() throws Exception {
    UUID last = null;
    for (int i = 0; i < 51; i++) {
      last = insertProduct("game-" + i, 100, 5);
      addToCartBypassingTheCap(last);
    }

    checkout(customer, "attempt-one", 5100)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CART_TOO_LARGE"));

    assertThat(stockOf(last)).isEqualTo(5);
    assertThat(orderCount()).isZero();
  }

  /** A cancelled order restores its lines without checking the cap, which is how a cart gets here. */
  private void addToCartBypassingTheCap(UUID product) {
    jdbc.sql("INSERT INTO cart_items (user_id, product_id, quantity) SELECT id, ?, 1 FROM users")
        .param(product)
        .update();
  }

  @Test
  void orderIsReadableAfterCheckout() throws Exception {
    UUID game = insertProduct("game", 1000, 5);
    UUID orderId = placeOrder(customer, game, 2, 1000);
    mvc.perform(get("/api/v1/orders/" + orderId).header("Authorization", bearer(customer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.checkoutUrl", containsString("/mock-checkout/")));
  }
}
