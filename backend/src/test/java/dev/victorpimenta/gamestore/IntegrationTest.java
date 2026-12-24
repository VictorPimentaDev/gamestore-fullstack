package dev.victorpimenta.gamestore;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import dev.victorpimenta.gamestore.auth.AppUser;
import dev.victorpimenta.gamestore.auth.Role;
import dev.victorpimenta.gamestore.auth.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;

/** Boots the whole app against a real PostgreSQL shared by every test class. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTest {

  @ServiceConnection
  static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

  static {
    POSTGRES.start();
  }

  @Autowired protected MockMvc mvc;
  @Autowired protected JdbcClient jdbc;
  @Autowired protected UserRepository users;
  @Autowired protected PasswordEncoder passwordEncoder;

  @BeforeEach
  void cleanDatabase() {
    jdbc.sql("TRUNCATE users, products, cart_items, orders, order_items, payment_events CASCADE")
        .update();
  }

  protected static final String PASSWORD = "correct-horse-battery";

  /** Registers a fresh customer through the API and returns its bearer token. */
  protected String customerToken() throws Exception {
    return customerToken(UUID.randomUUID() + "@example.com");
  }

  protected String customerToken(String email) throws Exception {
    String body =
        mvc.perform(
                post("/api/v1/auth/register")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"name":"Test Customer","email":"%s","password":"%s"}
                        """
                            .formatted(email, PASSWORD)))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(body, "$.accessToken");
  }

  /** Admins cannot be registered through the API, so one is inserted and logged in. */
  protected String adminToken() throws Exception {
    String email = UUID.randomUUID() + "@example.com";
    users.save(new AppUser("Test Admin", email, passwordEncoder.encode(PASSWORD), Role.ADMIN));
    String body =
        mvc.perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"email":"%s","password":"%s"}
                        """
                            .formatted(email, PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(body, "$.accessToken");
  }

  protected static String bearer(String token) {
    return "Bearer " + token;
  }

  protected UUID insertProduct(String slug, int priceCents, int stock) {
    return insertProduct(slug, slug, "RPG", "PC", priceCents, stock, true);
  }

  protected UUID insertProduct(
      String slug,
      String title,
      String genre,
      String platform,
      int priceCents,
      int stock,
      boolean active) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO products
              (id, slug, title, summary, description, genre, platform, price_cents, stock, active, released_on)
            VALUES (?, ?, ?, 'A summary', 'A description', ?, ?, ?, ?, ?, '2026-01-15')
            """)
        .params(id, slug, title, genre, platform, priceCents, stock, active)
        .update();
    return id;
  }

  protected int stockOf(UUID productId) {
    return jdbc.sql("SELECT stock FROM products WHERE id = ?")
        .param(productId)
        .query(Integer.class)
        .single();
  }

  protected void addToCart(String token, UUID productId, int quantity) throws Exception {
    mvc.perform(
            put("/api/v1/cart/items/" + productId)
                .header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\":" + quantity + "}"))
        .andExpect(status().isOk());
  }

  protected static String checkoutBody(long expectedTotalCents) {
    return """
        {"customerName":"Ada Example","email":"ada@example.com",
         "address":{"line1":"1 Example St","city":"Springfield","region":"IL","postalCode":"62701","country":"US"},
         "expectedTotalCents":%d}
        """
        .formatted(expectedTotalCents);
  }

  protected ResultActions checkout(String token, String key, long expectedTotalCents)
      throws Exception {
    return mvc.perform(
        post("/api/v1/checkout")
            .header("Authorization", bearer(token))
            .header("Idempotency-Key", key)
            .contentType(MediaType.APPLICATION_JSON)
            .content(checkoutBody(expectedTotalCents)));
  }

  /** Runs a whole checkout for one product and returns the new order id. */
  protected UUID placeOrder(String token, UUID productId, int quantity, int unitPriceCents)
      throws Exception {
    addToCart(token, productId, quantity);
    String body =
        checkout(token, UUID.randomUUID().toString(), (long) quantity * unitPriceCents)
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return UUID.fromString(JsonPath.read(body, "$.orderId"));
  }

  protected String statusOf(UUID orderId) {
    return jdbc.sql("SELECT status FROM orders WHERE id = ?")
        .param(orderId)
        .query(String.class)
        .single();
  }
}
