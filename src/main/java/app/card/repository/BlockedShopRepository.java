package app.card.repository;

import app.card.model.BlockedShop;
import app.card.model.Shop;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface BlockedShopRepository extends JpaRepository<BlockedShop, UUID> {

    @Query("select blocked.shop from BlockedShop blocked where blocked.owner.id = :ownerId")
    List<Shop> findShopsOf(UUID ownerId);

    boolean existsByOwnerIdAndShop(UUID ownerId, Shop shop);

    void deleteByOwnerIdAndShop(UUID ownerId, Shop shop);

    void deleteAllByOwnerId(UUID ownerId);
}
