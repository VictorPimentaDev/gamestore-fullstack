package dev.victorpimenta.gamestore.payment;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

/** A loopback stand-in for api.stripe.com, so the real SDK runs with no network and no account. */
final class StubStripeServer {

  record Recorded(String method, String path, String idempotencyKey, String authorization, String body) {}

  final List<Recorded> requests = new CopyOnWriteArrayList<>();
  volatile int status = 200;
  volatile boolean livemode = false;

  /** Runs once while a session is being created, to interleave work with that call. */
  volatile Runnable beforeSessionResponse = () -> {};

  /** Like Stripe, replays the first status seen for a key, even a 500, for later calls with it. */
  private final Map<String, Integer> savedStatusByKey = new ConcurrentHashMap<>();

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
          if (exchange.getRequestURI().getPath().equals("/v1/checkout/sessions")) {
            Runnable hook = beforeSessionResponse;
            beforeSessionResponse = () -> {};
            hook.run();
          }
          String key = exchange.getRequestHeaders().getFirst("Idempotency-Key");
          int replied = key == null ? status : savedStatusByKey.computeIfAbsent(key, k -> status);
          byte[] response = responseJson(replied).getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          // Without this the SDK would back off and retry the simulated failure.
          exchange.getResponseHeaders().add("Stripe-Should-Retry", "false");
          exchange.sendResponseHeaders(replied, response.length);
          exchange.getResponseBody().write(response);
          exchange.close();
        });
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    server.start();
  }

  private String responseJson(int replied) {
    if (replied != 200) {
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
    savedStatusByKey.clear();
    beforeSessionResponse = () -> {};
    status = 200;
    livemode = false;
  }

  void stop() {
    server.stop(0);
  }
}
