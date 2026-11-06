package dev.victorpimenta.gamestore.cart;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.victorpimenta.gamestore.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class CartApiTest extends IntegrationTest {

  private static final String CART = "/api/v1/cart";

  private String customer;

  @BeforeEach
  void login() throws Exception {
    customer = customerToken();
  }

  private ResultActions set(String token, UUID productId, Object quantity) throws Exception {
    return mvc.perform(
        put(CART + "/items/" + productId)
            .header("Authorization", bearer(token))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"quantity\":" + quantity + "}"));
  }

  private ResultActions view(String token) throws Exception {
    return mvc.perform(get(CART).header("Authorization", bearer(token)));
  }

  @Test
  void requiresAuthentication() throws Exception {
    mvc.perform(get(CART)).andExpect(status().isUnauthorized());
  }

  @Test
  void startsEmpty() throws Exception {
    view(customer)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(0))
        .andExpect(jsonPath("$.subtotalCents").value(0))
        .andExpect(jsonPath("$.currency").value("USD"));
  }

  @Test
  void addingALineReturnsTheContractShapeAndTotalsFromServerPrices() throws Exception {
    UUID game = insertProduct("game", 1500, 5);
    UUID other = insertProduct("other", 999, 1);

    set(customer, game, 2).andExpect(status().isOk()).andExpect(jsonPath("$.subtotalCents").value(3000));
    set(customer, other, 1)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.items[0].productId").value(game.toString()))
        .andExpect(jsonPath("$.items[0].slug").value("game"))
        .andExpect(jsonPath("$.items[0].title").value("game"))
        .andExpect(jsonPath("$.items[0].coverUrl").isEmpty())
        .andExpect(jsonPath("$.items[0].quantity").value(2))
        .andExpect(jsonPath("$.items[0].unitPriceCents").value(1500))
        .andExpect(jsonPath("$.items[0].lineTotalCents").value(3000))
        .andExpect(jsonPath("$.items[0].availableStock").value(5))
        .andExpect(jsonPath("$.subtotalCents").value(3999));
  }

  @Test
  void putSetsTheAbsoluteQuantity() throws Exception {
    UUID game = insertProduct("game", 1000, 10);
    set(customer, game, 3).andExpect(status().isOk());
    set(customer, game, 1)
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].quantity").value(1));
  }

  @Test
  void quantityOverStockIsRefusedAndLeavesTheCartAlone() throws Exception {
    UUID game = insertProduct("game", 1000, 2);
    set(customer, game, 1).andExpect(status().isOk());

    set(customer, game, 3)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("OUT_OF_STOCK"))
        .andExpect(jsonPath("$.items[0].productId").value(game.toString()))
        .andExpect(jsonPath("$.items[0].title").value("game"))
        .andExpect(jsonPath("$.items[0].requested").value(3))
        .andExpect(jsonPath("$.items[0].available").value(2));

    view(customer).andExpect(jsonPath("$.items[0].quantity").value(1));
  }

  @ParameterizedTest
  @ValueSource(strings = {"0", "-1", "21", "null", "\"many\""})
  void invalidQuantityIsRefused(String quantity) throws Exception {
    set(customer, insertProduct("game", 1000, 100), quantity).andExpect(status().isBadRequest());
  }

  @Test
  void unknownOrInactiveProductCannotBeAdded() throws Exception {
    set(customer, UUID.randomUUID(), 1)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    UUID hidden = insertProduct("hidden", "hidden", "RPG", "PC", 1000, 5, false);
    set(customer, hidden, 1).andExpect(status().isNotFound());
  }

  @Test
  void deleteRemovesTheLineAndToleratesAbsentLines() throws Exception {
    UUID game = insertProduct("game", 1000, 5);
    set(customer, game, 1).andExpect(status().isOk());

    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(delete(CART + "/items/" + game).header("Authorization", bearer(customer)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.items.length()").value(0));
    }
  }

  @Test
  void cartsAreIsolatedBetweenCustomers() throws Exception {
    UUID game = insertProduct("game", 1000, 5);
    set(customer, game, 2).andExpect(status().isOk());

    String other = customerToken();
    view(other).andExpect(jsonPath("$.items.length()").value(0));
    mvc.perform(delete(CART + "/items/" + game).header("Authorization", bearer(other)))
        .andExpect(status().isOk());
    view(customer).andExpect(jsonPath("$.items[*].quantity", contains(2)));
  }

  @Test
  void viewReflectsCurrentPricesAndDeactivatedProducts() throws Exception {
    UUID game = insertProduct("game", 1000, 5);
    set(customer, game, 2).andExpect(status().isOk());

    jdbc.sql("UPDATE products SET price_cents = 1200, active = false WHERE id = ?").param(game).update();

    view(customer)
        .andExpect(jsonPath("$.items[0].unitPriceCents").value(1200))
        .andExpect(jsonPath("$.items[0].availableStock").value(0))
        .andExpect(jsonPath("$.subtotalCents").value(2400));
  }

  @Test
  void cartIsCappedAtFiftyLinesButExistingLinesStayEditable() throws Exception {
    UUID first = null;
    for (int i = 0; i < 50; i++) {
      UUID product = insertProduct("game-" + i, 100, 5);
      first = first == null ? product : first;
      jdbc.sql(
              """
              INSERT INTO cart_items (user_id, product_id, quantity)
              SELECT id, ?, 1 FROM users
              """)
          .param(product)
          .update();
    }

    set(customer, insertProduct("one-too-many", 100, 5), 1)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CART_TOO_LARGE"));
    set(customer, first, 2).andExpect(status().isOk());
  }
}
