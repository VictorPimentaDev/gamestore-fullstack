package dev.victorpimenta.gamestore.common;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Secrets are checked by the classes that use them, so a rejected value is never echoed in a bind error. */
@Validated
@ConfigurationProperties("app")
public record AppProperties(
    @NotBlank String publicBaseUrl,
    @NotNull @Valid Jwt jwt,
    @NotNull @Valid Payment payment,
    @NotNull Admin admin,
    boolean demoSeed) {

  public record Jwt(String secret, @NotNull Duration ttl) {}

  public record Payment(@NotBlank String provider, @NotNull Stripe stripe) {}

  public record Stripe(String secretKey, String webhookSecret, @NotBlank String apiBase) {}

  public record Admin(String email, String password) {}
}
