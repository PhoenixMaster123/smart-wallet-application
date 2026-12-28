package app.notification.service;

import app.event.BillAdded;
import app.event.BillRemoved;
import app.event.GroupInvitationEnded;
import app.event.GroupInvitationSent;
import app.event.InvitationOutcome;
import app.group.model.BillGroup;
import app.group.model.BillKind;
import app.group.model.BillShare;
import app.group.model.GroupBill;
import app.group.model.GroupMember;
import app.group.repository.BillShareRepository;
import app.group.repository.GroupBillRepository;
import app.group.repository.GroupMemberRepository;
import app.language.Money;
import app.language.Text;
import app.notification.model.NotificationKind;
import app.notification.repository.NotificationRepository;
import app.user.model.User;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Tells people what others have changed in their groups, the same way as the {@link Notifier}. Only those hear of a
 * bill who have something to do with it.
 */
@Component
public class GroupNotifier {

    private static final String GROUP_LINK = "/groups/%s";
    private static final String INVITATION_LINK = "/groups#%s";

    private final NotificationCentre notificationCentre;
    private final NotificationRepository notificationRepository;
    private final GroupMemberRepository memberRepository;
    private final GroupBillRepository billRepository;
    private final BillShareRepository shareRepository;

    @Autowired
    public GroupNotifier(NotificationCentre notificationCentre, NotificationRepository notificationRepository,
                         GroupMemberRepository memberRepository, GroupBillRepository billRepository,
                         BillShareRepository shareRepository) {
        this.notificationCentre = notificationCentre;
        this.notificationRepository = notificationRepository;
        this.memberRepository = memberRepository;
        this.billRepository = billRepository;
        this.shareRepository = shareRepository;
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(GroupInvitationSent event) {

        // It may have been withdrawn right after that
        memberRepository.findById(event.memberId()).filter(Predicate.not(GroupMember::isJoined)).ifPresent(member ->
                tell(member.getPerson(), NotificationKind.GROUP_INVITATION,
                        Text.of("%s invites you to %s",
                                member.getInvitedBy().getUsername(), member.getGroup().getName()),
                        Text.of("Join it to share bills, or decline the invitation."), linkTo(member)));
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(GroupInvitationEnded event) {

        GroupMember member = event.member();
        BillGroup group = member.getGroup();
        User inviter = member.getInvitedBy();
        String person = member.getPerson().getUsername();

        // There is nothing left to do about it, so it should not count as unread
        notificationRepository.markAsRead(member.getPerson().getId(), linkTo(member), LocalDateTime.now());

        // Whoever has withdrawn it knows that, and whoever has left the group cannot see it any more
        if (event.outcome() == InvitationOutcome.WITHDRAWN || !isIn(group, inviter)) {
            return;
        }
        boolean joined = event.outcome() == InvitationOutcome.JOINED;

        tell(inviter, joined ? NotificationKind.GROUP_JOINED : NotificationKind.GROUP_DECLINED,
                Text.of(joined ? "%s is in %s now" : "%s declined your invitation to %s", person, group.getName()),
                null, linkTo(group));
    }

    private boolean isIn(BillGroup group, User person) {
        return memberRepository.findByGroupIdAndPersonId(group.getId(), person.getId())
                .filter(GroupMember::isJoined).isPresent();
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(BillAdded event) {

        // It may have been removed right after that
        billRepository.findById(event.billId()).ifPresent(bill -> {
            List<BillShare> shares = shareRepository.findAllByBillId(bill.getId());

            switch (bill.getKind()) {
                case BILL -> tellAboutNew(bill, shares);
                case CASH -> tell(bill.getPaidBy(), NotificationKind.GROUP_SETTLED,
                        Text.of("%s marked your %s in %s as paid",
                                bill.getAddedBy().getUsername(), amountOf(bill), bill.getGroup().getName()),
                        Text.of("You no longer owe it to them."), linkTo(bill.getGroup()));
                case WRITTEN_OFF -> tellAboutLeaving(bill, shares.get(0).getPerson());
                default -> { }  // The money that arrives is the news
            }
        });
    }

    private void tellAboutNew(GroupBill bill, List<BillShare> shares) {

        User payer = bill.getPaidBy();

        involvedIn(bill, shares).forEach((person, share) ->
                tellUnless(bill.getAddedBy(), person, NotificationKind.GROUP_BILL,
                        Text.of("bill|%s added %s to %s",
                                bill.getAddedBy().getUsername(), bill.getDescription(), bill.getGroup().getName()),
                        describe(bill, person.getId().equals(payer.getId()), share), linkTo(bill.getGroup())));
    }

    /** @param share null if the one who has paid it did that only for the others */
    private static Text describe(GroupBill bill, boolean ownPayment, BigDecimal share) {
        if (share == null) {
            return Text.of("You have paid %s for the others.", amountOf(bill));
        }
        return ownPayment ? Text.of("You have paid %s. Your share is %s.", amountOf(bill), amountOf(share, bill))
                : Text.of("%s has paid %s. Your share is %s.",
                        bill.getPaidBy().getUsername(), amountOf(bill), amountOf(share, bill));
    }

    /** Whoever has paid it and whoever has a share, with that share or null. */
    private static Map<User, BigDecimal> involvedIn(GroupBill bill, List<BillShare> shares) {

        Map<UUID, User> people = new LinkedHashMap<>();
        Map<UUID, BigDecimal> amounts = new LinkedHashMap<>();
        people.put(bill.getPaidBy().getId(), bill.getPaidBy());
        shares.forEach(share -> {
            people.put(share.getPerson().getId(), share.getPerson());
            amounts.put(share.getPerson().getId(), share.getAmount());
        });

        Map<User, BigDecimal> involved = new LinkedHashMap<>();
        people.forEach((id, person) -> involved.put(person, amounts.get(id)));

        return involved;
    }

    /** @param receiver the one who would have got the money */
    private void tellAboutLeaving(GroupBill bill, User receiver) {

        User leaving = bill.getAddedBy();
        boolean owedByThem = bill.getPaidBy().getId().equals(leaving.getId());

        tell(owedByThem ? receiver : bill.getPaidBy(), NotificationKind.GROUP_SETTLED,
                Text.of("%s has closed the account and left %s", leaving.getUsername(), bill.getGroup().getName()),
                Text.of(owedByThem ? "The %s that they owed you is written off."
                        : "The %s that you owed them is written off.", amountOf(bill)), linkTo(bill.getGroup()));
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(BillRemoved event) {

        GroupBill bill = event.bill();
        String group = bill.getGroup().getName();

        if (bill.getKind() == BillKind.CASH) {
            tell(bill.getPaidBy(), NotificationKind.GROUP_BILL_REMOVED,
                    Text.of("Your %s in %s is no longer marked as paid", amountOf(bill), group),
                    Text.of("You owe it to %s again.", event.by().getUsername()), linkTo(bill.getGroup()));
            return;
        }
        involvedIn(bill, event.shares()).forEach((person, share) ->
                tellUnless(event.by(), person, NotificationKind.GROUP_BILL_REMOVED,
                        Text.of("%s removed %s from %s", event.by().getUsername(), bill.getDescription(), group),
                        share == null ? Text.of("You had paid it for the others.")
                                : Text.of("Your share of it was %s.", amountOf(share, bill)),
                        linkTo(bill.getGroup())));
    }

    /** @param by who has done it, and knows it already */
    private void tellUnless(User by, User person, NotificationKind kind, Text title, Text detail, String link) {
        if (!by.getId().equals(person.getId())) {
            tell(person, kind, title, detail, link);
        }
    }

    private void tell(User person, NotificationKind kind, Text title, Text detail, String link) {
        notificationCentre.tell(person, kind, title, detail, link, LocalDateTime.now());
    }

    private static Money amountOf(GroupBill bill) {
        return amountOf(bill.getAmount(), bill);
    }

    private static Money amountOf(BigDecimal amount, GroupBill bill) {
        return new Money(amount, bill.getGroup().getCurrency());
    }

    private static String linkTo(BillGroup group) {
        return GROUP_LINK.formatted(group.getId());
    }

    private static String linkTo(GroupMember member) {
        return INVITATION_LINK.formatted(member.getId());
    }
}
