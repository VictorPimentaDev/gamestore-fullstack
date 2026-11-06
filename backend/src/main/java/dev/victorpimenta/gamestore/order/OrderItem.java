package dev.victorpimenta.gamestore.order;

import jakarta.persistence.Embeddable;
import java.util.UUID;

/** A snapshot taken at checkout: later catalog edits do not change it. */
@Embeddable
public record OrderItem(UUID productId, String title, int unitPriceCents, int quantity) {}
