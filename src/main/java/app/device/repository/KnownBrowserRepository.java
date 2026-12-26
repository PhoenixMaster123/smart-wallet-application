package app.device.repository;

import app.device.model.KnownBrowser;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface KnownBrowserRepository extends JpaRepository<KnownBrowser, UUID> {

    Optional<KnownBrowser> findByOwnerIdAndToken(UUID ownerId, String token);

    boolean existsByOwnerId(UUID ownerId);

    void deleteAllByOwnerId(UUID ownerId);

    void deleteAllByOwnerIdAndLastLoginBefore(UUID ownerId, LocalDateTime moment);
}
