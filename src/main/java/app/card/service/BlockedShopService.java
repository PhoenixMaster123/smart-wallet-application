package app.card.service;

import app.card.model.BlockedShop;
import app.card.model.Shop;
import app.card.repository.BlockedShopRepository;
import app.card.repository.CardRepository;
import app.user.model.User;
import app.wallet.service.WalletService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/** Shops that somebody does not want to pay anymore. {@link CardService} declines what they charge. */
@Service
public class BlockedShopService {

    private final BlockedShopRepository blockedShopRepository;
    private final CardRepository cardRepository;
    private final WalletService walletService;

    @Autowired
    public BlockedShopService(BlockedShopRepository blockedShopRepository, CardRepository cardRepository,
                              WalletService walletService) {
        this.blockedShopRepository = blockedShopRepository;
        this.cardRepository = cardRepository;
        this.walletService = walletService;
    }

    public Set<Shop> getAll(UUID ownerId) {
        Set<Shop> blocked = EnumSet.noneOf(Shop.class);
        blocked.addAll(blockedShopRepository.findShopsOf(ownerId));

        return blocked;
    }

    @Transactional
    public void setBlocked(User user, Shop shop, boolean blocked) {

        // Payments that have begun are finished before this, and those that come later find the shop blocked.
        // The wallets are for somebody without a card who presses the button twice
        cardRepository.lockAllByOwnerId(user.getId());
        walletService.lockAllOf(user);

        if (!blocked) {
            blockedShopRepository.deleteByOwnerIdAndShop(user.getId(), shop);
        } else if (!blockedShopRepository.existsByOwnerIdAndShop(user.getId(), shop)) {
            blockedShopRepository.save(BlockedShop.builder()
                    .owner(user)
                    .shop(shop)
                    .createdOn(LocalDateTime.now())
                    .build());
        }
    }
}
