package dev.victorpimenta.gamestore.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.victorpimenta.gamestore.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class MockCheckoutTest extends IntegrationTest {

  private UUID game;
  private UUID order;
  private String page;

  @BeforeEach
  void placeOrder() throws Exception {
    game = insertProduct("game", 1999, 5);
    order = placeOrder(customerToken(), game, 1, 1999);
    page =
        jdbc.sql("SELECT checkout_url FROM orders WHERE id = ?")
            .param(order)
            .query(String.class)
            .single();
  }

  private ResultActions simulate(String outcome) throws Exception {
    return mvc.perform(
        post(page).contentType(MediaType.APPLICATION_FORM_URLENCODED).param("outcome", outcome));
  }

  @Test
  void pageSaysThatNoPaymentIsTakenAndLocksDownTheBrowser() throws Exception {
    mvc.perform(get(page))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
        .andExpect(content().string(containsString("No payment is taken")))
        .andExpect(content().string(containsString("19.99 USD")))
        .andExpect(content().string(containsString("Simulate successful payment")))
        .andExpect(
            content()
                .string(
                    containsString("http://localhost:5173/cart?checkout=cancelled&amp;orderId=" + order)))
        .andExpect(header().string("Content-Security-Policy", containsString("default-src 'none'")));
  }

  @Test
  void simulatingSuccessPaysTheOrderAndReturnsToTheOrderPage() throws Exception {
    simulate("paid")
        .andExpect(status().isSeeOther())
        .andExpect(header().string("Location", "http://localhost:5173/orders/" + order + "?checkout=success"));

    assertThat(statusOf(order)).isEqualTo("PAID");
    assertThat(stockOf(game)).isEqualTo(4);
  }

  @Test
  void simulatingFailureReleasesTheStock() throws Exception {
    simulate("failed")
        .andExpect(status().isSeeOther())
        .andExpect(header().string("Location", "http://localhost:5173/orders/" + order + "?checkout=failed"));

    assertThat(statusOf(order)).isEqualTo("PAYMENT_FAILED");
    assertThat(stockOf(game)).isEqualTo(5);
  }

  @Test
  void repeatingTheSubmitIsHarmlessAndTheClosedPageOffersNoActions() throws Exception {
    simulate("paid").andExpect(status().isSeeOther());
    simulate("paid").andExpect(status().isSeeOther());

    assertThat(stockOf(game)).isEqualTo(4);
    mvc.perform(get(page))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("This checkout is closed")))
        .andExpect(content().string(not(containsString("<form"))));
  }

  @Test
  void unknownSessionsAndOutcomesAreRefused() throws Exception {
    mvc.perform(get("/api/v1/mock-checkout/mock_nope")).andExpect(status().isNotFound());
    mvc.perform(post("/api/v1/mock-checkout/mock_nope").param("outcome", "paid"))
        .andExpect(status().isNotFound());
    simulate("free").andExpect(status().isBadRequest());
    assertThat(statusOf(order)).isEqualTo("PENDING_PAYMENT");
  }

  @Test
  void theStripeWebhookRouteDoesNotExistInMockMode() throws Exception {
    mvc.perform(post("/api/v1/webhooks/stripe").contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isNotFound());
  }
}
