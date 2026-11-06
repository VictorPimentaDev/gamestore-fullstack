package dev.victorpimenta.gamestore.auth;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class TokenServiceTest {

  @Test
  void refusesToStartWithAMissingOrShortSigningKeyWithoutEchoingIt() {
    assertThatThrownBy(() -> new TokenService("", Duration.ofHours(1)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("APP_JWT_SECRET");
    assertThatThrownBy(() -> new TokenService("too-short", Duration.ofHours(1)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageNotContaining("too-short");
  }
}
