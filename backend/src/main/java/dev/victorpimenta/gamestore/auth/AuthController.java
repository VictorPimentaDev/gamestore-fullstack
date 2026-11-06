package dev.victorpimenta.gamestore.auth;

import dev.victorpimenta.gamestore.common.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

// ponytail: no login throttling here; rate-limit /api/v1/auth/* at the reverse proxy (see README).
@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

  record RegisterRequest(
      @NotBlank @Size(max = 100) String name,
      @NotBlank @Email(regexp = ".+@.+\\..+") @Size(max = 254) String email,
      @NotNull @Size(min = AppUser.MIN_PASSWORD_LENGTH, max = 200) String password) {}

  record LoginRequest(
      @NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 200) String password) {}

  record UserResponse(UUID id, String name, String email, List<String> roles) {
    static UserResponse of(AppUser user) {
      return new UserResponse(
          user.getId(), user.getName(), user.getEmail(), List.of(user.getRole().name()));
    }
  }

  record AuthResponse(String accessToken, UserResponse user) {}

  private final UserRepository users;
  private final PasswordEncoder passwordEncoder;
  private final TokenService tokens;
  private final String decoyHash;

  AuthController(UserRepository users, PasswordEncoder passwordEncoder, TokenService tokens) {
    this.users = users;
    this.passwordEncoder = passwordEncoder;
    this.tokens = tokens;
    this.decoyHash = passwordEncoder.encode("no-such-user-decoy");
  }

  @PostMapping("/register")
  @ResponseStatus(HttpStatus.CREATED)
  AuthResponse register(@Valid @RequestBody RegisterRequest request) {
    if (!AppUser.isAcceptablePassword(request.password())) {
      throw ApiException.invalidField("password", "must be at most 72 bytes");
    }
    AppUser user =
        new AppUser(
            request.name(),
            request.email(),
            passwordEncoder.encode(request.password()),
            Role.CUSTOMER);
    try {
      users.saveAndFlush(user);
    } catch (DataIntegrityViolationException e) {
      throw new ApiException(
          HttpStatus.CONFLICT, "EMAIL_TAKEN", "An account with this email already exists");
    }
    return authenticated(user);
  }

  @PostMapping("/login")
  AuthResponse login(@Valid @RequestBody LoginRequest request) {
    Optional<AppUser> user = users.findByEmail(AppUser.normalizeEmail(request.email()));
    // Hash even for unknown emails so response time does not reveal who has an account.
    String hash = user.map(AppUser::getPasswordHash).orElse(decoyHash);
    boolean matches = passwordEncoder.matches(request.password(), hash);
    if (user.isEmpty() || !matches) {
      throw new ApiException(
          HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Wrong email or password");
    }
    return authenticated(user.get());
  }

  @GetMapping("/me")
  UserResponse me(Authentication authentication) {
    return users
        .findById(CurrentUser.id(authentication))
        .map(UserResponse::of)
        .orElseThrow(
            () ->
                new ApiException(
                    HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "This account no longer exists"));
  }

  private AuthResponse authenticated(AppUser user) {
    return new AuthResponse(tokens.issue(user), UserResponse.of(user));
  }
}
