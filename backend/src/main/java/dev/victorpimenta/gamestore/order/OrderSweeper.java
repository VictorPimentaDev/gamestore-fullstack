package dev.victorpimenta.gamestore.order;

import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Safe on several instances: each order is re-checked under its row lock. */
@Component
class OrderSweeper {

  private final OrderService orders;

  OrderSweeper(OrderService orders) {
    this.orders = orders;
  }

  @Scheduled(
      initialDelayString = "${app.orders.sweep-interval}",
      fixedDelayString = "${app.orders.sweep-interval}")
  void sweep() {
    orders.expireOverdueOrders(Instant.now());
  }
}
