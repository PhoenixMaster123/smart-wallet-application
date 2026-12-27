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
import app.notification.model.Notification;
import app.notification.model.NotificationKind;
import app.notification.repository.NotificationRepository;
import app.user.model.User;
import app.web.view.ViewFormat;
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

    private final NotificationRepository notificationRepository;
    private final GroupMemberRepository memberRepository;
    private final GroupBillRepository billRepository;
    private final BillShareRepository shareRepository;
    private final ViewFormat format;

    @Autowired
    public GroupNotifier(NotificationRepository notificationRepository, GroupMemberRepository memberRepository,
                         GroupBillRepository billRepository, BillShareRepository shareRepository,
                         ViewFormat format) {
        this.notificationRepository = notificationRepository;
        this.memberRepository = memberRepository;
        this.billRepository = billRepository;
        this.shareRepository = shareRepository;
        this.format = format;
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(GroupInvitationSent event) {

        // It may have been withdrawn right after that
        memberRepository.findById(event.memberId()).filter(Predicate.not(GroupMember::isJoined)).ifPresent(member ->
                tell(member.getPerson(), NotificationKind.GROUP_INVITATION,
                        "%s invites you to %s".formatted(
                                member.getInvitedBy().getUsername(), member.getGroup().getName()),
                        "Join it to share bills, or decline the invitation.", linkTo(member)));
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
                (joined ? "%s is in %s now" : "%s declined your invitation to %s").formatted(person, group.getName()),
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
                        "%s marked your %s in %s as paid".formatted(
                                bill.getAddedBy().getUsername(), amountOf(bill), bill.getGroup().getName()),
                        "You no longer owe it to them.", linkTo(bill.getGroup()));
                case WRITTEN_OFF -> tellAboutLeaving(bill, shares.get(0).getPerson());
                default -> { }  // The money that arrives is the news
            }
        });
    }

    private void tellAboutNew(GroupBill bill, List<BillShare> shares) {

        User payer = bill.getPaidBy();

        involvedIn(bill, shares).forEach((person, share) -> {
            boolean ownPayment = person.getId().equals(payer.getId());
            String paid = "%s has paid %s".formatted(payer.getUsername(), amountOf(bill));
            if (ownPayment) {
                paid = "You have paid " + amountOf(bill);
            }

            tellUnless(bill.getAddedBy(), person, NotificationKind.GROUP_BILL,
                    "%s added %s to %s".formatted(
                            bill.getAddedBy().getUsername(), bill.getDescription(), bill.getGroup().getName()),
                    paid + (share == null ? " for the others." : ". Your share is %s.".formatted(
                            amountOf(share, bill))), linkTo(bill.getGroup()));
        });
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
                "%s has closed the account and left %s".formatted(leaving.getUsername(), bill.getGroup().getName()),
                "The %s that %s is written off.".formatted(
                        amountOf(bill), owedByThem ? "they owed you" : "you owed them"), linkTo(bill.getGroup()));
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(BillRemoved event) {

        GroupBill bill = event.bill();
        String group = bill.getGroup().getName();

        if (bill.getKind() == BillKind.CASH) {
            tell(bill.getPaidBy(), NotificationKind.GROUP_BILL_REMOVED,
                    "Your %s in %s is no longer marked as paid".formatted(amountOf(bill), group),
                    "You owe it to %s again.".formatted(event.by().getUsername()), linkTo(bill.getGroup()));
            return;
        }
        involvedIn(bill, event.shares()).forEach((person, share) ->
                tellUnless(event.by(), person, NotificationKind.GROUP_BILL_REMOVED,
                        "%s removed %s from %s".formatted(event.by().getUsername(), bill.getDescription(), group),
                        share == null ? "You had paid it for the others."
                                : "Your share of it was %s.".formatted(amountOf(share, bill)),
                        linkTo(bill.getGroup())));
    }

    /** @param by who has done it, and knows it already */
    private void tellUnless(User by, User person, NotificationKind kind, String title, String detail, String link) {
        if (!by.getId().equals(person.getId())) {
            tell(person, kind, title, detail, link);
        }
    }

    private void tell(User person, NotificationKind kind, String title, String detail, String link) {
        // They may have closed their account at the same moment
        if (!person.isClosed()) {
            notificationRepository.save(Notification.builder()
                    .owner(person)
                    .kind(kind)
                    .title(title)
                    .detail(detail)
                    .link(link)
                    .createdOn(LocalDateTime.now())
                    .build());
        }
    }

    private String amountOf(GroupBill bill) {
        return amountOf(bill.getAmount(), bill);
    }

    private String amountOf(BigDecimal amount, GroupBill bill) {
        return format.exact(amount, bill.getGroup().getCurrency());
    }

    private static String linkTo(BillGroup group) {
        return GROUP_LINK.formatted(group.getId());
    }

    private static String linkTo(GroupMember member) {
        return INVITATION_LINK.formatted(member.getId());
    }
}
