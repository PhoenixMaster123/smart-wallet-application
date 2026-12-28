// PocketService of the application: money put aside from a wallet.

import {
  canBeSent, charge, credit, localIso, nowIso, persist, rows, transfer, uuid, walletsOf,
} from './store.js?v=2.33.1';
import {
  hasMoney, membersOf, ofOwner, owedBy, ownerOf, personOf, takeFrom,
} from './pocket-members.js?v=2.33.1';
import { inEuro } from './rates.js?v=2.33.1';
import { reachProblem } from './dates.js?v=2.33.1';
import { tell } from './notifications.js?v=2.33.1';
import { said, t } from './texts.js?v=2.33.1';

const cents = (amount) => Math.round(amount * 100);

/** In the order they were created. */
export function pocketsOf(user) {
  return rows('pockets').filter((pocket) => pocket.ownerId === user.id);
}

export function walletOf(pocket) {
  return walletsOf(pocket.ownerId).find((wallet) => wallet.id === pocket.walletId);
}

/** What the pockets of the user hold together, in euros. */
export function inPockets(user) {
  return pocketsOf(user)
    .reduce((sum, pocket) => sum + cents(inEuro(pocket.balance, walletOf(pocket).currency)), 0) / 100;
}

/** How many times the change of a card payment can go in. */
export const ROUND_UP_TIMES = [1, 2, 3, 5, 10];

export const roundUpTimesOf = ({ roundUpTimes }) => roundUpTimes ?? 1;

/** Pocket.getRoundUpOf: what goes in when a card pays this price. Nothing if it is a whole amount. */
export const roundUpOf = (pocket, price) => (((100 - (cents(price) % 100)) % 100) * roundUpTimesOf(pocket)) / 100;

/** Whether card payments from its wallet are rounded up into it. */
export const isCollecting = (pocket) => walletOf(pocket).roundUpsInto === pocket.id;

/** What the pockets that belong to one wallet hold, in its currency. */
export function besideWallet(wallet) {
  return rows('pockets').filter((pocket) => pocket.walletId === wallet.id)
    .reduce((sum, pocket) => sum + cents(pocket.balance), 0) / 100;
}

const today = (now) => localIso(now).slice(0, 10);

/** ChronoUnit.MONTHS.between */
function wholeMonths(now, date) {
  const [year, month, day] = date.split('-').map(Number);
  return (year - now.getFullYear()) * 12 + month - 1 - now.getMonth() - (day < now.getDate() ? 1 : 0);
}

/** How far a pocket is: Pocket.getMissing, isReached, getPercent and getNeededPerMonth. */
export function progressOf({ balance, targetAmount, targetDate }, now = new Date()) {
  const target = cents(targetAmount ?? 0);
  const missing = Math.max(target - cents(balance), 0);
  const months = targetDate ? wholeMonths(now, targetDate) : 0;
  return {
    missing: missing / 100,
    reached: target > 0 && missing === 0,
    percent: target > 0 ? Math.floor((Math.min(cents(balance), target) * 100) / target) : 0,
    perMonth: months >= 1 && missing > 0 ? Math.ceil(missing / months) / 100 : null,
    late: Boolean(targetDate) && targetDate < today(now),
  };
}

/** How much goes in by itself on the next date: never more than what is missing to the target. */
export function nextSaving(pocket) {
  return pocket.targetAmount === null ? pocket.saving.amount : Math.min(pocket.saving.amount, progressOf(pocket).missing);
}

/** However a pocket has come to its target, nothing more goes in by itself then. */
function endSavingIfReached(pocket) {
  if (pocket.saving && progressOf(pocket).reached) {
    pocket.saving = null;
    tell(pocket.ownerId, 'TARGET_REACHED', `${pocket.id}-${nowIso()}`, {
      title: said('%s has reached its target', pocket.name),
      detail: said('You have the %s you wanted. Nothing more goes in by itself.', { amount: pocket.targetAmount, currency: walletOf(pocket).currency }),
      link: 'pockets.html',
    });
  }
}

/** Adds what has just left the wallet. */
export function putIn(pocket, amount) {
  pocket.balance = (cents(pocket.balance) + cents(amount)) / 100;
  endSavingIfReached(pocket);
}

function dateProblem(date) {
  if (!date) {
    return null;
  }
  const error = date <= today(new Date()) ? t('Choose a day in the future') : reachProblem(date);
  return error && { field: 'targetDate', error };
}

const frozen = (wallet) => (wallet.status === 'ACTIVE' ? null : t('%s is frozen. Unfreeze it first.', wallet.nickname));

export function createPocket(user, { name, wallet, targetAmount, targetDate }) {
  const from = walletsOf(user.id).find(({ id }) => id === wallet);
  if (!from) {
    return { field: 'wallet', error: t('Choose a wallet') };
  }
  if (from.sharedOn) {
    return { field: 'wallet', error: t('A pocket belongs to one person. Choose a wallet of your own.') };
  }
  if (frozen(from)) {
    return { field: 'wallet', error: frozen(from) };
  }
  const problem = dateProblem(targetDate);
  if (problem) {
    return problem;
  }

  const pocket = {
    id: uuid(),
    ownerId: user.id,
    walletId: from.id,
    name,
    balance: 0.00,
    targetAmount,
    targetDate,
    createdOn: nowIso(),
  };
  rows('pockets').push(pocket);
  persist();
  return { pocket };
}

function ownPocket(user, pocketId) {
  return pocketsOf(user).find((pocket) => pocket.id === pocketId);
}

