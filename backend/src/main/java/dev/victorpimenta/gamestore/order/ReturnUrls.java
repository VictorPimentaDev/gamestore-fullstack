package dev.victorpimenta.gamestore.order;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** Built from configuration only: a client-supplied return URL would be an open redirect. */
@Component
public class ReturnUrls {

  private final String base;

  ReturnUrls(@Value("${app.public-base-url}") String base) {
    this.base = StringUtils.trimTrailingCharacter(base, '/');
  }

  public String order(UUID orderId) {
    return base + "/orders/" + orderId;
  }

  public String success(UUID orderId) {
    return order(orderId) + "?checkout=success";
  }

  public String failed(UUID orderId) {
    return order(orderId) + "?checkout=failed";
  }

  public String cancelled(UUID orderId) {
    return base + "/cart?checkout=cancelled&orderId=" + orderId;
  }
}
