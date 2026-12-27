package app.event;

import app.pocket.model.PocketMember;

import java.math.BigDecimal;

/**
 * The owner of a pocket has taken out more than their own part.
 *
 * @param member somebody whose part has become smaller by that
 * @param amount all that was taken out
 */
public record SharedMoneyUsed(PocketMember member, BigDecimal amount) {
}
