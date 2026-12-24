package dev.victorpimenta.gamestore.catalog;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.victorpimenta.gamestore.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

class CatalogApiTest extends IntegrationTest {

  private static final String PRODUCTS = "/api/v1/products";

  @BeforeEach
  void seed() {
    insertProduct("alpha", "Alpha Quest", "RPG", "PC", 1000, 5, true);
    insertProduct("bravo", "Bravo Racer", "Racing", "Console", 3000, 0, true);
    insertProduct("charlie", "Charlie 100% Puzzle", "Puzzle", "Handheld", 2000, 2, true);
    insertProduct("hidden", "Hidden Alpha", "Horror", "Retro", 500, 9, false);
  }

  private ResultActions list(String query) throws Exception {
    return mvc.perform(get(PRODUCTS + "?" + query));
  }

  private ResultActions search(String q) throws Exception {
    return mvc.perform(get(PRODUCTS).param("q", q));
  }

  @Test
  void listIsPublicAndOnlyShowsActiveProductsInAPageEnvelope() throws Exception {
    list("")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.totalPages").value(1))
        .andExpect(jsonPath("$.page").value(0))
        .andExpect(jsonPath("$.size").value(12))
        .andExpect(jsonPath("$.content[*].slug", contains("charlie", "bravo", "alpha")));
  }

  @Test
  void productShapeMatchesTheContract() throws Exception {
    mvc.perform(get(PRODUCTS + "/alpha"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").isNotEmpty())
        .andExpect(jsonPath("$.slug").value("alpha"))
        .andExpect(jsonPath("$.title").value("Alpha Quest"))
        .andExpect(jsonPath("$.summary").value("A summary"))
        .andExpect(jsonPath("$.description").value("A description"))
        .andExpect(jsonPath("$.genre").value("RPG"))
        .andExpect(jsonPath("$.platform").value("PC"))
        .andExpect(jsonPath("$.priceCents").value(1000))
        .andExpect(jsonPath("$.currency").value("USD"))
        .andExpect(jsonPath("$.stock").value(5))
        .andExpect(jsonPath("$.coverUrl").isEmpty())
        .andExpect(jsonPath("$.active").value(true))
        .andExpect(jsonPath("$.releasedOn").value("2026-01-15"))
        .andExpect(jsonPath("$.version").value(0));
  }

  @Test
  void searchIsCaseInsensitiveAndTreatsWildcardsLiterally() throws Exception {
    search("QUEST").andExpect(jsonPath("$.content[*].slug", contains("alpha")));
    search("100%").andExpect(jsonPath("$.content[*].slug", contains("charlie")));
    search("%").andExpect(jsonPath("$.content[*].slug", contains("charlie")));
    search("_").andExpect(jsonPath("$.totalElements").value(0));
    search("a summary").andExpect(jsonPath("$.totalElements").value(3));
  }

  @Test
  void filtersCombine() throws Exception {
    list("genre=RPG").andExpect(jsonPath("$.content[*].slug", contains("alpha")));
    list("platform=Console").andExpect(jsonPath("$.content[*].slug", contains("bravo")));
    list("minPriceCents=1500&maxPriceCents=2500")
        .andExpect(jsonPath("$.content[*].slug", contains("charlie")));
    list("inStock=true").andExpect(jsonPath("$.content[*].slug", contains("charlie", "alpha")));
    list("inStock=true&genre=Racing").andExpect(jsonPath("$.totalElements").value(0));
  }

  @Test
  void sortOptionsAreWhitelisted() throws Exception {
    list("sort=price_asc").andExpect(jsonPath("$.content[*].slug", contains("alpha", "charlie", "bravo")));
    list("sort=price_desc").andExpect(jsonPath("$.content[*].slug", contains("bravo", "charlie", "alpha")));
    list("sort=title").andExpect(jsonPath("$.content[*].slug", contains("alpha", "bravo", "charlie")));
    list("sort=passwordHash")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").value("sort"));
  }

  @Test
  void newestMeansMostRecentlyReleasedNotMostRecentlyAdded() throws Exception {
    jdbc.sql("UPDATE products SET released_on = '2026-09-01' WHERE slug = 'alpha'").update();
    jdbc.sql("UPDATE products SET released_on = '2026-06-01' WHERE slug = 'charlie'").update();
    jdbc.sql("UPDATE products SET released_on = '2026-03-01' WHERE slug = 'bravo'").update();

    list("sort=newest").andExpect(jsonPath("$.content[*].slug", contains("alpha", "charlie", "bravo")));
    list("").andExpect(jsonPath("$.content[*].slug", contains("alpha", "charlie", "bravo")));
  }

  @Test
  void paginationIsBounded() throws Exception {
    list("size=2&page=1&sort=title")
        .andExpect(jsonPath("$.content[*].slug", contains("charlie")))
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.totalPages").value(2))
        .andExpect(jsonPath("$.page").value(1))
        .andExpect(jsonPath("$.size").value(2));
    list("size=101")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").value("size"));
    list("page=-1").andExpect(status().isBadRequest());
    list("minPriceCents=abc").andExpect(status().isBadRequest());
  }

  @Test
  void unknownOrInactiveSlugIsNotFound() throws Exception {
    mvc.perform(get(PRODUCTS + "/nope"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    mvc.perform(get(PRODUCTS + "/hidden")).andExpect(status().isNotFound());
  }

  @Test
  void facetsListDistinctValuesOfActiveProductsOnly() throws Exception {
    mvc.perform(get(PRODUCTS + "/facets"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.genres", contains("Puzzle", "Racing", "RPG")))
        .andExpect(jsonPath("$.platforms", contains("Console", "Handheld", "PC")));
  }
}
