package app.schedule.service;

import app.event.ScheduleEnded;
import app.event.ScheduledTransferMade;
import app.exception.NotFoundException;
import app.exception.RejectedException;
import app.schedule.model.ScheduleEntry;
import app.schedule.model.ScheduledTransfer;
import app.schedule.repository.ScheduledTransferRepository;
import app.transaction.model.Purpose;
import app.transaction.model.Transaction;
import app.user.model.User;
import app.user.service.UserService;
import app.utils.ComingDays;
import app.wallet.model.Wallet;
import app.wallet.service.WalletService;
import app.web.dto.ScheduleRequest;
import app.web.dto.TransferRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Transfers that are made later. A scheduled transfer is always locked before the wallets it moves money between. */
@Service
public class ScheduledTransferService {

    private static final int DONE_SHOWN = 10;

    private final ScheduledTransferRepository scheduleRepository;
    private final UserService userService;
    private final WalletService walletService;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public ScheduledTransferService(ScheduledTransferRepository scheduleRepository, UserService userService,
                                    WalletService walletService, ApplicationEventPublisher eventPublisher) {
        this.scheduleRepository = scheduleRepository;
        this.userService = userService;
        this.walletService = walletService;
        this.eventPublisher = eventPublisher;
    }

    public List<ScheduleEntry> getComingUp(UUID ownerId) {
        return scheduleRepository.findComingUp(ownerId);
    }

    /** The latest of those that were to be made once. */
    public List<ScheduleEntry> getDone(UUID ownerId) {
        return scheduleRepository.findDone(ownerId, Limit.of(DONE_SHOWN));
    }

    @Transactional
    public ScheduledTransfer create(User owner, ScheduleRequest form) {

        if (!form.getFirstDay().isAfter(LocalDate.now())) {
            throw new RejectedException("firstDay", "Choose a day from tomorrow on");
        }
        ComingDays.requireInReach(form.getFirstDay(), "firstDay");

        Wallet wallet = walletService.lockOwn(owner, form.getWallet());
        walletService.requireActive(wallet, "wallet");

        return scheduleRepository.save(ScheduledTransfer.builder()
                .owner(owner)
                .wallet(wallet)
                .recipient(userService.getOther(owner, form.getUsername().strip(), "username"))
                .amount(form.getAmount())
                .note(Purpose.noteOf(form.getNote()))
                .frequency(form.getFrequency())
                .firstDay(form.getFirstDay())
                .nextDate(form.getFirstDay())
                .createdOn(LocalDateTime.now())
                .build());
    }

    /** Dates that come while it is paused are skipped. */
    @Transactional
    public ScheduledTransfer setPaused(User owner, UUID id, boolean paused) {

        ScheduledTransfer transfer = lockOwn(owner, id);

        if (!transfer.isRepeating()) {
            throw new RejectedException("A transfer that is made once cannot be paused. Delete it instead.");
        }

        LocalDate today = LocalDate.now();
        if (transfer.isPaused() && !paused && !transfer.getNextDate().isAfter(today)) {
            transfer.setNextDate(transfer.getFrequency().after(transfer.getFirstDay(), today));
        }
        transfer.setPaused(paused);

        return scheduleRepository.save(transfer);
    }

    /** The payments it has made stay in the activity. */
    @Transactional
    public ScheduledTransfer remove(User owner, UUID id) {

        ScheduledTransfer transfer = lockOwn(owner, id);
        scheduleRepository.delete(transfer);

        return transfer;
    }

    /** For somebody who leaves: they send nothing any more, and others are told that they do not either. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void endAllOf(UUID userId) {

        List<ScheduledTransfer> transfers = scheduleRepository.lockAllAround(userId);
        scheduleRepository.deleteAll(transfers);

        transfers.stream().filter(transfer -> !transfer.getOwner().getId().equals(userId))
                .forEach(transfer -> eventPublisher.publishEvent(new ScheduleEnded(transfer)));
    }

    /** For somebody who leaves a wallet that they have shared. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void removeAllFrom(UUID ownerId, UUID walletId) {
        scheduleRepository.findIdsFrom(walletId, ownerId)
                .forEach(id -> scheduleRepository.lockById(id).ifPresent(scheduleRepository::delete));
    }

    public List<UUID> findDue(LocalDate today) {
        return scheduleRepository.findDue(today);
    }

    /**
     * Makes the payment for the next date if that has come. It is made once: the
     * transfer moves on to its next date in the same transaction as the money.
     *
     * @return whether there was anything to pay, so there may be another date that has passed
     */
    @Transactional
    public boolean payNext(UUID id, LocalDate today) {

        ScheduledTransfer transfer = scheduleRepository.lockById(id).orElse(null);

        if (transfer == null || !transfer.isDue(today)) {
            return false;
        }

        Transaction payment = walletService.transferUnattended(transfer.getOwner(), TransferRequest.builder()
                .walletId(transfer.getWallet().getId())
                .recipientUsername(transfer.getRecipient().getUsername())
                .amount(transfer.getAmount())
                .note(transfer.getNote())
                .build());
        eventPublisher.publishEvent(new ScheduledTransferMade(payment.getId()));

        transfer.setLastPayment(payment);
        transfer.setNextDate(transfer.getFrequency().after(transfer.getFirstDay(), transfer.getNextDate()));
        scheduleRepository.save(transfer);

        return true;
    }

    private ScheduledTransfer lockOwn(User owner, UUID id) {
        return scheduleRepository.lockByIdAndOwnerId(id, owner.getId())
                .orElseThrow(() -> new NotFoundException("Scheduled transfer by id " + id + " not found"));
    }
}
