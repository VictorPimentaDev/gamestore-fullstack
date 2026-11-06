package dev.victorpimenta.gamestore.payment;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** A loopback stand-in for api.stripe.com, so the real SDK runs with no network and no account. */
final class StubStripeServer {

  record Recorded(String method, String path, String idempotencyKey, String authorization, String body) {}

  final List<Recorded> requests = new CopyOnWriteArrayList<>();
  volatile int status = 200;
  volatile boolean livemode = false;

  private final HttpServer server;

  StubStripeServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
          requests.add(
              new Recorded(
                  exchange.getRequestMethod(),
                  exchange.getRequestURI().getPath(),
                  exchange.getRequestHeaders().getFirst("Idempotency-Key"),
                  exchange.getRequestHeaders().getFirst("Authorization"),
                  body));
          byte[] response = responseJson().getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          // Without this the SDK would back off and retry the simulated failure.
          exchange.getResponseHeaders().add("Stripe-Should-Retry", "false");
          exchange.sendResponseHeaders(status, response.length);
          exchange.getResponseBody().write(response);
          exchange.close();
        });
    server.start();
  }

  private String responseJson() {
    if (status != 200) {
      return "{\"error\":{\"type\":\"api_error\",\"message\":\"simulated failure\"}}";
    }
    return """
        {"id":"cs_test_stub","object":"checkout.session","livemode":%s,
         "url":"https://checkout.stripe.com/c/pay/cs_test_stub"}
        """
        .formatted(livemode);
  }

  String baseUrl() {
    return "http://127.0.0.1:" + server.getAddress().getPort();
  }

  void reset() {
    requests.clear();
    status = 200;
    livemode = false;
  }

  void stop() {
    server.stop(0);
  }
}
