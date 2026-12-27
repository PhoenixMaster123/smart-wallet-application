// SharedWalletService of the application: wallets for two people. Both can use
// all of the money, and everybody is in one of them at most.

import {
  createWallet, nowIso, otherIn, persist, personNamed, rows, walletsOf,
} from './store.js?v=2.32.0';
import { markLinkAsRead, tell, walletInvitationLink } from './notifications.js?v=2.32.0';

const NO_INVITATION = { error: 'This invitation is no longer open.' };

const userById = (userId) => rows('users').find(({ id }) => id === userId);
const hasMoney = ({ balance }) => balance > 0;

/** The one that they share with somebody, or that is meant for that. */
export const sharedWalletOf = (person) => walletsOf(person.id).find(({ sharedOn }) => sharedOn) ?? null;

/** The wallets that this person could join, the latest first, with who has invited them. */
export function invitationsOf(person) {
  return rows('wallets')
    .filter(({ invitedId }) => invitedId === person.id)
    .map(({ id, nickname, currency, ownerId, updatedOn }) => (
      { id, name: nickname, currency, from: userById(ownerId).username, updatedOn }))
    .reverse()
    .sort((a, b) => b.updatedOn.localeCompare(a.updatedOn));
}

/** The name of the one who is invited to it and has not answered yet, or null. */
export const invitedTo = ({ invitedId }) => (invitedId ? userById(invitedId).username : null);

/** Why this person cannot open or join another one, or null. */
function otherProblem(person, action) {
  const wallet = sharedWalletOf(person);
  return wallet && {
    error: `You already have a wallet for two: ${wallet.nickname}. `
      + `${otherIn(wallet, person.id) ? 'Leave' : 'Close'} it before you ${action} another one.`,
  };
}

/** UserService.getOther: anybody but themselves. */
function somebodyElse(user, username) {
  const found = personNamed(username, 'username');
  return found.user?.id === user.id
    ? { field: 'username', error: "This is your own username. Enter somebody else's." } : found;
}

function setInvited(wallet, person) {
  Object.assign(wallet, { invitedId: person.id, invitedOn: nowIso(), updatedOn: nowIso() });
  persist();
}

/** Opens an empty wallet and invites somebody. It can be used before they have answered. */
export function openShared(user, { nickname, currency, username }) {
  const problem = otherProblem(user, 'open');
  if (problem) {
    return problem;
  }
  const { user: person, ...unknown } = somebodyElse(user, username);
  if (!person) {
    return unknown;
  }
  const wallet = createWallet(user, nickname, currency, { sharedOn: nowIso() });
  setInvited(wallet, person);
  return { wallet, person };
}

const ownShared = (user, walletId) => walletsOf(user.id).find(({ id, sharedOn }) => id === walletId && sharedOn);

export function invite(user, walletId, username) {
  const wallet = ownShared(user, walletId);
  const { user: person, ...unknown } = somebodyElse(user, username);
  if (!person) {
    return unknown;
  }
  const refused = (error) => ({ field: 'username', error });
  const other = otherIn(wallet, user.id);
  if (other) {
    return refused(`Only two people can share a wallet, and ${other.username} is in it.`);
  }
  if (invitedTo(wallet)) {
    return refused(`${invitedTo(wallet)} is invited already. Take that back first.`);
  }
  setInvited(wallet, person);
  return { wallet, person };
}

/** There is nothing left to do about it, so it should not count as unread. */
function endInvitation(wallet) {
  const person = userById(wallet.invitedId);
  markLinkAsRead(person.id, walletInvitationLink(wallet));
  Object.assign(wallet, { invitedId: null, invitedOn: null, updatedOn: nowIso() });
  return person;
}

/** Whoever has opened it is told what the other one does. */
function tellOwner({ id, ownerId }, kind, title, detail = null) {
  tell(ownerId, kind, `${id}-${nowIso()}`, { title, detail, link: 'wallets.html' });
}

