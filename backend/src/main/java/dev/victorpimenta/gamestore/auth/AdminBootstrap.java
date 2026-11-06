package dev.victorpimenta.gamestore.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** The API can only create customers, so the first admin comes from the environment. */
@Component
class AdminBootstrap implements ApplicationRunner {

  private final String email;
  private final String password;
  private final UserRepository users;
  private final PasswordEncoder passwordEncoder;

  AdminBootstrap(
      @Value("${app.admin.email}") String email,
      @Value("${app.admin.password}") String password,
      UserRepository users,
      PasswordEncoder passwordEncoder) {
    this.email = email;
    this.password = password;
    this.users = users;
    this.passwordEncoder = passwordEncoder;
  }

  @Override
  public void run(ApplicationArguments args) {
    if (email.isBlank() || users.findByEmail(AppUser.normalizeEmail(email)).isPresent()) {
      return;
    }
    if (!AppUser.isAcceptablePassword(password)) {
      throw new IllegalStateException(
          "APP_ADMIN_PASSWORD must be at least "
              + AppUser.MIN_PASSWORD_LENGTH
              + " characters and at most 72 bytes");
    }
    users.save(new AppUser("Administrator", email, passwordEncoder.encode(password), Role.ADMIN));
  }
}
