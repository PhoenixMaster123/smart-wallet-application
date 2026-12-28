// Notifier and NotificationCentre of the application: what people are told
// about what happened without them, and what of it they have seen.
//
// The application is told by events. The demo looks through what is new
// whenever a page opens, which also covers the history it starts with.

import { nowIso, persist, PLANS, rows } from './store.js?v=2.33.0';
import { SEEN_UNTIL } from './seed.js?v=2.33.0';
import { budgetChanges, nameOf } from './budgets.js?v=2.33.0';
import { labelOf } from './devices.js?v=2.33.0';
import { shorten } from './rates.js?v=2.33.0';
import { FREQUENCIES } from './schedules.js?v=2.33.0';
import { said, whyFailed } from './texts.js?v=2.33.0';

const SHOWN = 50;

/** NotificationKind: what stands for them. A warning says that something did not work, or that money runs out. */
const KINDS = {
  MONEY_RECEIVED: { icon: 'arrow-down-left' },
  REQUEST_RECEIVED: { icon: 'hand-coins' },
  REQUEST_DECLINED: { icon: 'hand-coins' },
  CARD_DECLINED: { icon: 'credit-card', warning: true },
  SHOP_CHARGED: { icon: 'calendar-sync' },
  BUDGET_CLOSE: { icon: 'gauge' },
  BUDGET_REACHED: { icon: 'gauge', warning: true },
  SCHEDULE_PAID: { icon: 'calendar-clock' },
  SCHEDULE_FAILED: { icon: 'calendar-clock', warning: true },
  SCHEDULE_ENDED: { icon: 'calendar-clock' },
  PLAN_DUE: { icon: 'crown' },
  PLAN_RENEWED: { icon: 'crown' },
  PLAN_ENDED: { icon: 'crown' },
  PLAN_UNPAID: { icon: 'crown', warning: true },
  SAVING_FAILED: { icon: 'piggy-bank', warning: true },
  TARGET_REACHED: { icon: 'piggy-bank' },
  POCKET_INVITATION: { icon: 'users' },
  POCKET_JOINED: { icon: 'users' },
  POCKET_DECLINED: { icon: 'users' },
  POCKET_LEFT: { icon: 'users' },
  POCKET_USED: { icon: 'users' },
  GROUP_INVITATION: { icon: 'users' },
  GROUP_JOINED: { icon: 'users' },
  GROUP_DECLINED: { icon: 'users' },
  GROUP_BILL: { icon: 'receipt-text' },
  GROUP_BILL_REMOVED: { icon: 'receipt-text' },
  GROUP_SETTLED: { icon: 'circle-check' },
  WALLET_INVITATION: { icon: 'users' },
  WALLET_JOINED: { icon: 'users' },
  WALLET_DECLINED: { icon: 'users' },
  WALLET_LEFT: { icon: 'users' },
  WALLET_USED: { icon: 'wallet' },
  RATE_REACHED: { icon: 'bell-ring' },
  EXCHANGE_DONE: { icon: 'repeat' },
  EXCHANGE_FAILED: { icon: 'repeat', warning: true },
  NEW_BROWSER: { icon: 'shield-check' },
};

const userById = (userId) => rows('users').find(({ id }) => id === userId);
const walletById = (walletId) => rows('wallets').find(({ id }) => id === walletId);
const quote = (note) => (note ? said('“%s”', note) : null);
const amountOf = ({ amount, currency }) => ({ amount, currency });
const inEuro = (amount) => ({ amount, currency: 'EUR' });
const paymentPage = ({ id }) => `transaction.html?id=${encodeURIComponent(id)}`;

/** Where somebody who is invited to a pocket can join it. */
export const invitationLink = ({ id }) => `pockets.html#${id}`;

/** The same for a group that shares its bills, and the page of the group. */
export const groupInvitationLink = ({ id }) => `groups.html#${id}`;
export const groupPage = ({ groupId }) => `group.html?id=${encodeURIComponent(groupId)}`;

/** And for a wallet of two people. */
export const walletInvitationLink = ({ id }) => `wallets.html#${id}`;

