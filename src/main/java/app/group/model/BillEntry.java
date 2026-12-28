package app.group.model;

import app.language.Texts;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * A bill the way the page of its group shows it, without loading the people behind the names.
 *
 * @param description null if it settles something
 * @param payment     the payment of the one who has paid, if it was made with this application
 */
public record BillEntry(UUID id, BillKind kind, UUID payer, String paidBy, UUID adder, String addedBy,
                        String description, BigDecimal amount, LocalDateTime paidOn, UUID payment,
                        List<ShareEntry> shares) {

    /** For the query, which cannot ask for the shares at the same time. */
    public BillEntry(UUID id, BillKind kind, UUID payer, String paidBy, UUID adder, String addedBy,
                     String description, BigDecimal amount, LocalDateTime paidOn, UUID payment) {
        this(id, kind, payer, paidBy, adder, addedBy, description, amount, paidOn, payment, List.of());
    }

    public BillEntry with(List<ShareEntry> those) {
        return new BillEntry(id, kind, payer, paidBy, adder, addedBy, description, amount, paidOn, payment, those);
    }

    /** What it comes to for this person. Null if they have nothing to do with it. */
    public BigDecimal getShareOf(UUID person) {
        return shares.stream().filter(share -> share.person().equals(person)).map(ShareEntry::amount)
                .findFirst().orElse(null);
    }

    /** "Dinner", or for what settles something "boris99 paid you", the way this person reads it. */
    public String getTitle(UUID reader) {
        if (!kind.isSettlement()) {
            return description;
        }
        ShareEntry receiver = shares.get(0);

        boolean owed = kind == BillKind.WRITTEN_OFF;

        if (payer.equals(reader)) {
            return Texts.of(owed ? "You owed %s" : "You paid %s", receiver.username());
        }
        if (receiver.person().equals(reader)) {
            return Texts.of(owed ? "%s owed you" : "%s paid you", paidBy);
        }
        return Texts.of(owed ? "%s owed %s" : "%s paid %s", paidBy, receiver.username());
    }
}
