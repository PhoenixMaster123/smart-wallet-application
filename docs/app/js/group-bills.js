// GroupBillService of the application: what the people of a group have paid for
// each other.

import { nowIso, persist, rows, transactionById } from './store.js?v=2.32.0';
import { billsIn, inIt, ownState, personById, write } from './group-book.js?v=2.32.0';
import { NOT_IN_IT } from './groups.js?v=2.32.0';
import { latestBills } from './activity.js?v=2.32.0';
import { groupPage, involvedIn, tell } from './notifications.js?v=2.32.0';
import { divide } from './split.js?v=2.32.0';
import { exact } from './format.js?v=2.32.0';

const BILLS_PER_PAGE = 20;

export const isSettlement = ({ kind }) => kind !== 'BILL';

/** What it comes to for this person, or null if they have nothing to do with it. */
export const shareOf = ({ shares }, person) => shares.find(({ personId }) => personId === person.id)?.amount ?? null;

/** "Dinner", or for what settles something "boris99 paid you", the way this person reads it. */
export function titleOf(bill, reader) {
  if (!isSettlement(bill)) {
    return bill.description;
  }
  const [{ personId: receiverId }] = bill.shares;
  return `${bill.payerId === reader.id ? 'You' : personById(bill.payerId).username} ${
    bill.kind === 'WRITTEN_OFF' ? 'owed' : 'paid'} ${receiverId === reader.id ? 'you' : personById(receiverId).username}`;
}

/** The latest entries of a group: { bills, page, pages }. After the last page there is only the last one again. */
export function pageOf(groupId, wanted) {
  // The one written last wins if two are from the same second
  const bills = billsIn(groupId).reverse()
    .sort((a, b) => b.paidOn.localeCompare(a.paidOn) || b.createdOn.localeCompare(a.createdOn));
  const pages = Math.max(1, Math.ceil(bills.length / BILLS_PER_PAGE));
  const page = Math.min(Math.max(1, wanted), pages);
  return { bills: bills.slice((page - 1) * BILLS_PER_PAGE, page * BILLS_PER_PAGE), page, pages };
}

/**
 * What an amount comes to for each of these people, in whole cents that add up to
 * it. Whoever has paid bears the first cent that is left over, and then those who
 * have joined earlier.
 */
export function shareAmong(amount, payer, people) {
  const inOrder = [...people.filter(({ id }) => id === payer.id), ...people.filter(({ id }) => id !== payer.id)];
  return divide(amount, inOrder, false).shares;
}

/**
 * What somebody has bought. Money that went to a person or a pocket is no bill, and what somebody else has paid
 * from a wallet for two is theirs to share.
 */
export const isBill = ({ card, status, madeBy }) => Boolean(card) && status === 'SUCCEEDED' && !madeBy;

const isKnown = (groupId, transactionId) => billsIn(groupId).some((bill) => bill.transactionId === transactionId);

/** The latest card payments of somebody that are not in the group yet. */
export const paymentsToShare = (person, groupId) => latestBills(person).filter(({ id }) => !isKnown(groupId, id));

/** `paidBy` and `people` are ids of members. What comes from somebody's own activity was paid by them. */
export function addBill(person, groupId, { amount, description, paidBy, people: wanted, payment: paymentId }) {
  const state = ownState(person, groupId);
  if (!state) {
    return NOT_IN_IT;
  }
  const { group } = state;
  const payment = paymentId ? transactionById(paymentId) : null;
  if (paymentId && !(payment?.ownerId === person.id && isBill(payment))) {
    return { field: 'amount', error: 'Only what was paid with a card can be added from the activity' };
  }
  if (paymentId && isKnown(groupId, paymentId)) {
    return { field: 'amount', error: `This payment is already in ${group.name}` };
  }

  const payer = payment ? inIt(state, person) : state.people.find(({ member }) => member === paidBy);
  if (!payer) {
    return { field: 'paidBy', error: 'Choose who has paid' };
  }
  const people = state.people.filter(({ member }) => wanted.includes(member));
  if (people.length === 0) {
    return { field: 'people', error: 'Choose who takes part' };
  }
  const shares = shareAmong(amount, payer, people);
  if (shares.some((share) => share.amount === 0)) {
    return { field: 'amount', error: `This is too little to split it between ${people.length} people` };
  }

  const bill = write({
    groupId, kind: 'BILL', payerId: payer.id, adderId: person.id, amount, description,
    paidOn: payment?.createdOn ?? nowIso(), transactionId: payment?.id ?? null,
    shares: shares.map((share) => ({ personId: share.person.id, amount: share.amount })),
  });
  return { bill, group };
}

/**
 * Whether this person can take an entry out again: whoever has added or paid a
 * bill, and whoever has marked something as paid. What was paid through the
 * application stays, and so does everything that somebody has to do with who is
 * no longer here: they would owe something, or get it back.
 */
export function canRemove(state, { kind, payerId, adderId, shares }, person) {
  const own = kind === 'CASH' ? adderId === person.id : kind === 'BILL' && [payerId, adderId].includes(person.id);
  return own && [payerId, ...shares.map(({ personId }) => personId)].every((id) => inIt(state, { id }));
}

function tellAboutRemoval(bill, by, { currency, name }) {
  const show = (amount) => exact(amount, currency);
  const about = (personId, title, detail) => tell(personId, 'GROUP_BILL_REMOVED', `${bill.id}-${personId}`,
    { title, detail, link: groupPage(bill) });
  if (bill.kind === 'CASH') {
    about(bill.payerId, `Your ${show(bill.amount)} in ${name} is no longer marked as paid`,
      `You owe it to ${by.username} again.`);
    return;
  }
  involvedIn(bill).filter(({ personId }) => personId !== by.id).forEach(({ personId, amount }) =>
    about(personId, `${by.username} removed ${bill.description} from ${name}`,
      amount === null ? 'You had paid it for the others.' : `Your share of it was ${show(amount)}.`));
}

/** For a mistake. */
export function removeBill(person, groupId, billId) {
  const state = ownState(person, groupId);
  const bill = state && billsIn(groupId).find(({ id }) => id === billId);
  if (!bill || !canRemove(state, bill, person)) {
    return { error: 'This cannot be removed.' };
  }
  tellAboutRemoval(bill, person, state.group);
  rows('bills').splice(rows('bills').indexOf(bill), 1);
  persist();
  return { bill };
}
