package app.transaction.model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.util.UUID;

/**
 * The card a payment was made with, as it was called at that moment. A copy and
 * not a reference, because the card may have been deleted since.
 */
@Embeddable
public record CardUsed(
        @Column(name = "card_id") UUID id,
        @Column(name = "card_name", length = 30) String name,
        @Column(name = "card_last_four", length = 4) String lastFour) {

    /** "Everyday •• 0421" */
    public String label() {
        return "%s •• %s".formatted(name, lastFour);
    }
}
