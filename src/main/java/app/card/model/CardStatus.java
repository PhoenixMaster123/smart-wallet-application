package app.card.model;

public enum CardStatus {
    ACTIVE,

    /** Declines every payment until its owner unfreezes it. */
    FROZEN,

    /** A single-use card that has paid. Nothing brings it back. */
    USED
}