/** Returns who was invited until then. */
export function withdraw(user, walletId) {
  const wallet = ownShared(user, walletId);
  const other = otherIn(wallet, user.id);
  if (other) {
    return { error: `${other.username} is in it already.` };
  }
  if (!wallet.invitedId) {
    return { error: 'Nobody is invited.' };
  }
  const person = endInvitation(wallet);
  persist();
  return { person };
}

const invitingWallet = (person, walletId) =>
  rows('wallets').find(({ id, invitedId }) => id === walletId && invitedId === person.id);

export function join(person, walletId) {
  const wallet = invitingWallet(person, walletId);
  if (!wallet) {
    return NO_INVITATION;
  }
  const problem = otherProblem(person, 'join');
  if (problem) {
    return problem;
  }
  Object.assign(wallet, { partnerId: person.id, partnerSince: nowIso() });
  endInvitation(wallet);
  tellOwner(wallet, 'WALLET_JOINED', `${person.username} shares ${wallet.nickname} with you now`);
  persist();
  return { wallet, other: userById(wallet.ownerId) };
}

function refuse(wallet, person) {
  endInvitation(wallet);
  tellOwner(wallet, 'WALLET_DECLINED', `${person.username} declined your invitation to ${wallet.nickname}`);
}

export function declineInvitation(person, walletId) {
  const wallet = invitingWallet(person, walletId);
  if (!wallet) {
    return NO_INVITATION;
  }
  refuse(wallet, person);
  persist();
  return { wallet };
}

/** Everything of theirs that takes money out of it, or lets some arrive there. */
function endWhatUsesIt(person, { id: walletId }) {
  const theirs = ({ ownerId }) => ownerId === person.id;
  const cards = rows('cards').filter((card) => theirs(card) && card.walletId === walletId).map(({ id }) => id);
  const remove = (kind, isGone) => rows(kind).splice(0, Infinity, ...rows(kind).filter((row) => !isGone(row)));

  remove('recurring', ({ cardId }) => cards.includes(cardId));
  remove('cards', ({ id }) => cards.includes(id));
  remove('schedules', (schedule) => theirs(schedule) && schedule.walletId === walletId);
  remove('orders', (order) => theirs(order) && [order.fromId, order.toId].includes(walletId));
  rows('requests')
    .filter((request) => request.status === 'OPEN' && request.requesterId === person.id && request.walletId === walletId)
    .forEach((request) => Object.assign(request, { status: 'CANCELLED', answeredOn: nowIso() }));
}

function goOut(person, wallet) {
  const other = otherIn(wallet, person.id);
  endWhatUsesIt(person, wallet);

  if (other) {
    const since = wallet.ownerId === person.id ? wallet.partnerSince : wallet.ownerSince;
    Object.assign(wallet, { ownerId: other.id, ownerSince: since, partnerId: null, partnerSince: null });
    tellOwner(wallet, 'WALLET_LEFT', `${person.username} has left ${wallet.nickname}`,
      'What is in it is yours now. You can invite somebody else.');
  } else {
    if (wallet.invitedId) {
      endInvitation(wallet);
    }
    // What was paid into it stays in the history of others, so it is not deleted
    Object.assign(wallet, { ownerId: null, status: 'INACTIVE' });
  }
  wallet.updatedOn = nowIso();
}

/**
 * The money stays with the other one. Whoever is alone in it has to take it out first, and closes it.
 * `shown` is how much the page said that they leave behind.
 */
export function leave(person, walletId, shown) {
  const wallet = ownShared(person, walletId);
  const alone = !otherIn(wallet, person.id);
  if (shown !== wallet.balance) {
    return { error: `The balance of ${wallet.nickname} has changed. Look at it again before you leave.` };
  }
  if (alone && hasMoney(wallet)) {
    return { error: `There is still money in ${wallet.nickname}. Move it to another wallet first.` };
  }
  goOut(person, wallet);
  persist();
  return { wallet, alone };
}

/** For somebody who closes their account. */
export function leaveAll(person) {
  rows('wallets').filter(({ invitedId }) => invitedId === person.id).forEach((wallet) => refuse(wallet, person));
  const wallet = sharedWalletOf(person);
  if (wallet) {
    goOut(person, wallet);
  }
}