/** Everybody is told once about the same thing. What they are told is written in their language when they read it. */
export function tell(ownerId, kind, about, { title, detail, link, createdOn = nowIso() }) {
  const { told } = rows('news');
  const id = `${kind}-${about}`;
  if (!told.some((notification) => notification.id === id)) {
    told.push({ id, ownerId, kind, title, detail, link, createdOn, readOn: createdOn < SEEN_UNTIL ? createdOn : null });
  }
}

const newsOf = (state) => ({ CLOSE: 'BUDGET_CLOSE', USED_UP: 'BUDGET_REACHED', EXCEEDED: 'BUDGET_REACHED' })[state] ?? null;

/** Only the payment that takes a budget to its next level is worth a word. */
function tellAboutBudgets(payment) {
  for (const { budget, before, after } of budgetChanges(payment)) {
    const news = newsOf(after.state);
    if (news !== null && news !== newsOf(before.state)) {
      const name = said(nameOf(budget).toLowerCase());
      const close = news === 'BUDGET_CLOSE';
      tell(payment.ownerId, news, `${budget.id}-${payment.id}`, {
        title: close ? said('You have used %d%% of your budget for %s', after.percent, name) : said('Your budget for %s is used up', name),
        detail: said(close ? '%s of %s left this month' : 'You have spent %s of %s this month',
          inEuro(close ? after.left : after.spent), inEuro(budget.amount)),
        link: 'budgets.html',
        createdOn: payment.createdOn,
      });
    }
  }
}

/** WalletNotifier.describe: what the other one has done with the wallet that they share. */
function describeUse(payment, wallet) {
  const { type, category, madeBy, counterparty } = payment;
  const paid = amountOf(payment);
  const own = madeBy === counterparty;
  if (type === 'DEPOSIT') {
    return category === 'TOP_UP' || own ? said('wallet|%s added %s to %s', madeBy, paid, wallet)
      : said('wallet|%s sent %s to %s', counterparty, paid, wallet);
  }
  if (own) {
    return said('%s took %s out of %s', madeBy, paid, wallet);
  }
  if (category === 'SUBSCRIPTION') {
    return said('%s paid %s for a plan', madeBy, paid);
  }
  return said(category === 'TRANSFER' ? '%s sent %s to %s' : '%s paid %s at %s', madeBy, paid, counterparty);
}

/** Where it came from, if the title does not say that, and the note. */
function detailOfUse({ type, madeBy, counterparty, note }, wallet) {
  if (type === 'WITHDRAWAL' && madeBy !== counterparty) {
    return note ? said('wallet|From %s. “%s”', wallet, note) : said('wallet|From %s.', wallet);
  }
  return quote(note);
}

/** What comes from the reader or goes to them is in another wallet of theirs as well, so they know about it. */
function tellAboutUse(payment) {
  const { ownerId, type, counterparty, createdOn } = payment;
  if (userById(ownerId).username !== counterparty) {
    const wallet = walletById(type === 'DEPOSIT' ? payment.receiver : payment.sender).nickname;
    tell(ownerId, 'WALLET_USED', payment.id,
      { title: describeUse(payment, wallet), detail: detailOfUse(payment, wallet), link: paymentPage(payment), createdOn });
  }
  if (type === 'WITHDRAWAL') {
    tellAboutBudgets(payment);
  }
}

