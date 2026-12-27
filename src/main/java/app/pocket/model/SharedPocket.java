package app.pocket.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * A pocket and the others who save in it. All of its money counts as its owner's, and nobody else can take it out.
 * But it remembers what came from whom, so everybody gets back what is left of theirs when it is closed.
 *
 * @param members everybody but the owner
 */
public record SharedPocket(Pocket pocket, List<PocketMember> members) {

    public boolean isShared() {
        return !members.isEmpty();
    }

    /** What is still in it of the money that others have added. */
    public BigDecimal getOfOthers() {
        return sum(PocketMember::getRemaining);
    }

    public BigDecimal getOfOwner() {
        return pocket.getBalance().subtract(getOfOthers());
    }

    /** What did not come from others, since the pocket is shared. */
    public BigDecimal getAddedByOwner() {
        return pocket.getBalance().add(pocket.getTakenOut()).subtract(sum(PocketMember::getAdded));
    }

    /** Those who get something back when it is closed. */
    public List<PocketMember> getOwed() {
        return members.stream().filter(PocketMember::hasMoney).toList();
    }

    /**
     * What the owner has put in is used first. If that is not enough, the others share the rest by how much they still
     * have in it, exactly to the cent.
     *
     * @return those of whose money something was used
     */
    public List<PocketMember> takeOut(BigDecimal amount) {

        BigDecimal before = getOfOthers();
        BigDecimal after = pocket.getBalance().subtract(amount).min(before);
        pocket.setBalance(pocket.getBalance().subtract(amount));
        pocket.setTakenOut(pocket.getTakenOut().add(amount));

        List<PocketMember> used = new ArrayList<>();
        BigDecimal sumBefore = BigDecimal.ZERO;
        BigDecimal sumAfter = BigDecimal.ZERO;

        for (PocketMember member : getOwed()) {
            // Rounding the sums and not the parts, so what is lost with one of them is there for the next
            sumBefore = sumBefore.add(member.getRemaining());
            BigDecimal rounded = after.multiply(sumBefore).divide(before, 2, RoundingMode.DOWN);
            BigDecimal remaining = rounded.subtract(sumAfter);
            sumAfter = rounded;

            if (remaining.compareTo(member.getRemaining()) < 0) {
                member.setRemaining(remaining);
                used.add(member);
            }
        }
        return used;
    }

    private BigDecimal sum(Function<PocketMember, BigDecimal> part) {
        return members.stream().map(part).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
