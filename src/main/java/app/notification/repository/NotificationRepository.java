package app.notification.repository;

import app.notification.model.Notification;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    List<Notification> findByOwnerIdOrderByCreatedOnDescId(UUID ownerId, Limit limit);

    int countByOwnerIdAndReadOnIsNull(UUID ownerId);

    Optional<Notification> findByIdAndOwnerId(UUID id, UUID ownerId);

    /** At once, because there may be many. */
    @Modifying
    @Query("delete from Notification notification where notification.owner.id = :ownerId")
    void deleteAllOf(UUID ownerId);

    /** Whatever leads to this page. */
    @Modifying
    @Query("update Notification notification set notification.readOn = :now"
            + " where notification.owner.id = :ownerId and notification.link = :link and notification.readOn is null")
    void markAsRead(UUID ownerId, String link, LocalDateTime now);

    @Modifying
    @Query("update Notification notification set notification.readOn = :now"
            + " where notification.owner.id = :ownerId and notification.readOn is null")
    void markAllAsRead(UUID ownerId, LocalDateTime now);
}
