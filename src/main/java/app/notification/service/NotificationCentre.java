package app.notification.service;

import app.event.AccountClosed;
import app.exception.NotFoundException;
import app.language.Text;
import app.notification.model.Notification;
import app.notification.model.NotificationKind;
import app.notification.repository.NotificationRepository;
import app.user.model.User;
import app.web.view.ViewFormat;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** What a person was told in the application, and what of it they have seen. */
@Service
public class NotificationCentre {

    private static final int SHOWN = 50;

    private final NotificationRepository notificationRepository;

    private final ViewFormat format;

    @Autowired
    public NotificationCentre(NotificationRepository notificationRepository, ViewFormat format) {
        this.notificationRepository = notificationRepository;
        this.format = format;
    }

    /** The latest first. */
    public List<Notification> getLatest(UUID ownerId) {
        return notificationRepository.findByOwnerIdOrderByCreatedOnDescId(ownerId, Limit.of(SHOWN));
    }

    public int countUnread(UUID ownerId) {
        return notificationRepository.countByOwnerIdAndReadOnIsNull(ownerId);
    }

    /** @param detail null if there is nothing more to say */
    public void tell(User person, NotificationKind kind, Text title, Text detail, String link,
                     LocalDateTime createdOn) {
        // They may have closed their account at the same moment
        if (!person.isClosed()) {
            notificationRepository.save(Notification.builder()
                    .owner(person)
                    .kind(kind)
                    .title(format.inEnglish(title))
                    .detail(detail == null ? null : format.inEnglish(detail))
                    .titleText(title)
                    .detailText(detail)
                    .link(link)
                    .createdOn(createdOn)
                    .build());
        }
    }

    @Transactional
    public Notification markAsRead(UUID ownerId, UUID id) {

        Notification notification = notificationRepository.findByIdAndOwnerId(id, ownerId)
                .orElseThrow(() -> new NotFoundException("Notification by id " + id + " not found"));

        if (notification.isUnread()) {
            notification.setReadOn(LocalDateTime.now());
        }

        return notificationRepository.save(notification);
    }

    @EventListener
    public void on(AccountClosed event) {
        notificationRepository.deleteAllOf(event.userId());
    }

    @Transactional
    public void markAllAsRead(UUID ownerId) {
        notificationRepository.markAllAsRead(ownerId, LocalDateTime.now());
    }
}
