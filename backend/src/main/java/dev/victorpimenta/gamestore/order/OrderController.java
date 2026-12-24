package dev.victorpimenta.gamestore.order;

import dev.victorpimenta.gamestore.auth.CurrentUser;
import dev.victorpimenta.gamestore.common.PageResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/orders")
class OrderController {

  private final OrderService orders;

  OrderController(OrderService orders) {
    this.orders = orders;
  }

  @GetMapping
  PageResponse<OrderResponse.Summary> list(
      Authentication authentication,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
    return orders.listOwn(CurrentUser.id(authentication), page, size);
  }

  @GetMapping("/{id}")
  OrderResponse get(Authentication authentication, @PathVariable UUID id) {
    return orders.getOwn(CurrentUser.id(authentication), id);
  }

  @PostMapping("/{id}/cancel")
  OrderResponse cancel(Authentication authentication, @PathVariable UUID id) {
    return orders.cancelOwn(CurrentUser.id(authentication), id);
  }
}
