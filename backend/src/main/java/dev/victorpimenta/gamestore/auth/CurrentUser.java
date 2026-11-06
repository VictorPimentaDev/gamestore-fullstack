package dev.victorpimenta.gamestore.auth;

import java.util.UUID;
import org.springframework.security.core.Authentication;

public final class CurrentUser {

  private CurrentUser() {}

  /** The token subject is the user id. */
  public static UUID id(Authentication authentication) {
    return UUID.fromString(authentication.getName());
  }
}
