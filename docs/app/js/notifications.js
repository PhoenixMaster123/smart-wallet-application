// Notifier and NotificationCentre of the application: what people are told
// about what happened without them, and what of it they have seen.
//
// The application is told by events. The demo looks through what is new
// whenever a page opens, which also covers the history it starts with.

import { nowIso, persist, PLANS, rows } from './store.js?v=2.32.0';
import { SEEN_UNTIL } from './seed.js?v=2.32.0';
import { budgetChanges, nameOf } from './budgets.js?v=2.32.0';
import { date, exact, rateText } from './format.js?v=2.32.0';
import { FREQUENCIES } from './schedules.js?v=2.32.0';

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
const quote = (note) => (note ? `“${note}”` : null);
const paymentPage = ({ id }) => `transaction.html?id=${encodeURIComponent(id)}`;

/** Where somebody who is invited to a pocket can join it. */
export const invitationLink = ({ id }) => `pockets.html#${id}`;

/** The same for a group that shares its bills, and the page of the group. */
export const groupInvitationLink = ({ id }) => `groups.html#${id}`;
export const groupPage = ({ groupId }) => `group.html?id=${encodeURIComponent(groupId)}`;

/** And for a wallet of two people. */
export const walletInvitationLink = ({ id }) => `wallets.html#${id}`;

/** Everybody is told once about the same thing. */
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
      const name = nameOf(budget).toLowerCase();
      const close = news === 'BUDGET_CLOSE';
      tell(payment.ownerId, news, `${budget.id}-${payment.id}`, {
        title: close ? `You have used ${after.percent}% of your budget for ${name}` : `Your budget for ${name} is used up`,
        detail: close ? `${exact(after.left)} of ${exact(budget.amount)} left this month`
          : `You have spent ${exact(after.spent)} of ${exact(budget.amount)} this month`,
        link: 'budgets.html',
        createdOn: payment.createdOn,
      });
    }
  }
}

/** WalletNotifier.describe: what the other one has done with the wallet that they share. */
function describeUse({ type, category, madeBy, counterparty, amount, currency }, wallet) {
  const paid = exact(amount, currency);
  const own = madeBy === counterparty;
  if (type === 'DEPOSIT') {
    return category === 'TOP_UP' || own ? `${madeBy} added ${paid} to ${wallet}` : `${counterparty} sent ${paid} to ${wallet}`;
  }
  if (own) {
    return `${madeBy} took ${paid} out of ${wallet}`;
  }
  if (category === 'SUBSCRIPTION') {
    return `${madeBy} paid ${paid} for a plan`;
  }
  return category === 'TRANSFER' ? `${madeBy} sent ${paid} to ${counterparty}` : `${madeBy} paid ${paid} at ${counterparty}`;
}

