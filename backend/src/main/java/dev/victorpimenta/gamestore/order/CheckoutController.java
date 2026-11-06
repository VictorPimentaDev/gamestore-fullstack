package dev.victorpimenta.gamestore.order;

import dev.victorpimenta.gamestore.auth.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/checkout")
class CheckoutController {

  record AddressRequest(
      @NotBlank @Size(max = 200) String line1,
      @NotBlank @Size(max = 100) String city,
      @NotNull @Size(max = 100) String region,
      @NotBlank @Size(max = 20) String postalCode,
      @NotNull @Pattern(regexp = "^[A-Z]{2}$") String country) {}

  record CheckoutRequest(
      @NotBlank @Size(max = 100) String customerName,
      @NotBlank @Email(regexp = ".+@.+\\..+") @Size(max = 254) String email,
      @NotNull @Valid AddressRequest address,
      @NotNull @Positive Long expectedTotalCents) {}

  record CheckoutResponse(
      UUID orderId,
      OrderStatus status,
      long totalCents,
      String currency,
      String checkoutUrl,
      String mode) {}

  private final CheckoutService checkouts;

  CheckoutController(CheckoutService checkouts) {
    this.checkouts = checkouts;
  }

  @PostMapping
  ResponseEntity<CheckoutResponse> checkout(
      Authentication authentication,
      @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
      @Valid @RequestBody CheckoutRequest request) {
    CheckoutService.Outcome outcome =
        checkouts.checkout(CurrentUser.id(authentication), idempotencyKey, request);
    OrderResponse order = outcome.order();
    CheckoutResponse body =
        new CheckoutResponse(
            order.id(),
            order.status(),
            order.totalCents(),
            order.currency(),
            outcome.checkoutUrl(),
            outcome.mode());
    return outcome.replayed()
        ? ResponseEntity.ok().header("Idempotency-Replayed", "true").body(body)
        : ResponseEntity.status(HttpStatus.CREATED).body(body);
  }
}
