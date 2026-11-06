package dev.victorpimenta.gamestore.payment;

import dev.victorpimenta.gamestore.common.ApiException;
import dev.victorpimenta.gamestore.order.OrderResponse;
import dev.victorpimenta.gamestore.order.OrderService;
import dev.victorpimenta.gamestore.order.OrderStatus;
import dev.victorpimenta.gamestore.order.ReturnUrls;
import java.net.URI;
import java.util.Locale;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

/**
 * The provider's hosted page, for local demos. It redirects to the same return URLs and feeds the
 * same event pipeline as the real provider, so the frontend needs no mock-specific code.
 */
@RestController
@RequestMapping("/api/v1/mock-checkout/{sessionId}")
@ConditionalOnProperty(name = "app.payment.provider", havingValue = "mock")
class MockCheckoutController {

  private static final String PAGE =
      """
      <!doctype html>
      <html lang="en">
      <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <title>Mock checkout</title>
        <style>
          body { font: 1rem/1.5 system-ui, sans-serif; max-width: 28rem; margin: 3rem auto; padding: 0 1rem; }
          button, a { display: block; width: 100%%; box-sizing: border-box; margin-top: .75rem; padding: .75rem;
                      font: inherit; text-align: center; }
        </style>
      </head>
      <body>
        <main>
          <h1>Mock checkout</h1>
          <p>This is a demo page. No payment is taken and no card details are requested.</p>
          <p>Order total: <strong>%s</strong></p>
          %s
        </main>
      </body>
      </html>
      """;

  private static final String ACTIONS =
      """
      <form method="post">
        <button name="outcome" value="paid">Simulate successful payment</button>
        <button name="outcome" value="failed">Simulate failed payment</button>
      </form>
      <a href="%s">Cancel and go back to the cart</a>
      """;

  private static final String CLOSED =
      """
      <p>This checkout is closed.</p>
      <a href="%s">View the order</a>
      """;

  private final OrderService orders;
  private final ReturnUrls urls;

  MockCheckoutController(OrderService orders, ReturnUrls urls) {
    this.orders = orders;
    this.urls = urls;
  }

  @GetMapping(produces = MediaType.TEXT_HTML_VALUE)
  ResponseEntity<String> page(@PathVariable String sessionId) {
    OrderResponse order = orders.getByPaymentSession(sessionId);
    String body =
        order.status() == OrderStatus.PENDING_PAYMENT
            ? ACTIONS.formatted(HtmlUtils.htmlEscape(urls.cancelled(order.id())))
            : CLOSED.formatted(HtmlUtils.htmlEscape(urls.order(order.id())));
    String total =
        String.format(
            Locale.ROOT,
            "%d.%02d %s",
            order.totalCents() / 100,
            order.totalCents() % 100,
            order.currency());
    return ResponseEntity.ok()
        .header(
            "Content-Security-Policy",
            "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; frame-ancestors 'none'")
        .body(PAGE.formatted(total, body));
  }

  @PostMapping
  ResponseEntity<Void> simulate(@PathVariable String sessionId, @RequestParam String outcome) {
    OrderResponse order = orders.getByPaymentSession(sessionId);
    PaymentEvent.Type type;
    URI next;
    switch (outcome) {
      case "paid" -> {
        type = PaymentEvent.Type.PAID;
        next = URI.create(urls.success(order.id()));
      }
      case "failed" -> {
        type = PaymentEvent.Type.FAILED;
        next = URI.create(urls.failed(order.id()));
      }
      default -> throw ApiException.invalidField("outcome", "must be paid or failed");
    }
    orders.applyPaymentEvent(
        new PaymentEvent(
            "mock_evt_" + sessionId + "_" + outcome,
            type,
            order.id(),
            order.totalCents(),
            order.currency()));
    return ResponseEntity.status(HttpStatus.SEE_OTHER).header(HttpHeaders.LOCATION, next.toString()).build();
  }
}
