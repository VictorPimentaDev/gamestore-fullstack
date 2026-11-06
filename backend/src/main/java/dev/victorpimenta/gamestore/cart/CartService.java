package dev.victorpimenta.gamestore.cart;

import dev.victorpimenta.gamestore.catalog.Product;
import dev.victorpimenta.gamestore.catalog.ProductRepository;
import dev.victorpimenta.gamestore.catalog.StockShortage;
import dev.victorpimenta.gamestore.common.ApiException;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The cart stores only product ids and quantities: prices are always read from the catalog. */
@Service
public class CartService {

  public static final int MAX_QUANTITY = 20;
  public static final int MAX_LINES = 50;

  public record CartLine(UUID productId, int quantity) {}

  record CartItem(
      UUID productId,
      String slug,
      String title,
      String coverUrl,
      int quantity,
      int unitPriceCents,
      int lineTotalCents,
      int availableStock) {}

  record Cart(List<CartItem> items, long subtotalCents, String currency) {}

  private final JdbcClient jdbc;
  private final ProductRepository products;

  CartService(JdbcClient jdbc, ProductRepository products) {
    this.jdbc = jdbc;
    this.products = products;
  }

  Cart view(UUID userId) {
    List<CartItem> items =
        jdbc.sql(
                """
                SELECT p.id AS product_id, p.slug, p.title, p.cover_url, c.quantity,
                       p.price_cents AS unit_price_cents,
                       p.price_cents * c.quantity AS line_total_cents,
                       CASE WHEN p.active THEN p.stock ELSE 0 END AS available_stock
                FROM cart_items c JOIN products p ON p.id = c.product_id
                WHERE c.user_id = ?
                ORDER BY c.added_at, p.id
                """)
            .param(userId)
            .query(CartItem.class)
            .list();
    long subtotal = items.stream().mapToLong(CartItem::lineTotalCents).sum();
    return new Cart(items, subtotal, Product.CURRENCY);
  }

  /** Takes the customer lock because the new row's foreign key would otherwise wait on it anyway. */
  @Transactional
  public Cart setQuantity(UUID userId, UUID productId, int quantity) {
    lockCustomer(userId);
    Product product =
        products
            .findById(productId)
            .filter(Product::isActive)
            .orElseThrow(() -> ApiException.notFound("Product"));
    if (quantity > product.getStock()) {
      throw StockShortage.problem(
          List.of(
              new StockShortage(productId, product.getTitle(), quantity, product.getStock())));
    }
    int otherLines =
        jdbc.sql("SELECT count(*) FROM cart_items WHERE user_id = ? AND product_id <> ?")
            .params(userId, productId)
            .query(Integer.class)
            .single();
    if (otherLines >= MAX_LINES) {
      throw tooLarge();
    }
    jdbc.sql(
            """
            INSERT INTO cart_items (user_id, product_id, quantity) VALUES (?, ?, ?)
            ON CONFLICT (user_id, product_id) DO UPDATE SET quantity = excluded.quantity
            """)
        .params(userId, productId, quantity)
        .update();
    return view(userId);
  }

  public static ApiException tooLarge() {
    return new ApiException(
        HttpStatus.CONFLICT, "CART_TOO_LARGE", "A cart can hold at most " + MAX_LINES + " products");
  }

  Cart remove(UUID userId, UUID productId) {
    jdbc.sql("DELETE FROM cart_items WHERE user_id = ? AND product_id = ?")
        .params(userId, productId)
        .update();
    return view(userId);
  }

  /**
   * Taken first by anything that moves both a customer's cart and stock, which rules out a deadlock
   * between their checkout and cancel. It also makes a double submit wait for the first to commit.
   */
  public void lockCustomer(UUID userId) {
    jdbc.sql("SELECT id FROM users WHERE id = ? FOR UPDATE").param(userId).query(UUID.class).single();
  }

  /** Locks the lines so that they cannot change between pricing them and emptying the cart. */
  public List<CartLine> lockLines(UUID userId) {
    return jdbc.sql(
            "SELECT product_id, quantity FROM cart_items WHERE user_id = ? ORDER BY product_id FOR UPDATE")
        .param(userId)
        .query(CartLine.class)
        .list();
  }

  public void empty(UUID userId) {
    jdbc.sql("DELETE FROM cart_items WHERE user_id = ?").param(userId).update();
  }

  /** Puts the lines of a cancelled order back, on top of anything added since. */
  public void restore(UUID userId, List<CartLine> lines) {
    for (CartLine line : lines) {
      jdbc.sql(
              """
              INSERT INTO cart_items (user_id, product_id, quantity) VALUES (?, ?, ?)
              ON CONFLICT (user_id, product_id)
              DO UPDATE SET quantity = LEAST(cart_items.quantity + excluded.quantity, ?)
              """)
          .params(userId, line.productId(), line.quantity(), MAX_QUANTITY)
          .update();
    }
  }
}
