package dev.victorpimenta.gamestore;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class SchemaTest extends IntegrationTest {

  @Test
  void databaseRefusesToOversellEvenIfApplicationCodeIsWrong() {
    assertThatThrownBy(
            () ->
                jdbc.sql(
                        """
                        INSERT INTO products
                          (id, slug, title, summary, description, genre, platform, price_cents, stock, released_on)
                        VALUES (gen_random_uuid(), 'x', 't', 's', 'd', 'g', 'p', 100, -1, '2026-01-01')
                        """)
                    .update())
        .isInstanceOf(DataIntegrityViolationException.class);
  }
}
