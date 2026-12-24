package dev.victorpimenta.gamestore.catalog;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ProductRepository
    extends JpaRepository<Product, UUID>, JpaSpecificationExecutor<Product> {

  Optional<Product> findBySlugAndActiveTrue(String slug);

  @Query("select distinct p.genre from Product p where p.active = true")
  List<String> findActiveGenres();

  @Query("select distinct p.platform from Product p where p.active = true")
  List<String> findActivePlatforms();

  /** Rows are always locked in id order, so concurrent checkouts cannot deadlock on each other. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select p from Product p where p.id in :ids order by p.id")
  List<Product> lockAllById(Collection<UUID> ids);
}
