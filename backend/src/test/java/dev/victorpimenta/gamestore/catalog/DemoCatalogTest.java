package dev.victorpimenta.gamestore.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import dev.victorpimenta.gamestore.IntegrationTest;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class DemoCatalogTest extends IntegrationTest {

  @Autowired DataSource dataSource;

  private int productCount() {
    return jdbc.sql("SELECT count(*) FROM products").query(Integer.class).single();
  }

  @Test
  void isOffUnlessAskedFor() {
    new DemoCatalog(false, dataSource).run(null);
    assertThat(productCount()).isZero();
  }

  @Test
  void seedsAVisibleCatalogAndKeepsEditsWhenRerun() throws Exception {
    new DemoCatalog(true, dataSource).run(null);
    assertThat(productCount()).isEqualTo(12);

    mvc.perform(get("/api/v1/products?size=100"))
        .andExpect(jsonPath("$.totalElements").value(12))
        .andExpect(jsonPath("$.content[0].coverUrl", startsWith("/covers/")));
    mvc.perform(get("/api/v1/products/orchard-of-gears"))
        .andExpect(jsonPath("$.description", org.hamcrest.Matchers.containsString("valley's clocks")));

    jdbc.sql("UPDATE products SET price_cents = 777 WHERE slug = 'tidewarden'").update();
    new DemoCatalog(true, dataSource).run(null);

    assertThat(productCount()).isEqualTo(12);
    assertThat(
            jdbc.sql("SELECT price_cents FROM products WHERE slug = 'tidewarden'")
                .query(Integer.class)
                .single())
        .isEqualTo(777);
  }
}
