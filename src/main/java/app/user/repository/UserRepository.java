package app.user.repository;

import app.language.Language;
import app.user.model.User;
import app.user.model.UserRole;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByUsername(String username);

    /** Nothing if they have not chosen one. */
    @Query("select person.language from User person where person.id = :id")
    Optional<Language> findLanguageById(UUID id);

    boolean existsByEmailAndIdNot(String email, UUID id);

    int countByRoleAndActiveTrueAndIdNot(UserRole role, UUID id);

    /** Those who can let others in, locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select person from User person"
            + " where person.role = app.user.model.UserRole.ADMIN and person.active = true order by person.id")
    List<User> lockActiveAdmins();

    /** Which of these names belong to somebody who has left. */
    @Query("select person.username from User person"
            + " where person.username in :usernames and person.closedOn is not null")
    List<String> findClosed(Collection<String> usernames);
}
