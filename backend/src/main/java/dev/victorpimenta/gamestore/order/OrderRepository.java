package dev.victorpimenta.gamestore.order;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

interface OrderRepository extends JpaRepository<Order, UUID> {

  Optional<Order> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);

  Optional<Order> findByIdAndUserId(UUID id, UUID userId);

  Optional<Order> findByPaymentSessionId(String paymentSessionId);

  Page<Order> findByUserId(UUID userId, Pageable pageable);

  Page<Order> findByStatus(OrderStatus status, Pageable pageable);

  /** Every status change goes through this lock, which is what makes transitions exactly-once. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select o from Order o where o.id = :id")
  Optional<Order> lockById(UUID id);

  @Query("select o.id from Order o where o.status = :status and o.expiresAt < :now")
  List<UUID> findIdsByStatusExpiringBefore(OrderStatus status, Instant now, Limit limit);

  /** First writer wins, and never on an order that was cancelled while the session was opening. */
  @Transactional
  @Modifying
  @Query(
      """
      update Order o set o.paymentSessionId = :sessionId, o.checkoutUrl = :url
      where o.id = :id
        and o.paymentSessionId is null
        and o.status = dev.victorpimenta.gamestore.order.OrderStatus.PENDING_PAYMENT
      """)
  int attachPaymentSession(UUID id, String sessionId, String url);
}
