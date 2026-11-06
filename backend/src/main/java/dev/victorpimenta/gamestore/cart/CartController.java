package dev.victorpimenta.gamestore.cart;

import dev.victorpimenta.gamestore.auth.CurrentUser;
import dev.victorpimenta.gamestore.cart.CartService.Cart;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/cart")
class CartController {

  record SetQuantityRequest(@NotNull @Min(1) @Max(CartService.MAX_QUANTITY) Integer quantity) {}

  private final CartService carts;

  CartController(CartService carts) {
    this.carts = carts;
  }

  @GetMapping
  Cart view(Authentication authentication) {
    return carts.view(CurrentUser.id(authentication));
  }

  @PutMapping("/items/{productId}")
  Cart setQuantity(
      Authentication authentication,
      @PathVariable UUID productId,
      @Valid @RequestBody SetQuantityRequest request) {
    return carts.setQuantity(CurrentUser.id(authentication), productId, request.quantity());
  }

  @DeleteMapping("/items/{productId}")
  Cart remove(Authentication authentication, @PathVariable UUID productId) {
    return carts.remove(CurrentUser.id(authentication), productId);
  }
}
