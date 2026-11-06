package dev.victorpimenta.gamestore.order;

import dev.victorpimenta.gamestore.cart.CartService;
import dev.victorpimenta.gamestore.cart.CartService.CartLine;
import dev.victorpimenta.gamestore.catalog.Product;
import dev.victorpimenta.gamestore.catalog.ProductRepository;
import dev.victorpimenta.gamestore.catalog.StockShortage;
import dev.victorpimenta.gamestore.common.ApiException;
import dev.victorpimenta.gamestore.order.CheckoutController.CheckoutRequest;
import dev.victorpimenta.gamestore.payment.PaymentGateway;
import dev.victorpimenta.gamestore.payment.PaymentGateway.PaymentRequest;
import dev.victorpimenta.gamestore.payment.PaymentGateway.PaymentSession;
import dev.victorpimenta.gamestore.payment.PaymentGatewayException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Turns a cart into an order in one transaction, then opens the payment session outside it, because
 * a slow provider must not hold row locks. If that call fails the order stays pending: replaying the
 * key retries it, and the sweeper releases the stock if nobody does.
 *
 * <p>Customers can only pay a session whose URL they were given, and the only URL ever given is the
 * one attached to the order. That is what keeps an order from being paid twice or after cancelling.
 */
@Service
class CheckoutService {

  record Outcome(OrderResponse order, boolean replayed, String mode) {}

  private record Placed(OrderResponse order, boolean replayed) {}

  /**
   * The payment session shares this expiry. It must exceed Stripe's 30-minute minimum, and the margin
   * is the window for retrying after a provider failure. Past it, cancelling restores the cart.
   */
  private static final Duration ORDER_TTL = Duration.ofMinutes(35);

  private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9_-]{8,128}");
  private static final Logger log = LoggerFactory.getLogger(CheckoutService.class);

  private final OrderRepository orders;
  private final ProductRepository products;
  private final CartService carts;
  private final PaymentGateway gateway;
  private final ReturnUrls urls;
  private final OrderService orderService;
  private final TransactionTemplate tx;

  CheckoutService(
      OrderRepository orders,
      ProductRepository products,
      CartService carts,
      PaymentGateway gateway,
      ReturnUrls urls,
      OrderService orderService,
      TransactionTemplate tx) {
    this.orders = orders;
    this.products = products;
    this.carts = carts;
    this.gateway = gateway;
    this.urls = urls;
    this.orderService = orderService;
    this.tx = tx;
  }

  Outcome checkout(UUID userId, String key, CheckoutRequest request) {
    if (key == null || !IDEMPOTENCY_KEY.matcher(key).matches()) {
      throw new ApiException(
          HttpStatus.BAD_REQUEST,
          "IDEMPOTENCY_KEY_REQUIRED",
          "An Idempotency-Key header of 8 to 128 characters (A-Z a-z 0-9 _ -) is required");
    }
    Placed placed = tx.execute(status -> place(userId, key, sha256(request.toString()), request));
    OrderResponse order = placed.order();
    if (order.status() == OrderStatus.PENDING_PAYMENT && order.checkoutUrl() == null) {
      openPayment(order);
      // Read back what was stored: the order may have been cancelled meanwhile, or a replay won.
      order = orderService.get(order.id());
    }
    return new Outcome(order, placed.replayed(), gateway.mode());
  }

  private Placed place(UUID userId, String key, String requestHash, CheckoutRequest request) {
    // A double submit waits here until the first one commits, then finds its order below instead of
    // finding an empty cart.
    carts.lockCustomer(userId);

    Optional<Order> existing = orders.findByUserIdAndIdempotencyKey(userId, key);
    if (existing.isPresent()) {
      if (!existing.get().getRequestHash().equals(requestHash)) {
        throw new ApiException(
            HttpStatus.UNPROCESSABLE_ENTITY,
            "IDEMPOTENCY_KEY_REUSED",
            "This Idempotency-Key was already used with a different request");
      }
      return new Placed(OrderResponse.of(existing.get()), true);
    }

    List<CartLine> lines = carts.lockLines(userId);
    if (lines.isEmpty()) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "CART_EMPTY", "The cart is empty");
    }
    // Restoring a cancelled order can pass the cap, and past it the provider would refuse the order.
    if (lines.size() > CartService.MAX_LINES) {
      throw CartService.tooLarge();
    }
    Map<UUID, Product> locked =
        products.lockAllById(lines.stream().map(CartLine::productId).toList()).stream()
            .collect(Collectors.toMap(Product::getId, Function.identity()));

    List<StockShortage> shortages = new ArrayList<>();
    List<OrderItem> items = new ArrayList<>();
    for (CartLine line : lines) {
      Product product = locked.get(line.productId());
      int available = product.isActive() ? product.getStock() : 0;
      if (line.quantity() > available) {
        shortages.add(
            new StockShortage(product.getId(), product.getTitle(), line.quantity(), available));
      }
      items.add(
          new OrderItem(
              product.getId(), product.getTitle(), product.getPriceCents(), line.quantity()));
    }
    if (!shortages.isEmpty()) {
      throw StockShortage.problem(shortages);
    }

    Order order =
        new Order(
            userId,
            key,
            requestHash,
            request,
            Product.CURRENCY,
            items,
            Instant.now().plus(ORDER_TTL));
    if (order.getTotalCents() != request.expectedTotalCents()) {
      throw new ApiException(
              HttpStatus.CONFLICT, "PRICE_CHANGED", "The total changed since you last saw it")
          .with("expectedTotalCents", request.expectedTotalCents())
          .with("currentTotalCents", order.getTotalCents());
    }

    lines.forEach(line -> locked.get(line.productId()).takeStock(line.quantity()));
    Order saved = orders.saveAndFlush(order);
    carts.empty(userId);
    return new Placed(OrderResponse.of(saved), false);
  }

  private void openPayment(OrderResponse order) {
    PaymentSession session;
    try {
      session =
          gateway.createSession(
              new PaymentRequest(
                  order.id(),
                  order.email(),
                  order.currency(),
                  order.items().stream()
                      .map(
                          item ->
                              new PaymentGateway.Line(
                                  item.title(), item.unitPriceCents(), item.quantity()))
                      .toList(),
                  urls.success(order.id()),
                  urls.cancelled(order.id()),
                  order.expiresAt()));
    } catch (PaymentGatewayException e) {
      log.error("Could not open a payment session for order {}", order.id(), e);
      throw new ApiException(
              HttpStatus.BAD_GATEWAY,
              "PAYMENT_PROVIDER_ERROR",
              "The payment provider is unavailable. Retry with the same Idempotency-Key.")
          .with("orderId", order.id());
    }
    if (orders.attachPaymentSession(order.id(), session.id(), session.url()) == 0) {
      // Nobody will ever get this session's URL, so closing it is only tidiness.
      orderService.expireQuietly(session.id());
    }
  }

  private static String sha256(String text) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
