package dev.victorpimenta.gamestore.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import dev.victorpimenta.gamestore.IntegrationTest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class OrderApiTest extends IntegrationTest {

  @Autowired OrderService orderService;

  private String customer;

  @BeforeEach
  void login() throws Exception {
    customer = customerToken();
  }

  private ResultActions getOrder(String token, UUID id) throws Exception {
    return mvc.perform(get("/api/v1/orders/" + id).header("Authorization", bearer(token)));
  }

  private ResultActions cancel(String token, UUID id) throws Exception {
    return mvc.perform(post("/api/v1/orders/" + id + "/cancel").header("Authorization", bearer(token)));
  }

  private void setStatus(UUID orderId, String status) {
    jdbc.sql("UPDATE orders SET status = ? WHERE id = ?").params(status, orderId).update();
  }

  private void setOverdue(UUID orderId) {
    jdbc.sql("UPDATE orders SET expires_at = now() - interval '1 minute' WHERE id = ?")
        .param(orderId)
        .update();
  }

  @Test
  void orderShapeMatchesTheContract() throws Exception {
    UUID game = insertProduct("game", 1000, 5);
    UUID orderId = placeOrder(customer, game, 2, 1000);

    getOrder(customer, orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(orderId.toString()))
        .andExpect(jsonPath("$.status").value("PENDING_PAYMENT"))
        .andExpect(jsonPath("$.totalCents").value(2000))
        .andExpect(jsonPath("$.currency").value("USD"))
        .andExpect(jsonPath("$.createdAt").isNotEmpty())
        .andExpect(jsonPath("$.expiresAt").isNotEmpty())
        .andExpect(jsonPath("$.itemCount").value(2))
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].productId").value(game.toString()))
        .andExpect(jsonPath("$.items[0].title").value("game"))
        .andExpect(jsonPath("$.items[0].quantity").value(2))
        .andExpect(jsonPath("$.items[0].unitPriceCents").value(1000))
        .andExpect(jsonPath("$.items[0].lineTotalCents").value(2000))
        .andExpect(jsonPath("$.customerName").value("Ada Example"))
        .andExpect(jsonPath("$.email").value("ada@example.com"))
        .andExpect(jsonPath("$.address.line1").value("1 Example St"))
        .andExpect(jsonPath("$.address.city").value("Springfield"))
        .andExpect(jsonPath("$.address.region").value("IL"))
        .andExpect(jsonPath("$.address.postalCode").value("62701"))
        .andExpect(jsonPath("$.address.country").value("US"));
  }

  @Test
  void historyListsOnlyYourOwnOrdersNewestFirst() throws Exception {
    UUID game = insertProduct("game", 1000, 10);
    UUID first = placeOrder(customer, game, 1, 1000);
    UUID second = placeOrder(customer, game, 2, 1000);
    String other = customerToken();
    placeOrder(other, game, 1, 1000);

    mvc.perform(get("/api/v1/orders").header("Authorization", bearer(customer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[*].id", contains(second.toString(), first.toString())))
        .andExpect(jsonPath("$.content[0].itemCount").value(2))
        .andExpect(jsonPath("$.content[0].totalCents").value(2000));
    mvc.perform(get("/api/v1/orders?size=101").header("Authorization", bearer(customer)))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/orders")).andExpect(status().isUnauthorized());
  }

  @Test
  void someoneElsesOrderLooksLikeItDoesNotExist() throws Exception {
    UUID orderId = placeOrder(customer, insertProduct("game", 1000, 5), 1, 1000);
    String other = customerToken();

    getOrder(other, orderId)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    cancel(other, orderId).andExpect(status().isNotFound());
    assertThat(statusOf(orderId)).isEqualTo("PENDING_PAYMENT");
  }

  @Test
  void anOrderKeepsTheTitleAndPriceItWasBoughtAt() throws Exception {
    UUID game = insertProduct("game", 1000, 5);
    UUID orderId = placeOrder(customer, game, 1, 1000);

    jdbc.sql("UPDATE products SET price_cents = 9999, title = 'Renamed' WHERE id = ?")
        .param(game)
        .update();

    getOrder(customer, orderId)
        .andExpect(jsonPath("$.totalCents").value(1000))
        .andExpect(jsonPath("$.items[0].title").value("game"))
        .andExpect(jsonPath("$.items[0].unitPriceCents").value(1000));
  }

  @Test
  void cancellingReleasesStockAndRestoresTheCartExactlyOnce() throws Exception {
    UUID game = insertProduct("game", 1000, 5);
    UUID orderId = placeOrder(customer, game, 2, 1000);
    assertThat(stockOf(game)).isEqualTo(3);

    for (int attempt = 0; attempt < 2; attempt++) {
      cancel(customer, orderId)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.status").value("CANCELLED"))
          .andExpect(jsonPath("$.checkoutUrl").isEmpty());
    }

    assertThat(stockOf(game)).isEqualTo(5);
    mvc.perform(get("/api/v1/cart").header("Authorization", bearer(customer)))
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].quantity").value(2));
  }

  @Test
  void concurrentCancelsReleaseStockExactlyOnce() throws Exception {
    UUID game = insertProduct("game", 1000, 5);
    UUID orderId = placeOrder(customer, game, 2, 1000);

    List<Callable<Integer>> cancels = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      cancels.add(() -> cancel(customer, orderId).andReturn().getResponse().getStatus());
    }
    try (ExecutorService pool = Executors.newFixedThreadPool(cancels.size())) {
      for (Future<Integer> result : pool.invokeAll(cancels)) {
        assertThat(result.get()).isEqualTo(200);
      }
    }

    assertThat(stockOf(game)).isEqualTo(5);
    mvc.perform(get("/api/v1/cart").header("Authorization", bearer(customer)))
        .andExpect(jsonPath("$.items[0].quantity").value(2));
  }

  @Test
  void cancellingWhileCheckingOutTheSameProductDoesNotDeadlock() throws Exception {
    List<UUID> games = new ArrayList<>();
    for (int i = 0; i < 4; i++) {
      games.add(insertProduct("game-" + i, 100, 1000));
    }
    for (int round = 0; round < 15; round++) {
      List<UUID> pending = new ArrayList<>();
      for (int i = 0; i < 2; i++) {
        for (UUID game : games) {
          addToCart(customer, game, 1);
        }
        String body =
            checkout(customer, UUID.randomUUID().toString(), 400)
                .andReturn()
                .getResponse()
                .getContentAsString();
        pending.add(UUID.fromString(JsonPath.read(body, "$.orderId")));
      }
      for (UUID game : games) {
        addToCart(customer, game, 1);
      }

      List<Callable<Integer>> racers = new ArrayList<>();
      for (UUID orderId : pending) {
        racers.add(() -> cancel(customer, orderId).andReturn().getResponse().getStatus());
      }
      racers.add(
          () ->
              checkout(customer, UUID.randomUUID().toString(), 400)
                  .andReturn()
                  .getResponse()
                  .getStatus());
      try (ExecutorService pool = Executors.newFixedThreadPool(racers.size())) {
        for (Future<Integer> result : pool.invokeAll(racers)) {
          // A checkout may legitimately lose to a cancel that changed the cart (409), never 500.
          assertThat(result.get()).isLessThan(500);
        }
      }
    }
  }

  @Test
  void addingToTheCartWhileCancellingDoesNotDeadlock() throws Exception {
    UUID game = insertProduct("game", 100, 1000);
    for (int round = 0; round < 30; round++) {
      UUID orderId = placeOrder(customer, game, 1, 100);

      List<Callable<Integer>> racers =
          List.of(
              () -> cancel(customer, orderId).andReturn().getResponse().getStatus(),
              () ->
                  mvc.perform(
                          put("/api/v1/cart/items/" + game)
                              .header("Authorization", bearer(customer))
                              .contentType(MediaType.APPLICATION_JSON)
                              .content("{\"quantity\":1}"))
                      .andReturn()
                      .getResponse()
                      .getStatus());
      try (ExecutorService pool = Executors.newFixedThreadPool(racers.size())) {
        for (Future<Integer> result : pool.invokeAll(racers)) {
          assertThat(result.get()).isEqualTo(200);
        }
      }
    }
  }

  @Test
  void restoringTheCartRespectsTheQuantityCap() throws Exception {
    UUID game = insertProduct("game", 1000, 50);
    UUID orderId = placeOrder(customer, game, 15, 1000);
    addToCart(customer, game, 15);

    cancel(customer, orderId).andExpect(status().isOk());

    mvc.perform(get("/api/v1/cart").header("Authorization", bearer(customer)))
        .andExpect(jsonPath("$.items[0].quantity").value(20));
  }

  @Test
  void aPaidOrderCannotBeCancelledByTheCustomer() throws Exception {
    UUID game = insertProduct("game", 1000, 5);
    UUID orderId = placeOrder(customer, game, 1, 1000);
    setStatus(orderId, "PAID");

    cancel(customer, orderId)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));
    assertThat(stockOf(game)).isEqualTo(4);
  }

  @Test
  void aCheckoutUrlIsOnlyOfferedWhilePaymentIsPending() throws Exception {
    UUID game = insertProduct("game", 1000, 5);
    UUID orderId = placeOrder(customer, game, 1, 1000);
    setStatus(orderId, "PAID");

    getOrder(customer, orderId).andExpect(jsonPath("$.checkoutUrl").isEmpty());
  }

  @Test
  void overdueOrdersAreCancelledAndReleaseStockOnce() throws Exception {
    UUID game = insertProduct("game", 1000, 5);
    UUID overdue = placeOrder(customer, game, 2, 1000);
    UUID current = placeOrder(customer, game, 1, 1000);
    UUID paid = placeOrder(customer, game, 1, 1000);
    setStatus(paid, "PAID");
    setOverdue(overdue);
    setOverdue(paid);
    assertThat(stockOf(game)).isEqualTo(1);

    orderService.expireOverdueOrders(Instant.now());
    orderService.expireOverdueOrders(Instant.now());

    assertThat(statusOf(overdue)).isEqualTo("CANCELLED");
    assertThat(statusOf(current)).isEqualTo("PENDING_PAYMENT");
    assertThat(statusOf(paid)).isEqualTo("PAID");
    assertThat(stockOf(game)).isEqualTo(3);
    // Nobody is looking at the cart of an abandoned checkout, so it stays as it is.
    mvc.perform(get("/api/v1/cart").header("Authorization", bearer(customer)))
        .andExpect(jsonPath("$.items.length()").value(0));
  }
}
