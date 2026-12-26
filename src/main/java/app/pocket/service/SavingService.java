package app.pocket.service;

import app.event.SavingFailed;
import app.exception.RejectedException;
import app.pocket.model.Pocket;
import app.pocket.model.SavingPlan;
import app.pocket.repository.PocketRepository;
import app.schedule.model.Frequency;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionStatus;
import app.user.model.User;
import app.utils.ComingDays;
import app.wallet.service.WalletService;
import app.web.dto.SavingRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Puts money into pockets every week or every month. As everywhere, a pocket is locked before its wallet. */
@Service
public class SavingService {

    private final PocketRepository pocketRepository;
    private final PocketService pocketService;
    private final WalletService walletService;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public SavingService(PocketRepository pocketRepository, PocketService pocketService, WalletService walletService,
                         ApplicationEventPublisher eventPublisher) {
        this.pocketRepository = pocketRepository;
        this.pocketService = pocketService;
        this.walletService = walletService;
        this.eventPublisher = eventPublisher;
    }

    /** Begins with it, or changes how much and when. What was paused goes on with that. */
    @Transactional
    public Pocket setUp(User user, UUID pocketId, SavingRequest form) {

        LocalDate today = LocalDate.now();
        LocalDate day = form.getFirstDay();

        if (form.getFrequency() == Frequency.ONCE) {
            throw new RejectedException("frequency", "Choose how often");
        }
        if (!day.isAfter(today)) {
            throw new RejectedException("firstDay", "Choose a day from tomorrow on");
        }
        ComingDays.requireInReach(day, "firstDay");

        Pocket pocket = pocketService.lockOwn(user, pocketId);
        if (pocket.isReached()) {
            throw new RejectedException(
                    "%s has reached its target. Raise the target first.".formatted(pocket.getName()));
        }

        // If the dates stay, they are still counted from the same one. Otherwise the 31st became the 28th for good.
        SavingPlan before = pocket.getSaving();
        boolean sameDates = before != null && before.frequency() == form.getFrequency()
                && before.firstDateAfter(today).equals(day);
        pocket.setSaving(new SavingPlan(form.getAmount(), form.getFrequency(),
                sameDates ? before.firstDay() : day, day));

        return pocketRepository.save(pocket);
    }

    /** Dates that come while it is paused are skipped. */
    @Transactional
    public Pocket setPaused(User user, UUID pocketId, boolean paused) {

        Pocket pocket = pocketService.lockOwn(user, pocketId);
        SavingPlan plan = pocket.getSaving();

        if (plan == null) {
            throw new RejectedException("Nothing is put into %s regularly.".formatted(pocket.getName()));
        }
        if (paused != plan.isPaused()) {
            pocket.setSaving(plan.withNextDate(paused ? null : plan.firstDateAfter(LocalDate.now())));
        }
        return pocketRepository.save(pocket);
    }

    @Transactional
    public Pocket stop(User user, UUID pocketId) {

        Pocket pocket = pocketService.lockOwn(user, pocketId);
        pocket.setSaving(null);

        return pocketRepository.save(pocket);
    }

    public List<UUID> findDue(LocalDate today) {
        return pocketRepository.findDue(today);
    }

    /**
     * Puts aside what is meant for the next date if that has come. It happens once:
     * the pocket moves on to its next date in the same transaction as the money.
     *
     * @return whether there was anything to do, so there may be another date that has passed
     */
    @Transactional
    public boolean saveNext(UUID pocketId, LocalDate today) {

        Pocket pocket = pocketRepository.lockById(pocketId).orElse(null);

        if (pocket == null || pocket.getSaving() == null || !pocket.getSaving().isDue(today)) {
            return false;
        }

        SavingPlan plan = pocket.getSaving();
        BigDecimal amount = pocket.getNextSaving();
        pocket.setSaving(plan.withNextDate(plan.firstDateAfter(plan.nextDate())));

        Transaction movement = walletService.chargeUnattended(pocket.getOwner(), pocket.getWallet().getId(), amount,
                PocketService.purpose(pocket, "Regular saving to pocket %s"));

        if (movement.getStatus() == TransactionStatus.SUCCEEDED) {
            pocketService.putIn(pocket, amount);
        } else {
            pocketRepository.save(pocket);
            eventPublisher.publishEvent(new SavingFailed(movement.getId()));
        }
        return true;
    }
}
