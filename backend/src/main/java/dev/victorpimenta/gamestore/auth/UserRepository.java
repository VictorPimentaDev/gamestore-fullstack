package dev.victorpimenta.gamestore.auth;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<AppUser, UUID> {

  Optional<AppUser> findByEmail(String email);
}
