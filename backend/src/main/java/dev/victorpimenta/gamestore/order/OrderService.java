package dev.victorpimenta.gamestore.order;

import dev.victorpimenta.gamestore.cart.CartService;
import dev.victorpimenta.gamestore.cart.CartService.CartLine;
import dev.victorpimenta.gamestore.catalog.Product;
import dev.victorpimenta.gamestore.catalog.ProductRepository;
import dev.victorpimenta.gamestore.catalog.StockShortage;
import dev.victorpimenta.gamestore.common.ApiException;
import dev.victorpimenta.gamestore.common.PageResponse;
import dev.victorpimenta.gamestore.payment.PaymentEvent;
import dev.victorpimenta.gamestore.payment.PaymentGateway;
import dev.victorpimenta.gamestore.payment.PaymentGatewayException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Reads orders and owns every status change after checkout. */
@Service
public class OrderService {

  private static final Logger log = LoggerFactory.getLogger(OrderService.class);
  private static final Limit SWEEP_BATCH = Limit.of(100);

  private static final Map<OrderStatus, Set<OrderStatus>> ADMIN_TRANSITIONS =
      Map.of(
          OrderStatus.PENDING_PAYMENT, Set.of(OrderStatus.CANCELLED),
          OrderStatus.PAID, Set.of(OrderStatus.FULFILLED, OrderStatus.REFUNDED),
          OrderStatus.FULFILLED, Set.of(OrderStatus.REFUNDED),
          OrderStatus.NEEDS_REVIEW, Set.of(OrderStatus.PAID, OrderStatus.REFUNDED));

  private record Changed(OrderResponse order, String sessionToExpire) {}

  private final OrderRepository orders;
  private final ProductRepository products;
  private final CartService carts;
  private final PaymentGateway gateway;
  private final JdbcClient jdbc;
  private final TransactionTemplate tx;

  OrderService(
      OrderRepository orders,
      ProductRepository products,
      CartService carts,
      PaymentGateway gateway,
      JdbcClient jdbc,
      TransactionTemplate tx) {
    this.orders = orders;
    this.products = products;
    this.carts = carts;
    this.gateway = gateway;
    this.jdbc = jdbc;
    this.tx = tx;
  }

  @Transactional(readOnly = true)
  public PageResponse<OrderResponse.Summary> listOwn(UUID userId, int page, int size) {
    return PageResponse.of(orders.findByUserId(userId, newestFirst(page, size)).map(OrderResponse.Summary::of));
  }

  @Transactional(readOnly = true)
  public OrderResponse getOwn(UUID userId, UUID orderId) {
    // Same 404 as a missing order, so ids of other customers' orders cannot be probed.
    return orders
        .findByIdAndUserId(orderId, userId)
        .map(OrderResponse::of)
        .orElseThrow(() -> ApiException.notFound("Order"));
  }

  @Transactional(readOnly = true)
  public PageResponse<OrderResponse.Summary> listAll(OrderStatus status, int page, int size) {
    Pageable pageable = newestFirst(page, size);
    return PageResponse.of(
        (status == null ? orders.findAll(pageable) : orders.findByStatus(status, pageable))
            .map(OrderResponse.Summary::of));
  }

  @Transactional(readOnly = true)
  public OrderResponse get(UUID orderId) {
    return orders.findById(orderId).map(OrderResponse::of).orElseThrow(() -> ApiException.notFound("Order"));
  }

  @Transactional(readOnly = true)
  public OrderResponse getByPaymentSession(String sessionId) {
    return orders
        .findByPaymentSessionId(sessionId)
        .map(OrderResponse::of)
        .orElseThrow(() -> ApiException.notFound("Checkout session"));
  }