/** What comes from the reader or goes to them is in another wallet of theirs as well, so they know about it. */
function tellAboutUse(payment) {
  const { ownerId, type, madeBy, counterparty, note, createdOn } = payment;
  if (userById(ownerId).username !== counterparty) {
    const wallet = walletById(type === 'DEPOSIT' ? payment.receiver : payment.sender).nickname;
    const details = [type === 'WITHDRAWAL' && madeBy !== counterparty && `From ${wallet}.`, quote(note)].filter(Boolean);
    tell(ownerId, 'WALLET_USED', payment.id,
      { title: describeUse(payment, wallet), detail: details.join(' ') || null, link: paymentPage(payment), createdOn });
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
  const amount = exact(payment.amount, payment.currency);
  const succeeded = payment.status === 'SUCCEEDED';
  const about = (kind, title, detail) => tell(ownerId, kind, payment.id, { title, detail, link: paymentPage(payment), createdOn });

  if (payment.type === 'DEPOSIT') {
    if (succeeded && payment.category === 'TRANSFER') {
      about('MONEY_RECEIVED', `${counterparty} sent you ${amount}`, quote(note));
    }
    return;
  }

  if (payment.scheduled) {
    if (succeeded) {
      about('SCHEDULE_PAID', `${amount} went to ${counterparty} as scheduled`, quote(note));
    } else {
      about('SCHEDULE_FAILED', `${amount} to ${counterparty} could not be sent as scheduled`, payment.failureReason);
    }
  }
  if (payment.recurring && succeeded) {
    about('SHOP_CHARGED', `${counterparty} has charged ${amount}`,
      `Your card ${payment.card.name} has paid it, like ${FREQUENCIES[payment.recurring].toLowerCase()}.`);
  }
  if (payment.unsaved) {
    about('SAVING_FAILED', `${amount} could not be put into ${counterparty}`, payment.failureReason);
  }
  if (payment.awaited) {
    const { conversion: got, currency } = payment;
    if (succeeded) {
      about('EXCHANGE_DONE', `${amount} was exchanged for ${exact(got.amount, got.currency)}`,
        `The rate got to ${rateText(got.rate, currency, got.currency)}.`);
    } else {
      about('EXCHANGE_FAILED', `${amount} could not be exchanged for ${got.currency}`, `${payment.failureReason}. It is not tried again.`);
    }
  }
  if (payment.renewed) {
    const { type, until } = payment.renewed;
    about('PLAN_RENEWED', `Your ${PLANS.find((plan) => plan.type === type).name} plan goes on until ${date(until)}`,
      `${amount} was paid for it.`);
  }
  if (succeeded) {
    tellAboutBudgets(payment);
  } else if (payment.card) {
    about('CARD_DECLINED', `Your card ${payment.card.name} was declined`, `${amount} at ${counterparty}. ${payment.failureReason}.`);
  }
}

function tellAboutRequest(request) {
  const [requester, payer] = [request.requesterId, request.payerId].map(userById);
  const amount = exact(request.amount, walletById(request.walletId).currency);
  const link = `requests.html#${request.id}`;
  const detail = quote(request.note);

  tell(payer.id, 'REQUEST_RECEIVED', request.id,
    { title: `${requester.username} asks you for ${amount}`, detail, link, createdOn: request.createdOn });

  if (request.status === 'DECLINED') {
    tell(requester.id, 'REQUEST_DECLINED', request.id,
      { title: `${payer.username} declined your request for ${amount}`, detail, link, createdOn: request.answeredOn });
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
    title: `${userById(pocket.ownerId).username} invites you to save for ${pocket.name}`,
    detail: 'Join, or decline the invitation.',
    link: invitationLink(member),
    createdOn: member.invitedOn,
  });
}

function tellAboutGroupInvitation(member) {
  tell(member.personId, 'GROUP_INVITATION', member.id, {
    title: `${userById(member.inviterId).username} invites you to ${rows('groups').find(({ id }) => id === member.groupId).name}`,
    detail: 'Join it to share bills, or decline the invitation.',
    link: groupInvitationLink(member),
    createdOn: member.createdOn,
  });
}

function tellAboutWalletInvitation(wallet) {
  tell(wallet.invitedId, 'WALLET_INVITATION', `${wallet.id}-${wallet.invitedOn}`, {
    title: `${userById(wallet.ownerId).username} invites you to share ${wallet.nickname}`,
    detail: 'Both of you can use the money in it. Join, or decline the invitation.',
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
  const amount = exact(bill.amount, currency);
  const about = (personId, kind, title, detail) => tell(personId, kind, `${bill.id}-${personId}`,
    { title, detail, link: groupPage(bill), createdOn: bill.createdOn });

  if (bill.kind === 'BILL') {
    involvedIn(bill).filter(({ personId }) => personId !== adder.id).forEach(({ personId, amount: share }) => {
      const paid = `${personId === payer.id ? 'You have' : `${payer.username} has`} paid ${amount}`;
      about(personId, 'GROUP_BILL', `${adder.username} added ${bill.description} to ${name}`,
        share === null ? `${paid} for the others.` : `${paid}. Your share is ${exact(share, currency)}.`);
    });
  }
  if (bill.kind === 'CASH') {
    about(payer.id, 'GROUP_SETTLED', `${adder.username} marked your ${amount} in ${name} as paid`, 'You no longer owe it to them.');
  }
  if (bill.kind === 'WRITTEN_OFF') {
    const owedByThem = payer.id === adder.id;
    about(owedByThem ? bill.shares[0].personId : payer.id, 'GROUP_SETTLED',
      `${adder.username} has closed the account and left ${name}`,
      `The ${amount} that ${owedByThem ? 'they owed you' : 'you owed them'} is written off.`);
  }
}

/** KnownBrowsers.loggedIn: all of them are new, but the first one that somebody uses is no news. */
function tellAboutDevices({ id: ownerId, devices = [] }) {
  devices.forEach(({ id, browser, since }) => tell(ownerId, 'NEW_BROWSER', id, {
    title: `New login with ${browser}`,
    detail: 'If that was not you, change your password.',
    link: 'security.html',
    createdOn: since,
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
