package dev.victorpimenta.gamestore.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.victorpimenta.gamestore.IntegrationTest;
import org.junit.jupiter.api.Test;

class AdminBootstrapTest extends IntegrationTest {

  private void bootstrap(String email, String password) {
    new AdminBootstrap(email, password, users, passwordEncoder).run(null);
  }

  @Test
  void noConfiguredEmailCreatesNoAdmin() {
    bootstrap("", "");
    assertThat(users.count()).isZero();
  }

  @Test
  void createsTheConfiguredAdminOnce() {
    bootstrap("Root@Example.com", PASSWORD);
    AppUser admin = users.findByEmail("root@example.com").orElseThrow();
    assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
    assertThat(passwordEncoder.matches(PASSWORD, admin.getPasswordHash())).isTrue();

    bootstrap("root@example.com", "a-different-password");
    AppUser unchanged = users.findByEmail("root@example.com").orElseThrow();
    assertThat(passwordEncoder.matches(PASSWORD, unchanged.getPasswordHash())).isTrue();
  }

  @Test
  void refusesAWeakPasswordWithoutEchoingIt() {
    assertThatThrownBy(() -> bootstrap("root@example.com", "weak"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("APP_ADMIN_PASSWORD")
        .hasMessageNotContaining("weak");
  }
}
