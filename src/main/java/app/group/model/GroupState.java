package app.group.model;

import app.group.model.Debts.Debt;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * A group with everybody in it and what they get back or owe.
 *
 * @param people  in the order they have joined
 * @param invited those who have not accepted yet
 */
public record GroupState(BillGroup group, List<GroupPerson> people, List<GroupPerson> invited) {

    /** Who still has to pay whom. */
    public List<Debt<GroupPerson>> getDebts() {

        Map<GroupPerson, BigDecimal> balances = new LinkedHashMap<>();
        people.forEach(person -> balances.put(person, person.balance()));

        return Debts.of(balances);
    }

    /** Everybody, beginning with the one who reads it. */
    public List<GroupPerson> getPeopleFor(UUID personId) {
        return Stream.concat(Stream.of(of(personId)),
                people.stream().filter(person -> !person.id().equals(personId))).toList();
    }

    public Optional<GroupPerson> find(UUID member) {
        return people.stream().filter(person -> person.member().equals(member)).findFirst();
    }

    /** Whether all of these are still in the group. */
    public boolean hasAll(Collection<UUID> personIds) {
        return people.stream().map(GroupPerson::id).toList().containsAll(personIds);
    }

    /**
     * Whether this person can take an entry out again: whoever has added or paid a bill, and whoever has marked
     * something as paid. What was paid through the application stays, and so does everything that somebody has to do
     * with who is no longer here: they would owe something, or get it back.
     */
    public boolean canRemove(BillEntry bill, UUID personId) {
        return (bill.kind() == BillKind.CASH && personId.equals(bill.adder())
                || bill.kind() == BillKind.BILL && List.of(bill.payer(), bill.adder()).contains(personId))
                && hasAll(List.of(bill.payer())) && hasAll(bill.shares().stream().map(ShareEntry::person).toList());
    }

    /** Somebody who is in the group for sure. */
    public GroupPerson of(UUID personId) {
        return people.stream().filter(person -> person.id().equals(personId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Not in this group: " + personId));
    }
}
