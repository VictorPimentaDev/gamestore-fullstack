package dev.victorpimenta.gamestore.order;

import dev.victorpimenta.gamestore.common.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Access is limited to admins by the URL rule in SecurityConfig. */
@RestController
@RequestMapping("/api/v1/admin/orders")
class AdminOrderController {

  record StatusRequest(@NotNull OrderStatus status) {}

  private final OrderService orders;

  AdminOrderController(OrderService orders) {
    this.orders = orders;
  }

  @GetMapping
  PageResponse<OrderResponse.Summary> list(
      @RequestParam(required = false) OrderStatus status,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
    return orders.listAll(status, page, size);
  }

  @GetMapping("/{id}")
  OrderResponse get(@PathVariable UUID id) {
    return orders.get(id);
  }

  @PatchMapping("/{id}/status")
  OrderResponse transition(@PathVariable UUID id, @Valid @RequestBody StatusRequest request) {
    return orders.transitionAsAdmin(id, request.status());
  }
}
