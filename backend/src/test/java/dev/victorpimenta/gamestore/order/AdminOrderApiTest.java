package dev.victorpimenta.gamestore.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.victorpimenta.gamestore.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class AdminOrderApiTest extends IntegrationTest {

  private String admin;
  private String customer;
  private UUID game;

  @BeforeEach
  void login() throws Exception {
    admin = adminToken();
    customer = customerToken();
    game = insertProduct("game", 1000, 5);
  }

  private void setStatus(UUID orderId, String status) {
    jdbc.sql("UPDATE orders SET status = ? WHERE id = ?").params(status, orderId).update();
  }

  private ResultActions transition(String token, UUID orderId, String status) throws Exception {
    return mvc.perform(
        patch("/api/v1/admin/orders/" + orderId + "/status")
            .header("Authorization", bearer(token))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\":\"" + status + "\"}"));
  }

  @Test
  void listsEveryCustomersOrdersWithAStatusFilter() throws Exception {
    UUID pending = placeOrder(customer, game, 1, 1000);
    UUID paid = placeOrder(customerToken(), game, 1, 1000);
    setStatus(paid, "PAID");

    mvc.perform(get("/api/v1/admin/orders").header("Authorization", bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[0].email").value("ada@example.com"));
    mvc.perform(get("/api/v1/admin/orders?status=PAID").header("Authorization", bearer(admin)))
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].id").value(paid.toString()));
    mvc.perform(get("/api/v1/admin/orders?status=NOPE").header("Authorization", bearer(admin)))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/admin/orders/" + pending).header("Authorization", bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(1));
    mvc.perform(get("/api/v1/admin/orders/" + UUID.randomUUID()).header("Authorization", bearer(admin)))
        .andExpect(status().isNotFound());
  }

  @ParameterizedTest
  @CsvSource({
    "PAID,FULFILLED",
    "PAID,REFUNDED",
    "FULFILLED,REFUNDED",
    "NEEDS_REVIEW,REFUNDED",
  })
  void allowedTransitions(String from, String to) throws Exception {
    UUID orderId = placeOrder(customer, game, 1, 1000);
    setStatus(orderId, from);

    transition(admin, orderId, to)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value(to));
    assertThat(stockOf(game)).isEqualTo(4);
  }

  @ParameterizedTest
  @CsvSource({
    // An admin can never turn an unpaid order into a paid one.
    "PENDING_PAYMENT,PAID",
    "PENDING_PAYMENT,FULFILLED",
    "PENDING_PAYMENT,REFUNDED",
    "PAID,PENDING_PAYMENT",
    "PAID,CANCELLED",
    "FULFILLED,PAID",
    "CANCELLED,PAID",
    "CANCELLED,PENDING_PAYMENT",
    "PAYMENT_FAILED,PAID",
    "REFUNDED,PAID",
    "NEEDS_REVIEW,FULFILLED",
  })
  void illegalTransitionsAreRefused(String from, String to) throws Exception {
    UUID orderId = placeOrder(customer, game, 1, 1000);
    setStatus(orderId, from);

    transition(admin, orderId, to)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));
    assertThat(statusOf(orderId)).isEqualTo(from);
  }

  @Test
  void cancellingAPendingOrderReleasesItsStock() throws Exception {
    UUID orderId = placeOrder(customer, game, 2, 1000);

    transition(admin, orderId, "CANCELLED").andExpect(status().isOk());

    assertThat(stockOf(game)).isEqualTo(5);
    // This is not the customer backing out, so their cart is left alone.
    mvc.perform(get("/api/v1/cart").header("Authorization", bearer(customer)))
        .andExpect(jsonPath("$.items.length()").value(0));
  }

  @Test
  void approvingAReviewedOrderTakesItsStockAgain() throws Exception {
    UUID orderId = placeOrder(customer, game, 2, 1000);
    // NEEDS_REVIEW orders hold no stock.
    jdbc.sql("UPDATE products SET stock = stock + 2 WHERE id = ?").param(game).update();
    setStatus(orderId, "NEEDS_REVIEW");

    transition(admin, orderId, "PAID")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PAID"));

    assertThat(stockOf(game)).isEqualTo(3);
  }

  @Test
  void approvingAReviewedOrderFailsWhenTheStockIsGone() throws Exception {
    UUID orderId = placeOrder(customer, game, 2, 1000);
    jdbc.sql("UPDATE products SET stock = 1 WHERE id = ?").param(game).update();
    setStatus(orderId, "NEEDS_REVIEW");

    transition(admin, orderId, "PAID")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("OUT_OF_STOCK"))
        .andExpect(jsonPath("$.items[0].available").value(1));

    assertThat(statusOf(orderId)).isEqualTo("NEEDS_REVIEW");
    assertThat(stockOf(game)).isEqualTo(1);
  }

  @Test
  void customersCannotUseAdminOrderRoutes() throws Exception {
    UUID orderId = placeOrder(customer, game, 1, 1000);
    setStatus(orderId, "PAID");

    transition(customer, orderId, "FULFILLED").andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/admin/orders").header("Authorization", bearer(customer)))
        .andExpect(status().isForbidden());
    assertThat(statusOf(orderId)).isEqualTo("PAID");
  }
}
