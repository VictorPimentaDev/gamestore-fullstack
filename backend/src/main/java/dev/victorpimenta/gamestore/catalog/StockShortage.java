package dev.victorpimenta.gamestore.catalog;

import dev.victorpimenta.gamestore.common.ApiException;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;

public record StockShortage(UUID productId, String title, int requested, int available) {

  public static ApiException problem(List<StockShortage> items) {
    return new ApiException(HttpStatus.CONFLICT, "OUT_OF_STOCK", "Not enough stock").with("items", items);
  }
}
