package dev.victorpimenta.gamestore.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

/** Issues and verifies short-lived HS256 access tokens. */
// ponytail: no refresh tokens or revocation; a role change applies at the next login, at most one TTL later.
@Service
public class TokenService {

  private static final String ISSUER = "gamestore";
  private static final int MIN_KEY_BYTES = 32;

  private final JwtEncoder encoder;
  private final JwtDecoder decoder;
  private final Duration ttl;

  public TokenService(
      @Value("${app.jwt.secret}") String secret, @Value("${app.jwt.ttl}") Duration ttl) {
    byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
    if (keyBytes.length < MIN_KEY_BYTES) {
      throw new IllegalStateException(
          "APP_JWT_SECRET must be set to at least " + MIN_KEY_BYTES + " bytes");
    }
    SecretKey key = new SecretKeySpec(keyBytes, "HmacSHA256");
    this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
    NimbusJwtDecoder nimbus =
        NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    nimbus.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
    this.decoder = nimbus;
    this.ttl = ttl;
  }

  String issue(AppUser user) {
    Instant now = Instant.now();
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .issuer(ISSUER)
            .subject(user.getId().toString())
            .issuedAt(now)
            .expiresAt(now.plus(ttl))
            .claim("roles", List.of(user.getRole().name()))
            .build();
    JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
    return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
  }

  JwtDecoder decoder() {
    return decoder;
  }
}
