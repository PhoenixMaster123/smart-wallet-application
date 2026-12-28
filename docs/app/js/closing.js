// AccountClosingService of the application: leaving for good. What others still
// need stays: the payments, and the username in them.

import {
  activeSubscriptionOf, nowIso, otherIn, ownWalletsOf, rows, signOut, uuid, walletsOf,
} from './store.js?v=2.33.1';
import { pocketsOf } from './pockets.js?v=2.33.1';
import { leaveAll, withMoneyOf } from './shared-pockets.js?v=2.33.1';
import { leaveAll as leaveAllWallets } from './shared-wallets.js?v=2.33.1';
import { groupsOf, leaveAllGroups } from './groups.js?v=2.33.1';
import { tell } from './notifications.js?v=2.33.1';
import { confirm } from './security.js?v=2.33.1';
import { said } from './texts.js?v=2.33.1';

const hasMoney = ({ balance }) => balance > 0;

/** BeforeClosing: what somebody has to do first. */
export function leftToDo(user) {
  // The other one can go on using what they share
  const leftBehind = walletsOf(user.id).filter((wallet) => otherIn(wallet, user.id));
  const wallets = walletsOf(user.id).filter((wallet) => hasMoney(wallet) && !leftBehind.includes(wallet));
  const pockets = pocketsOf(user).filter(hasMoney);
  // Somebody has to stay who can let the others in
  const onlyAdmin = user.role === 'ADMIN'
    && !rows('users').some(({ id, role, active }) => id !== user.id && role === 'ADMIN' && active);
  return {
    wallets, pockets, onlyAdmin, leftBehind, staying: withMoneyOf(user), unsettled: groupsOf(user).filter(({ balance }) => balance !== 0),
    nothing: wallets.length === 0 && pockets.length === 0 && !onlyAdmin,
  };
}

function remove(kind, isGone) {
  const kept = rows(kind).filter((row) => !isGone(row));
  rows(kind).splice(0, rows(kind).length, ...kept);
}

/** They will not pay what they are asked for, and need nothing any more. */
function endRequests(user) {
  rows('requests')
    .filter(({ status, requesterId, payerId }) => status === 'OPEN' && [requesterId, payerId].includes(user.id))
    .forEach((request) => Object.assign(request, {
      status: request.payerId === user.id ? 'DECLINED' : 'CANCELLED', answeredOn: nowIso(),
    }));
}

/** What others have sent them once stays on their page. */
function endSchedules(user) {
  const toThem = ({ ownerId, recipientId, nextDate }) =>
    ownerId !== user.id && recipientId === user.id && nextDate !== null;
  rows('schedules').filter(toThem).forEach(({ id, ownerId, walletId, amount }) => tell(ownerId, 'SCHEDULE_ENDED', id, {
    title: said('%s to %s is no longer scheduled', { amount, currency: rows('wallets').find((wallet) => wallet.id === walletId).currency }, user.username),
    detail: said('They have closed their account.'),
    link: 'scheduled.html',
  }));
  remove('schedules', (schedule) => schedule.ownerId === user.id || toThem(schedule));
}

/** Returns { password: message }, or null if it is done. */
export function closeAccount(user, password) {
  const problem = confirm(user, password);
  if (problem) {
    return problem;
  }

  leaveAll(user);
  leaveAllWallets(user);
  leaveAllGroups(user);
  endRequests(user);
  endSchedules(user);
  const theirPockets = pocketsOf(user).map(({ id }) => id);
  remove('members', ({ pocketId }) => theirPockets.includes(pocketId));
  ['cards', 'recurring', 'blockedShops', 'pockets', 'budgets', 'alerts', 'orders', 'categoryRules'].forEach((kind) =>
    remove(kind, ({ ownerId }) => ownerId === user.id));
  const now = nowIso();
  Object.assign(activeSubscriptionOf(user.id), { status: 'COMPLETED', expiryOn: now });
  ownWalletsOf(user.id).forEach((wallet) => Object.assign(wallet, { status: 'INACTIVE', updatedOn: now }));

  // Only the username stays, so nobody else can be taken for them
  Object.assign(user, {
    firstName: '', lastName: '', email: '', profilePicture: '', country: null, password: uuid(), ownPassword: true,
    role: 'USER', active: false, closedOn: now, updatedOn: now, twoStep: null, devices: [], language: null,
  });
  signOut();
  return null;
}