function tellAboutPayment(payment) {
  if (payment.madeBy) {
    tellAboutUse(payment);
    return;
  }
  const { ownerId, counterparty, note, createdOn } = payment;
  const amount = amountOf(payment);
  const succeeded = payment.status === 'SUCCEEDED';
  const about = (kind, title, detail) => tell(ownerId, kind, payment.id, { title, detail, link: paymentPage(payment), createdOn });

  if (payment.type === 'DEPOSIT') {
    if (succeeded && payment.category === 'TRANSFER') {
      about('MONEY_RECEIVED', said('%s sent you %s', counterparty, amount), quote(note));
    }
    return;
  }

  if (payment.scheduled) {
    if (succeeded) {
      about('SCHEDULE_PAID', said('%s went to %s as scheduled', amount, counterparty), quote(note));
    } else {
      about('SCHEDULE_FAILED', said('%s to %s could not be sent as scheduled', amount, counterparty), whyFailed(payment));
    }
  }
  if (payment.recurring && succeeded) {
    about('SHOP_CHARGED', said('%s has charged %s', counterparty, amount),
      said('Your card %s has paid it, like %s.', payment.card.name, said(FREQUENCIES[payment.recurring].toLowerCase())));
  }
  if (payment.unsaved) {
    about('SAVING_FAILED', said('%s could not be put into %s', amount, counterparty), whyFailed(payment));
  }
  if (payment.awaited) {
    const { conversion: got, currency } = payment;
    if (succeeded) {
      about('EXCHANGE_DONE', said('%s was exchanged for %s', amount, amountOf(got)),
        said('The rate got to 1 %s = %s %s.', currency, { rate: shorten(got.rate) }, got.currency));
    } else {
      about('EXCHANGE_FAILED', said('%s could not be exchanged for %s', amount, got.currency), said('%s. It is not tried again.', whyFailed(payment)));
    }
  }
  if (payment.renewed) {
    const { type, until } = payment.renewed;
    about('PLAN_RENEWED', said('Your %s plan goes on until %s', PLANS.find((plan) => plan.type === type).name, { day: until }),
      said('%s was paid for it.', amount));
  }
  if (succeeded) {
    tellAboutBudgets(payment);
  } else if (payment.card) {
    about('CARD_DECLINED', said('Your card %s was declined', payment.card.name), said('%s at %s. %s.', amount, counterparty, whyFailed(payment)));
  }
}

function tellAboutRequest(request) {
  const [requester, payer] = [request.requesterId, request.payerId].map(userById);
  const amount = { amount: request.amount, currency: walletById(request.walletId).currency };
  const link = `requests.html#${request.id}`;
  const detail = quote(request.note);

  tell(payer.id, 'REQUEST_RECEIVED', request.id,
    { title: said('%s asks you for %s', requester.username, amount), detail, link, createdOn: request.createdOn });

  if (request.status === 'DECLINED') {
    tell(requester.id, 'REQUEST_DECLINED', request.id,
      { title: said('%s declined your request for %s', payer.username, amount), detail, link, createdOn: request.answeredOn });
  }
  if (request.status !== 'OPEN') {
    // Nobody has to look at it any more
    const asked = rows('news').told.find(({ id }) => id === `REQUEST_RECEIVED-${request.id}`);
    asked.readOn ??= request.answeredOn;
  }
}

function tellAboutInvitation(member) {
  const pocket = rows('pockets').find(({ id }) => id === member.pocketId);
  tell(member.personId, 'POCKET_INVITATION', `${member.id}-${member.invitedOn}`, {
    title: said('%s invites you to save for %s', userById(pocket.ownerId).username, pocket.name),
    detail: said('Join, or decline the invitation.'),
    link: invitationLink(member),
    createdOn: member.invitedOn,
  });
}

function tellAboutGroupInvitation(member) {
  tell(member.personId, 'GROUP_INVITATION', member.id, {
    title: said('%s invites you to %s', userById(member.inviterId).username, rows('groups').find(({ id }) => id === member.groupId).name),
    detail: said('Join it to share bills, or decline the invitation.'),
    link: groupInvitationLink(member),
    createdOn: member.createdOn,
  });
}

function tellAboutWalletInvitation(wallet) {
  tell(wallet.invitedId, 'WALLET_INVITATION', `${wallet.id}-${wallet.invitedOn}`, {
    title: said('%s invites you to share %s', userById(wallet.ownerId).username, wallet.nickname),
    detail: said('Both of you can use the money in it. Join, or decline the invitation.'),
    link: walletInvitationLink(wallet),
    createdOn: wallet.invitedOn,
  });
}

/** Whoever has paid it and whoever has a share: { personId, amount }. The amount is null for somebody without a share. */
export function involvedIn({ payerId, shares }) {
  const amounts = new Map([[payerId, null], ...shares.map(({ personId, amount }) => [personId, amount])]);
  return [...amounts].map(([personId, amount]) => ({ personId, amount }));
}

