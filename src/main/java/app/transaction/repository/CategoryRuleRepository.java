package app.transaction.repository;

import app.transaction.model.CategoryRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface CategoryRuleRepository extends JpaRepository<CategoryRule, UUID> {

    Optional<CategoryRule> findByOwnerIdAndPersonAndName(UUID ownerId, boolean person, String name);

    void deleteAllByOwnerId(UUID ownerId);
}
