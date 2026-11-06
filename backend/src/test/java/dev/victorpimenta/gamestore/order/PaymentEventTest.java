package dev.victorpimenta.gamestore.order;

import static org.assertj.core.api.Assertions.assertThat;

import dev.victorpimenta.gamestore.IntegrationTest;
import dev.victorpimenta.gamestore.payment.PaymentEvent;
import dev.victorpimenta.gamestore.payment.PaymentEvent.Type;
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

class PaymentEventTest extends IntegrationTest {

  private static final int PRICE = 1000;

  @Autowired OrderService orderService;

  private UUID game;
  private UUID order;

  @BeforeEach
  void placeAnOrderForTwoUnits() throws Exception {
    game = insertProduct("game", PRICE, 5);
    order = placeOrder(customerToken(), game, 2, PRICE);
    assertThat(stockOf(game)).isEqualTo(3);
  }

  private static PaymentEvent paid(String id, UUID orderId, long amount) {
    return new PaymentEvent(id, Type.PAID, orderId, amount, "usd");
  }

  private void setStatus(String status) {
    jdbc.sql("UPDATE orders SET status = ? WHERE id = ?").params(status, order).update();
  }

  private int eventRows() {
    return jdbc.sql("SELECT count(*) FROM payment_events").query(Integer.class).single();
  }

  @Test
  void aMatchingPaymentCompletesTheOrderAndKeepsTheReservation() {
    orderService.applyPaymentEvent(paid("evt_1", order, 2000));

    assertThat(statusOf(order)).isEqualTo("PAID");
    assertThat(stockOf(game)).isEqualTo(3);
    assertThat(eventRows()).isEqualTo(1);
    assertThat(
            jdbc.sql("SELECT paid_at IS NOT NULL FROM orders WHERE id = ?")
                .param(order)
                .query(Boolean.class)
                .single())
        .isTrue();
  }

  @Test
  void replayingAnEventChangesNothing() {
    PaymentEvent expired = new PaymentEvent("evt_e", Type.EXPIRED, order, 0, "usd");
    orderService.applyPaymentEvent(expired);
    assertThat(stockOf(game)).isEqualTo(5);

    // A stray second copy must not release the stock twice.
    orderService.applyPaymentEvent(expired);
    orderService.applyPaymentEvent(expired);

    assertThat(stockOf(game)).isEqualTo(5);
    assertThat(eventRows()).isEqualTo(1);
  }

  @Test
  void anEventIdIsOnlyEverAppliedOnceEvenIfTheOrderWouldAcceptItAgain() {
    orderService.applyPaymentEvent(paid("evt_1", order, 2000));

    // Force a state that a fresh payment event would move, so that only the event id can stop it.
    setStatus("CANCELLED");
    orderService.applyPaymentEvent(paid("evt_1", order, 2000));

    assertThat(statusOf(order)).isEqualTo("CANCELLED");
    assertThat(eventRows()).isEqualTo(1);
  }

  @Test
  void concurrentDeliveriesOfOneEventApplyOnce() throws Exception {
    orderService.applyPaymentEvent(new PaymentEvent("evt_x", Type.EXPIRED, order, 0, "usd"));
    PaymentEvent late = paid("evt_race", order, 2000);

    List<Callable<Void>> deliveries = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      deliveries.add(
          () -> {
            orderService.applyPaymentEvent(late);
            return null;
          });
    }
    try (ExecutorService pool = Executors.newFixedThreadPool(deliveries.size())) {
      for (Future<Void> future : pool.invokeAll(deliveries)) {
        future.get();
      }
    }

    assertThat(statusOf(order)).isEqualTo("PAID");
    assertThat(stockOf(game)).isEqualTo(3);
    assertThat(eventRows()).isEqualTo(2);
  }

  @Test
  void aWrongAmountOrCurrencyIsNeverMarkedPaid() {
    orderService.applyPaymentEvent(paid("evt_low", order, 1));

    assertThat(statusOf(order)).isEqualTo("NEEDS_REVIEW");
    assertThat(stockOf(game)).isEqualTo(5);

    UUID other = placeOrder2();
    orderService.applyPaymentEvent(new PaymentEvent("evt_eur", Type.PAID, other, 1000, "eur"));
    assertThat(statusOf(other)).isEqualTo("NEEDS_REVIEW");
  }

  private UUID placeOrder2() {
    try {
      return placeOrder(customerToken(), game, 1, PRICE);
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  @Test
  void aPaymentAfterExpiryIsHonouredIfTheStockIsStillThere() {
    orderService.applyPaymentEvent(new PaymentEvent("evt_e", Type.EXPIRED, order, 0, "usd"));
    assertThat(statusOf(order)).isEqualTo("CANCELLED");
    assertThat(stockOf(game)).isEqualTo(5);

    orderService.applyPaymentEvent(paid("evt_late", order, 2000));

    assertThat(statusOf(order)).isEqualTo("PAID");
    assertThat(stockOf(game)).isEqualTo(3);
  }

  @Test
  void aPaymentAfterExpiryGoesToReviewWhenTheStockIsGoneAndNeverOversells() {
    orderService.applyPaymentEvent(new PaymentEvent("evt_e", Type.EXPIRED, order, 0, "usd"));
    jdbc.sql("UPDATE products SET stock = 1 WHERE id = ?").param(game).update();

    orderService.applyPaymentEvent(paid("evt_late", order, 2000));

    assertThat(statusOf(order)).isEqualTo("NEEDS_REVIEW");
    assertThat(stockOf(game)).isEqualTo(1);
  }

  @Test
  void aFailedPaymentReleasesTheStock() {
    orderService.applyPaymentEvent(new PaymentEvent("evt_f", Type.FAILED, order, 0, "usd"));

    assertThat(statusOf(order)).isEqualTo("PAYMENT_FAILED");
    assertThat(stockOf(game)).isEqualTo(5);
  }

  @Test
  void laterEventsCannotUndoACompletedOrder() {
    orderService.applyPaymentEvent(paid("evt_1", order, 2000));

    orderService.applyPaymentEvent(new PaymentEvent("evt_2", Type.EXPIRED, order, 0, "usd"));
    orderService.applyPaymentEvent(new PaymentEvent("evt_3", Type.FAILED, order, 0, "usd"));
    orderService.applyPaymentEvent(paid("evt_4", order, 2000));

    assertThat(statusOf(order)).isEqualTo("PAID");
    assertThat(stockOf(game)).isEqualTo(3);
  }

  @Test
  void eventsForAFulfilledOrRefundedOrderAreIgnored() {
    setStatus("REFUNDED");
    orderService.applyPaymentEvent(paid("evt_1", order, 2000));
    assertThat(statusOf(order)).isEqualTo("REFUNDED");
    assertThat(stockOf(game)).isEqualTo(3);
  }

  @Test
  void anEventForAnUnknownOrderIsRecordedAndIgnored() {
    orderService.applyPaymentEvent(paid("evt_ghost", UUID.randomUUID(), 2000));
    assertThat(eventRows()).isEqualTo(1);
    assertThat(statusOf(order)).isEqualTo("PENDING_PAYMENT");
  }
}