/** Only those hear of it who have something to do with it. */
function tellAboutBill(bill) {
  const { name, currency } = rows('groups').find(({ id }) => id === bill.groupId);
  const [payer, adder] = [bill.payerId, bill.adderId].map(userById);
  const amount = { amount: bill.amount, currency };
  const about = (personId, kind, title, detail) => tell(personId, kind, `${bill.id}-${personId}`,
    { title, detail, link: groupPage(bill), createdOn: bill.createdOn });

  if (bill.kind === 'BILL') {
    const describe = (personId, share) => {
      if (share === null) {
        return said('You have paid %s for the others.', amount);
      }
      return personId === payer.id ? said('You have paid %s. Your share is %s.', amount, { amount: share, currency })
        : said('%s has paid %s. Your share is %s.', payer.username, amount, { amount: share, currency });
    };
    involvedIn(bill).filter(({ personId }) => personId !== adder.id).forEach(({ personId, amount: share }) =>
      about(personId, 'GROUP_BILL', said('bill|%s added %s to %s', adder.username, bill.description, name), describe(personId, share)));
  }
  if (bill.kind === 'CASH') {
    about(payer.id, 'GROUP_SETTLED', said('%s marked your %s in %s as paid', adder.username, amount, name), said('You no longer owe it to them.'));
  }
  if (bill.kind === 'WRITTEN_OFF') {
    const owedByThem = payer.id === adder.id;
    about(owedByThem ? bill.shares[0].personId : payer.id, 'GROUP_SETTLED',
      said('%s has closed the account and left %s', adder.username, name),
      said(owedByThem ? 'The %s that they owed you is written off.' : 'The %s that you owed them is written off.', amount));
  }
}

/** KnownBrowsers.loggedIn: all of them are new, but the first one that somebody uses is no news. */
function tellAboutDevices({ id: ownerId, devices = [] }) {
  devices.forEach((device) => tell(ownerId, 'NEW_BROWSER', device.id, {
    title: said('New login with %s', labelOf(device)),
    detail: said('If that was not you, change your password.'),
    link: 'security.html',
    createdOn: device.since,
  }));
}

/** Tells people about everything that has happened since the last time. */
export function tellNews() {
  const news = rows('news');
  const payments = rows('transactions');
  for (; news.payments < payments.length; news.payments += 1) {
    tellAboutPayment(payments[news.payments]);
  }
  rows('requests').forEach(tellAboutRequest);
  rows('members').filter(({ status }) => status === 'INVITED').forEach(tellAboutInvitation);
  rows('groupMembers').filter(({ joinedOn }) => !joinedOn).forEach(tellAboutGroupInvitation);
  rows('wallets').filter(({ invitedId }) => invitedId).forEach(tellAboutWalletInvitation);
  rows('bills').forEach(tellAboutBill);
  rows('users').forEach(tellAboutDevices);
  persist();
}

function notificationsOf(user) {
  return rows('news').told.filter(({ ownerId }) => ownerId === user.id);
}

/** The latest first. The one told last wins if two are from the same second. */
export function latestNotifications(user) {
  return notificationsOf(user)
    .reverse()
    .sort((a, b) => b.createdOn.localeCompare(a.createdOn))
    .slice(0, SHOWN)
    .map((notification) => ({ ...notification, ...KINDS[notification.kind], unread: notification.readOn === null }));
}

export function countUnread(user) {
  return notificationsOf(user).filter(({ readOn }) => readOn === null).length;
}

/** Marks one as read, and tells where it leads. Null if there is none like that. */
export function markAsRead(user, notificationId) {
  const notification = notificationsOf(user).find(({ id }) => id === notificationId);
  if (!notification) {
    return null;
  }
  notification.readOn ??= nowIso();
  persist();
  return notification.link;
}

/** NotificationRepository.markAsRead: everything about one thing that needs no answer any more. */
export function markLinkAsRead(ownerId, link) {
  rows('news').told.filter((notification) => notification.ownerId === ownerId && notification.link === link)
    .forEach((notification) => {
      notification.readOn ??= nowIso();
    });
}

export function markAllAsRead(user) {
  notificationsOf(user).forEach((notification) => {
    notification.readOn ??= nowIso();
  });
  persist();
}
