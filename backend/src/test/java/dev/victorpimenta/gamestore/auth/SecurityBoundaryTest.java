package dev.victorpimenta.gamestore.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import dev.victorpimenta.gamestore.IntegrationTest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;

class SecurityBoundaryTest extends IntegrationTest {

  private static final String ME = "/api/v1/auth/me";

  @Value("${app.jwt.secret}")
  String signingKey;

  private String signedToken(String key, String issuer, Instant expiry, String role)
      throws Exception {
    JWTClaimsSet claims =
        new JWTClaimsSet.Builder()
            .issuer(issuer)
            .subject(UUID.randomUUID().toString())
            .expirationTime(Date.from(expiry))
            .claim("roles", List.of(role))
            .build();
    SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
    jwt.sign(new MACSigner(key.getBytes(StandardCharsets.UTF_8)));
    return jwt.serialize();
  }

  private void assertRejected(String token) throws Exception {
    mvc.perform(get(ME).header("Authorization", bearer(token)))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
  }

  @Test
  void missingTokenIs401ProblemJson() throws Exception {
    mvc.perform(get(ME))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
  }

  @Test
  void forgedTokensAreRejected() throws Exception {
    Instant later = Instant.now().plus(Duration.ofHours(1));

    assertRejected("not-a-jwt");
    assertRejected(customerToken() + "x");
    assertRejected(signedToken("another-signing-key-another-signing-key", "gamestore", later, "ADMIN"));
    assertRejected(signedToken(signingKey, "someone-else", later, "ADMIN"));
    assertRejected(
        new PlainJWT(
                new JWTClaimsSet.Builder()
                    .issuer("gamestore")
                    .subject(UUID.randomUUID().toString())
                    .expirationTime(Date.from(later))
                    .claim("roles", List.of("ADMIN"))
                    .build())
            .serialize());
  }

  @Test
  void expiredTokenIsRejected() throws Exception {
    assertRejected(
        signedToken(signingKey, "gamestore", Instant.now().minus(Duration.ofMinutes(5)), "ADMIN"));
  }

  @Test
  void publicRoutesIgnoreAStaleTokenSoExpiryDoesNotBreakBrowsingOrSigningIn() throws Exception {
    String expired =
        signedToken(signingKey, "gamestore", Instant.now().minus(Duration.ofMinutes(5)), "CUSTOMER");

    for (String token : List.of(expired, "not-a-jwt")) {
      mvc.perform(get("/api/v1/products").header("Authorization", bearer(token)))
          .andExpect(status().isOk());
      mvc.perform(get("/api/v1/products/facets").header("Authorization", bearer(token)))
          .andExpect(status().isOk());
      // INVALID_CREDENTIALS proves the login itself ran, instead of the token being rejected.
      mvc.perform(
              post("/api/v1/auth/login")
                  .header("Authorization", bearer(token))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"email\":\"nobody@example.com\",\"password\":\"wrong-password\"}"))
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
      // Only reads of the catalog are public.
      mvc.perform(post("/api/v1/products").header("Authorization", bearer(token)))
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }
  }

  @Test
  void adminRoutesRequireTheAdminRole() throws Exception {
    String route = "/api/v1/admin/does-not-matter";

    mvc.perform(get(route))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    mvc.perform(get(route).header("Authorization", bearer(customerToken())))
        .andExpect(status().isForbidden())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mvc.perform(get(route).header("Authorization", bearer(adminToken())))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  void routesAreDeniedByDefault() throws Exception {
    mvc.perform(get("/api/v1/anything-new")).andExpect(status().isUnauthorized());
    mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
  }

  @Test
  void healthIsPublicAndDoesNotLeakDetails() throws Exception {
    String body =
        mvc.perform(get("/actuator/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(body).doesNotContain("postgres", "PostgreSQL");
    mvc.perform(get("/actuator/health/readiness"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UP"));
  }
}