  public OrderResponse cancelOwn(UUID userId, UUID orderId) {
    Changed changed =
        tx.execute(
            status -> {
              carts.lockCustomer(userId);
              Order order =
                  orders
                      .lockById(orderId)
                      .filter(o -> o.getUserId().equals(userId))
                      .orElseThrow(() -> ApiException.notFound("Order"));
              if (order.getStatus() == OrderStatus.CANCELLED) {
                return new Changed(OrderResponse.of(order), null);
              }
              if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
                throw illegalTransition(order.getStatus(), OrderStatus.CANCELLED);
              }
              order.moveTo(OrderStatus.CANCELLED);
              returnStock(order);
              carts.restore(
                  userId,
                  order.getItems().stream()
                      .map(item -> new CartLine(item.productId(), item.quantity()))
                      .toList());
              return new Changed(OrderResponse.of(order), order.getPaymentSessionId());
            });
    expireQuietly(changed.sessionToExpire());
    return changed.order();
  }

  public OrderResponse transitionAsAdmin(UUID orderId, OrderStatus target) {
    Changed changed =
        tx.execute(
            status -> {
              Order order = orders.lockById(orderId).orElseThrow(() -> ApiException.notFound("Order"));
              OrderStatus from = order.getStatus();
              if (!ADMIN_TRANSITIONS.getOrDefault(from, Set.of()).contains(target)) {
                throw illegalTransition(from, target);
              }
              String sessionToExpire = null;
              if (from == OrderStatus.PENDING_PAYMENT) {
                returnStock(order);
                sessionToExpire = order.getPaymentSessionId();
              }
              if (target == OrderStatus.PAID) {
                List<StockShortage> shortages = takeStock(order);
                if (!shortages.isEmpty()) {
                  throw StockShortage.problem(shortages);
                }
                order.markPaid(Instant.now());
              } else {
                order.moveTo(target);
              }
              return new Changed(OrderResponse.of(order), sessionToExpire);
            });
    expireQuietly(changed.sessionToExpire());
    return changed.order();
  }

  /**
   * Releases the stock of abandoned checkouts. A payment that still lands later is handled by
   * {@link #applyPaymentEvent}, so this never needs to ask the provider first.
   */
  public void expireOverdueOrders(Instant now) {
    for (UUID id :
        orders.findIdsByStatusExpiringBefore(OrderStatus.PENDING_PAYMENT, now, SWEEP_BATCH)) {
      tx.executeWithoutResult(
          status ->
              orders
                  .lockById(id)
                  // Re-checked under the lock: a payment may have landed since the query above.
                  .filter(order -> order.getStatus() == OrderStatus.PENDING_PAYMENT)
                  .ifPresent(this::cancelAbandoned));
    }
  }

  /**
   * Applies a provider event exactly once. The event row and the status change commit together, so
   * a replay is ignored and a crash lets the provider's retry do the work.
   */
  @Transactional
  public void applyPaymentEvent(PaymentEvent event) {
    int isNew =
        jdbc.sql(
                """
                INSERT INTO payment_events (event_id, type, order_id) VALUES (?, ?, ?)
                ON CONFLICT (event_id) DO NOTHING
                """)
            .params(event.id(), event.type().name(), event.orderId())
            .update();
    if (isNew == 0) {
      return;
    }
    Optional<Order> found = orders.lockById(event.orderId());
    if (found.isEmpty()) {
      log.warn("Payment event {} refers to an unknown order {}", event.id(), event.orderId());
      return;
    }
    Order order = found.get();
    switch (event.type()) {
      case PAID -> onPaid(order, event);
      case FAILED -> {
        if (order.getStatus() == OrderStatus.PENDING_PAYMENT) {
          order.moveTo(OrderStatus.PAYMENT_FAILED);
          returnStock(order);
        }
      }
      case EXPIRED -> {
        if (order.getStatus() == OrderStatus.PENDING_PAYMENT) {
          cancelAbandoned(order);
        }
      }
    }
  }

  private void onPaid(Order order, PaymentEvent event) {
    OrderStatus status = order.getStatus();
    boolean holdsStock = status == OrderStatus.PENDING_PAYMENT;
    if (!holdsStock && status != OrderStatus.CANCELLED && status != OrderStatus.PAYMENT_FAILED) {
      return;
    }
    boolean amountMatches =
        event.amountCents() == order.getTotalCents()
            && event.currency().equalsIgnoreCase(order.getCurrency());
    if (!amountMatches) {
      log.warn("Payment event {} does not match the amount of order {}", event.id(), order.getId());
      if (holdsStock) {
        returnStock(order);
      }
      order.moveTo(OrderStatus.NEEDS_REVIEW);
      return;
    }
    // A payment can land after the order expired: honour it if the stock is still there.
    if (holdsStock || takeStock(order).isEmpty()) {
      order.markPaid(Instant.now());
    } else {
      log.warn("Order {} was paid after expiring and its stock is gone", order.getId());
      order.moveTo(OrderStatus.NEEDS_REVIEW);
    }
  }

  private void cancelAbandoned(Order order) {
    order.moveTo(OrderStatus.CANCELLED);
    returnStock(order);
  }

  private void returnStock(Order order) {
    Map<UUID, Integer> quantities = quantitiesOf(order);
    products
        .lockAllById(quantities.keySet())
        .forEach(product -> product.returnStock(quantities.get(product.getId())));
  }

  /** All or nothing: takes no stock at all when any line falls short. */
  private List<StockShortage> takeStock(Order order) {
    Map<UUID, Integer> quantities = quantitiesOf(order);
    List<Product> locked = products.lockAllById(quantities.keySet());
    List<StockShortage> shortages =
        locked.stream()
            .filter(product -> product.getStock() < quantities.get(product.getId()))
            .map(
                product ->
                    new StockShortage(
                        product.getId(),
                        product.getTitle(),
                        quantities.get(product.getId()),
                        product.getStock()))
            .toList();
    if (shortages.isEmpty()) {
      locked.forEach(product -> product.takeStock(quantities.get(product.getId())));
    }
    return shortages;
  }

  private static Map<UUID, Integer> quantitiesOf(Order order) {
    return order.getItems().stream()
        .collect(Collectors.toMap(OrderItem::productId, OrderItem::quantity));
  }

  private void expireQuietly(String sessionId) {
    if (sessionId == null) {
      return;
    }
    try {
      gateway.expireSession(sessionId);
    } catch (PaymentGatewayException e) {
      // Not fatal: if the customer still pays, applyPaymentEvent handles the late payment.
      log.warn("Could not expire payment session {}", sessionId, e);
    }
  }

  private static ApiException illegalTransition(OrderStatus from, OrderStatus to) {
    return new ApiException(
        HttpStatus.CONFLICT, "ILLEGAL_TRANSITION", "An order cannot go from " + from + " to " + to);
  }

  private static Pageable newestFirst(int page, int size) {
    return PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
  }
}
