package app.budget.repository;

import app.budget.model.Budget;
import app.transaction.model.TransactionCategory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface BudgetRepository extends JpaRepository<Budget, UUID> {

    List<Budget> findAllByOwnerId(UUID ownerId);

    Optional<Budget> findByIdAndOwnerId(UUID id, UUID ownerId);

    void deleteAllByOwnerId(UUID ownerId);

    /** @param category null for the one for everything */
    boolean existsByOwnerIdAndCategory(UUID ownerId, TransactionCategory category);
}
