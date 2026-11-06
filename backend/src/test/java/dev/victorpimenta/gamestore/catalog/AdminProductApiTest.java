package dev.victorpimenta.gamestore.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.victorpimenta.gamestore.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class AdminProductApiTest extends IntegrationTest {

  private static final String ADMIN_PRODUCTS = "/api/v1/admin/products";

  private String admin;

  @BeforeEach
  void login() throws Exception {
    admin = adminToken();
  }

  private static String body(String slug, int priceCents, int stock, String coverUrl, Long version) {
    return """
        {"slug":"%s","title":"New Game","summary":"Short","description":"Long","genre":"RPG",
         "platform":"PC","priceCents":%d,"stock":%d,"coverUrl":%s,"active":true,
         "releasedOn":"2026-03-01","version":%s}
        """
        .formatted(
            slug, priceCents, stock, coverUrl == null ? "null" : "\"" + coverUrl + "\"", version);
  }

  private ResultActions create(String json) throws Exception {
    return mvc.perform(
        post(ADMIN_PRODUCTS)
            .header("Authorization", bearer(admin))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json));
  }

  private ResultActions update(UUID id, String json) throws Exception {
    return mvc.perform(
        put(ADMIN_PRODUCTS + "/" + id)
            .header("Authorization", bearer(admin))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json));
  }

  @Test
  void createsAProduct() throws Exception {
    create(body("new-game", 1999, 7, "/covers/new-game.svg", null))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").isNotEmpty())
        .andExpect(jsonPath("$.slug").value("new-game"))
        .andExpect(jsonPath("$.priceCents").value(1999))
        .andExpect(jsonPath("$.stock").value(7))
        .andExpect(jsonPath("$.coverUrl").value("/covers/new-game.svg"))
        .andExpect(jsonPath("$.version").value(0));

    mvc.perform(get("/api/v1/products/new-game")).andExpect(status().isOk());
  }

  @ParameterizedTest
  @CsvSource({
    "Bad_Slug,1000,1,slug",
    "facets,1000,1,slug",
    "ok-slug,49,1,priceCents",
    "ok-slug,100000,1,priceCents",
    "ok-slug,1000,-1,stock",
  })
  void rejectsInvalidValues(String slug, int price, int stock, String field) throws Exception {
    create(body(slug, price, stock, null, null))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").value(field));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "javascript:alert(1)",
        "http://example.com/a.png",
        "//evil.example/a.png",
        "/\\\\\\\\evil.example/a.png",
        "data:image/svg+xml,x",
      })
  void rejectsCoverUrlsThatAreUnsafeToRender(String coverUrl) throws Exception {
    create(body("ok-slug", 1000, 1, coverUrl, null))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("coverUrl"));
  }

  @Test
  void acceptsHttpsCoverUrls() throws Exception {
    create(body("ok-slug", 1000, 1, "https://cdn.example.com/a.png", null))
        .andExpect(status().isCreated());
  }

  @Test
  void duplicateSlugIsAConflict() throws Exception {
    insertProduct("taken", 1000, 1);
    create(body("taken", 1000, 1, null, null))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SLUG_TAKEN"));

    UUID other = insertProduct("other", 1000, 1);
    update(other, body("taken", 1000, 1, null, 0L))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SLUG_TAKEN"));
  }

  @Test
  void updateRequiresTheCurrentVersion() throws Exception {
    UUID id = insertProduct("game", 1000, 1);

    update(id, body("game", 2500, 9, null, 0L))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.priceCents").value(2500))
        .andExpect(jsonPath("$.stock").value(9))
        .andExpect(jsonPath("$.version").value(1));

    update(id, body("game", 1, 0, null, 0L)).andExpect(status().isBadRequest());
    update(id, body("game", 9999, 1, null, 0L))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("STALE_VERSION"));
    assertThat(stockOf(id)).isEqualTo(9);

    update(id, body("game", 9999, 1, null, null))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("version"));
    update(UUID.randomUUID(), body("game", 9999, 1, null, 0L))
        .andExpect(status().isNotFound());
  }

  @Test
  void deleteIsSoftAndHidesTheProductFromTheStorefrontOnly() throws Exception {
    UUID id = insertProduct("game", 1000, 1);

    mvc.perform(delete(ADMIN_PRODUCTS + "/" + id).header("Authorization", bearer(admin)))
        .andExpect(status().isNoContent());

    mvc.perform(get("/api/v1/products/game")).andExpect(status().isNotFound());
    mvc.perform(get(ADMIN_PRODUCTS + "?q=game").header("Authorization", bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].active").value(false));
    mvc.perform(delete(ADMIN_PRODUCTS + "/" + UUID.randomUUID()).header("Authorization", bearer(admin)))
        .andExpect(status().isNotFound());
  }

  @Test
  void getsOneProductByIdIncludingInactiveOnes() throws Exception {
    UUID hidden = insertProduct("hidden", "Hidden", "RPG", "PC", 1000, 3, false);

    mvc.perform(get(ADMIN_PRODUCTS + "/" + hidden).header("Authorization", bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(hidden.toString()))
        .andExpect(jsonPath("$.active").value(false))
        .andExpect(jsonPath("$.version").value(0));
    mvc.perform(get(ADMIN_PRODUCTS + "/" + UUID.randomUUID()).header("Authorization", bearer(admin)))
        .andExpect(status().isNotFound());
  }

  @Test
  void customersCannotUseAnyAdminProductRoute() throws Exception {
    String customer = bearer(customerToken());
    UUID id = insertProduct("game", 1000, 1);

    mvc.perform(get(ADMIN_PRODUCTS + "/" + id).header("Authorization", customer))
        .andExpect(status().isForbidden());

    mvc.perform(get(ADMIN_PRODUCTS).header("Authorization", customer))
        .andExpect(status().isForbidden());
    mvc.perform(
            post(ADMIN_PRODUCTS)
                .header("Authorization", customer)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body("x-y", 1000, 1, null, null)))
        .andExpect(status().isForbidden());
    mvc.perform(
            put(ADMIN_PRODUCTS + "/" + id)
                .header("Authorization", customer)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body("game", 50, 1, null, 0L)))
        .andExpect(status().isForbidden());
    mvc.perform(delete(ADMIN_PRODUCTS + "/" + id).header("Authorization", customer))
        .andExpect(status().isForbidden());
    assertThat(stockOf(id)).isEqualTo(1);
  }
}
