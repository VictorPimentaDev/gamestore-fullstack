package dev.victorpimenta.gamestore.auth;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Entity
@Table(name = "users")
public class AppUser {

  /** bcrypt only reads the first 72 bytes and Spring's encoder refuses anything longer. */
  private static final int BCRYPT_MAX_BYTES = 72;

  static final int MIN_PASSWORD_LENGTH = 10;

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  private String name;
  private String email;
  private String passwordHash;

  @Enumerated(EnumType.STRING)
  private Role role;

  private Instant createdAt = Instant.now();

  protected AppUser() {}

  public AppUser(String name, String email, String passwordHash, Role role) {
    this.name = name;
    this.email = normalizeEmail(email);
    this.passwordHash = passwordHash;
    this.role = role;
  }

  static String normalizeEmail(String email) {
    return email.strip().toLowerCase(Locale.ROOT);
  }

  static boolean isAcceptablePassword(String password) {
    return password.length() >= MIN_PASSWORD_LENGTH
        && password.getBytes(StandardCharsets.UTF_8).length <= BCRYPT_MAX_BYTES;
  }

  public UUID getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public String getEmail() {
    return email;
  }

  public String getPasswordHash() {
    return passwordHash;
  }

  public Role getRole() {
    return role;
  }
}