/** Changes the name and the target. The date a pocket already has may have passed. */
export function editPocket(user, pocketId, { name, targetAmount, targetDate }) {
  const pocket = ownPocket(user, pocketId);
  const problem = targetDate === pocket.targetDate ? null : dateProblem(targetDate);
  if (problem) {
    return problem;
  }
  Object.assign(pocket, { name, targetAmount, targetDate });
  endSavingIfReached(pocket);
  persist();
  return { pocket };
}

export const purpose = (pocket, direction) => ({
  description: `${direction} pocket ${pocket.name}`,
  category: 'POCKET',
  counterparty: pocket.name,
});

export function moveIn(user, pocketId, amount) {
  const pocket = ownPocket(user, pocketId);
  const wallet = walletOf(pocket);
  if (frozen(wallet)) {
    return { error: frozen(wallet) };
  }
  if (wallet.balance < amount) {
    return { error: t('There is not that much in %s', wallet.nickname) };
  }
  putIn(pocket, amount);
  charge(user, wallet.id, amount, purpose(pocket, 'To'));
  return { pocket, wallet };
}

export function takeOut(user, pocketId, amount) {
  const pocket = ownPocket(user, pocketId);
  const wallet = walletOf(pocket);
  if (pocket.balance < amount) {
    return { error: t('There is not that much in %s', pocket.name) };
  }
  if (frozen(wallet)) {
    return { error: frozen(wallet) };
  }
  // That theirs is used is news for the others
  takeFrom(pocket, amount).forEach((member) => tell(member.personId, 'POCKET_USED', `${member.id}-${nowIso()}`, {
    title: said('%s has taken %s out of %s', user.username, { amount, currency: wallet.currency }, pocket.name),
    detail: said('%s of yours is still in it.', { amount: member.remaining, currency: wallet.currency }),
    link: 'pockets.html',
  }));
  credit(user, wallet.id, amount, purpose(pocket, 'From'));
  return { pocket, wallet };
}

/** Lets card payments from its wallet be rounded up into this pocket instead of any other, or ends that. */
export function setRoundUps(user, pocketId, on) {
  const pocket = ownPocket(user, pocketId);
  const wallet = walletOf(pocket);
  if (on) {
    wallet.roundUpsInto = pocket.id;
  } else if (isCollecting(pocket)) {
    wallet.roundUpsInto = null;
  }
  persist();
  return { pocket, wallet };
}

/** Lets the change go into the pocket several times, or once again. */
export function setRoundUpTimes(user, pocketId, times) {
  const pocket = ownPocket(user, pocketId);
  pocket.roundUpTimes = times;
  persist();
  return pocket;
}

/**
 * Moves what the price was short of the next whole amount into a pocket, as many times as its owner wants. If
 * no pocket collects or that much is not left, nothing moves.
 */
export function roundUp(user, payment) {
  const wallet = walletsOf(user.id).find(({ id }) => id === payment.sender);
  const pocket = pocketsOf(user).find(({ id }) => id === wallet.roundUpsInto);
  const change = pocket ? roundUpOf(pocket, payment.amount) : 0;
  if (change === 0 || wallet.balance < change) {
    return;
  }
  putIn(pocket, change);
  pocket.roundedUp = (cents(pocket.roundedUp ?? 0) + cents(change)) / 100;
  charge(user, wallet.id, change, {
    description: `Round-up to pocket ${pocket.name}`,
    category: 'ROUND_UP',
    counterparty: pocket.name,
    roundUpOf: payment.id,
  });
}

/**
 * Money leaves a pocket for its wallet, and goes on from there to those who have
 * added it. So the wallet and its statement explain where it has gone. Returns
 * why that is not possible, or null.
 */
function returnMoney(pocket, amount, owed) {
  const wallet = walletOf(pocket);
  const without = owed.find((member) => !canBeSent(personOf(member), member.remaining, wallet.currency));
  if (without) {
    return t('%s cannot get their money back at the moment, so nothing has changed. '
      + 'Try it again later, or take it out and settle it with them.', personOf(without).username);
  }
  if (amount > 0) {
    if (frozen(wallet)) {
      return frozen(wallet);
    }
    credit(ownerOf(pocket), wallet.id, amount, purpose(pocket, 'From'));
  }
  owed.forEach((member) => transfer(ownerOf(pocket), wallet.id, personOf(member).username, member.remaining, pocket.name));
  return null;
}

/** Sends somebody who saves in the pocket as well what is left of theirs. Returns why that is not possible, or null. */
export function giveBack(member) {
  const pocket = rows('pockets').find(({ id }) => id === member.pocketId);
  const amount = member.remaining;
  const error = hasMoney(member) ? returnMoney(pocket, amount, [member]) : null;
  if (error === null) {
    pocket.balance = (cents(pocket.balance) - cents(amount)) / 100;
    member.added = (cents(member.added) - cents(amount)) / 100;
    member.remaining = 0;
  }
  return error;
}

/** What goes back to whom when it is closed: to its wallet, and to everybody who still has something in it. */
export function partsOf(pocket) {
  return [
    { to: walletOf(pocket).nickname, amount: ofOwner(pocket) },
    ...owedBy(pocket).map((member) => ({ to: personOf(member).username, amount: member.remaining })),
  ].filter(({ amount }) => amount > 0);
}

/** Removes the pocket. What is in it goes back to where it came from. */
export function closePocket(user, pocketId) {
  const pocket = ownPocket(user, pocketId);
  const wallet = walletOf(pocket);
  const returned = partsOf(pocket);
  const error = returnMoney(pocket, pocket.balance, owedBy(pocket));
  if (error) {
    return { error };
  }
  setRoundUps(user, pocketId, false);
  membersOf(pocket).forEach((member) => rows('members').splice(rows('members').indexOf(member), 1));
  rows('pockets').splice(rows('pockets').indexOf(pocket), 1);
  persist();
  return { pocket, wallet, returned };
}
