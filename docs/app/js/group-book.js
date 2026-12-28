// GroupLedger of the application: who has paid what for whom in a group, and
// what everybody gets back or owes.

import { nowIso, persist, rows, uuid } from './store.js?v=2.33.1';
import { t } from './texts.js?v=2.33.1';

const cents = (amount) => Math.round(amount * 100);

export const personById = (personId) => rows('users').find(({ id }) => id === personId);
export const groupById = (groupId) => rows('groups').find(({ id }) => id === groupId);
export const billsIn = (groupId) => rows('bills').filter((bill) => bill.groupId === groupId);

/** BillKind: what an entry of a group stands for. All but the first one settle what somebody owes somebody else. */
export const BILL_KINDS = {
  BILL: { label: t('Paid'), icon: 'receipt-text' },
  // Through the application, so there is a payment for it that cannot be taken back
  PAID: { label: t('Settled'), icon: 'circle-check' },
  CASH: { label: t('Marked as paid'), icon: 'coins' },
  WRITTEN_OFF: { label: t('Written off'), icon: 'ban' },
};

/** What somebody gets back in a group, or owes if it is negative: what they have paid, without their shares. */
function balanceIn(groupId, person) {
  return billsIn(groupId).reduce((sum, { payerId, amount, shares }) => shares
    .filter(({ personId }) => personId === person)
    .reduce((left, share) => left - cents(share.amount), sum + (payerId === person ? cents(amount) : 0)), 0) / 100;
}

/** GroupState: everybody who has joined, in that order, and everybody who is invited. */
export function stateOf(group) {
  const members = rows('groupMembers').filter(({ groupId }) => groupId === group.id)
    .map(({ id: member, personId: id, joinedOn }) => ({
      member, id, username: personById(id).username, balance: balanceIn(group.id, id), joinedOn,
    }));
  return {
    group,
    people: members.filter(({ joinedOn }) => joinedOn).sort((a, b) => a.joinedOn.localeCompare(b.joinedOn)),
    invited: members.filter(({ joinedOn }) => !joinedOn),
  };
}

export const inIt = ({ people }, person) => people.find(({ id }) => id === person.id);

/** The same for somebody who is in it. For everybody else there is no such group. */
export function ownState(person, groupId) {
  const group = groupById(groupId);
  const state = group && stateOf(group);
  return state && inIt(state, person) ? state : null;
}

/** `shares` say what it comes to for everybody. Together they are the amount. */
export function write(bill) {
  const entry = { id: uuid(), description: null, transactionId: null, paidOn: nowIso(), createdOn: nowIso(), ...bill };
  rows('bills').push(entry);
  persist();
  return entry;
}

/** Whoever pays what they owe has paid something that is only for the one who gets it. */
export function settle(group, { from, to, amount }, kind, by, transactionId = null) {
  return write({
    groupId: group.id, kind, payerId: from.id, adderId: by.id, amount, transactionId, shares: [{ personId: to.id, amount }],
  });
}
