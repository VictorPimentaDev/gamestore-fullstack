package dev.victorpimenta.gamestore.catalog;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "products")
public class Product {

  /** The store sells in one currency. */
  public static final String CURRENCY = "USD";

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  private String slug;
  private String title;
  private String summary;
  private String description;
  private String genre;
  private String platform;
  private int priceCents;
  private int stock;
  private String coverUrl;
  private boolean active;
  private LocalDate releasedOn;

  /** Bumped by every stock change too, so a stale admin edit cannot overwrite a reservation. */
  @Version private long version;

  @CreationTimestamp private Instant createdAt;
  @UpdateTimestamp private Instant updatedAt;

  void apply(AdminProductController.ProductRequest request) {
    slug = request.slug();
    title = request.title();
    summary = request.summary();
    description = request.description();
    genre = request.genre();
    platform = request.platform();
    priceCents = request.priceCents();
    stock = request.stock();
    coverUrl = request.coverUrl();
    active = request.active();
    releasedOn = request.releasedOn();
  }

  void deactivate() {
    active = false;
  }

  public void takeStock(int quantity) {
    stock -= quantity;
  }

  public void returnStock(int quantity) {
    stock += quantity;
  }

  public UUID getId() {
    return id;
  }

  public String getSlug() {
    return slug;
  }

  public String getTitle() {
    return title;
  }

  public String getSummary() {
    return summary;
  }

  public String getDescription() {
    return description;
  }

  public String getGenre() {
    return genre;
  }

  public String getPlatform() {
    return platform;
  }

  public int getPriceCents() {
    return priceCents;
  }

  public int getStock() {
    return stock;
  }

  public String getCoverUrl() {
    return coverUrl;
  }

  public boolean isActive() {
    return active;
  }

  public LocalDate getReleasedOn() {
    return releasedOn;
  }

  public long getVersion() {
    return version;
  }
}
