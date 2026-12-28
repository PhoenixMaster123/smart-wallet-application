// SettlementService of the application: settling up in a group, straight away,
// with a request, or with what was paid in cash.

import { nowIso, payInto, persist, receivingWallet, rows, walletsOf } from './store.js?v=2.33.1';
import { groupById, ownState, personById, settle } from './group-book.js?v=2.33.1';
import { NOT_IN_IT } from './groups.js?v=2.33.1';
import { debtsOf } from './debts.js?v=2.33.1';
import { ask, pay, priceFrom, suggestedWallet } from './requests.js?v=2.33.1';
import { convert } from './rates.js?v=2.33.1';
import { t } from './texts.js?v=2.33.1';

const requestById = (requestId) => rows('requests').find(({ id }) => id === requestId);
const openIn = (groupId) => rows('requests').filter(({ status, settles }) => status === 'OPEN' && settles?.groupId === groupId);

/** The request for what somebody owes somebody else in a group that is still open. */
const requestFor = (groupId, { from, to }) =>
  openIn(groupId).find(({ requesterId, payerId }) => requesterId === to.id && payerId === from.id);

const end = (request, status) => Object.assign(request, { status, answeredOn: nowIso() });

/** What would arrive with somebody, and where. Null if they cannot receive anything at the moment. */
function arriving({ to, amount }, currency) {
  const into = receivingWallet(personById(to.id), currency);
  return into ? { into, amount: convert(amount, currency, into.currency), currency: into.currency } : null;
}

/** The wallets it could come from, or go to: { wallet, amount, suggested } */
function choicesFor(debt, reader, currency) {
  const wallets = walletsOf(reader.id);
  if (debt.toGet) {
    const usable = wallets.filter(({ status }) => status === 'ACTIVE');
    const suggested = usable.find((wallet) => wallet.currency === currency) ?? usable[0];
    return wallets.map((wallet) => (
      { wallet, amount: convert(debt.amount, currency, wallet.currency), suggested: wallet === suggested }));
  }
  const needed = debt.toPay && arriving(debt, currency);
  return needed ? wallets.map((wallet) => (
    { wallet, amount: priceFrom(wallet, needed), suggested: wallet === suggestedWallet(needed, wallets) })) : [];
}

/** What is left to pay in a group, beginning with what this person has to do with. */
export function openDebts(reader, { group, people }) {
  return debtsOf(people).map((debt) => {
    const own = { ...debt, toPay: debt.from.id === reader.id, toGet: debt.to.id === reader.id };
    const request = requestFor(group.id, debt);
    return {
      ...own,
      asked: request ? { amount: request.settles.amount, askedOn: request.createdOn } : null,
      askedFor: request?.settles.amount === debt.amount,
      choices: choicesFor(own, reader, group.currency),
    };
  }).sort((a, b) => Number(b.toPay || b.toGet) - Number(a.toPay || a.toGet));
}

/** The debt between the reader and somebody else, or why there is none. */
function debtWith(person, groupId, side, memberId) {
  const state = ownState(person, groupId);
  if (!state) {
    return NOT_IN_IT;
  }
  const { group, people } = state;
  const other = side === 'to' ? 'from' : 'to';
  const debt = debtsOf(people).find((one) => one[side].member === memberId && one[other].id === person.id);
  return debt ? { group, debt } : haveChanged(group);
}

const haveChanged = (group) => ({ error: t('The amounts in %s have changed. Look at them again.', group.name) });

const tooLittle = (currency) => ({ error: t('This is too little to convert it to %s.', currency) });

/** A request for it is answered with that. */
export function payDebt(person, groupId, memberId, walletId) {
  const { group, debt, error } = debtWith(person, groupId, 'to', memberId);
  if (error) {
    return { error };
  }
  const needed = arriving(debt, group.currency);
  if (!needed) {
    return { error: t('%s cannot receive money at the moment.', debt.to.username) };
  }
  if (needed.amount === 0) {
    return tooLittle(needed.currency);
  }
  const payment = payInto(personById(debt.to.id), needed.into, needed.amount, person, walletId, group.name);
  if (payment.error) {
    return payment;
  }
  const request = requestFor(groupId, debt);
  if (request) {
    end(request, request.settles.amount === debt.amount ? 'PAID' : 'CANCELLED');
  }
  settle(group, debt, 'PAID', person, payment.transaction.id);
  return payment;
}

/** Asks somebody for what they owe. If they are asked already, only for another amount, that request ends. */
export function askForDebt(person, groupId, memberId, walletId) {
  const { group, debt, error } = debtWith(person, groupId, 'from', memberId);
  if (error) {
    return { error };
  }
  const before = requestFor(groupId, debt);
  if (before?.settles.amount === debt.amount) {
    return { error: t('You have already asked %s for this.', debt.from.username) };
  }
  const wallet = walletsOf(person.id).find(({ id }) => id === walletId);
  if (!wallet) {
    return { field: 'wallet', error: t('Choose a wallet') };
  }
  const amount = convert(debt.amount, group.currency, wallet.currency);
  if (amount === 0) {
    return tooLittle(wallet.currency);
  }
  const asked = ask(person, { username: debt.from.username, amount, wallet: walletId, note: group.name });
  if (asked.error) {
    return asked;
  }
  if (before) {
    end(before, 'CANCELLED');
  }
  requestById(asked.request.id).settles = { groupId, amount: debt.amount };
  persist();
  return asked;
}

/** Somebody has got their money in another way, for example in cash. */
export function markAsPaid(person, groupId, memberId) {
  const { group, debt, error } = debtWith(person, groupId, 'from', memberId);
  if (error) {
    return { error };
  }
  const request = requestFor(groupId, debt);
  if (request) {
    end(request, 'CANCELLED');
  }
  settle(group, debt, 'CASH', person);
  return { group, debt };
}

/** Whether somebody still owes what they were asked for. The bill could have been deleted since then. */
const isOwed = (person, { requesterId, settles }) => debtsOf(ownState(person, settles.groupId).people)
  .some(({ from, to, amount }) => from.id === person.id && to.id === requesterId && amount >= settles.amount);

/** Pays a request, which may be one that somebody was sent from a group. */
export function payRequest(person, requestId, walletId) {
  const request = requestById(requestId);
  const { settles, requesterId } = request ?? {};
  if (settles && request.status === 'OPEN' && request.payerId === person.id && !isOwed(person, request)) {
    return haveChanged(groupById(settles.groupId));
  }
  const payment = pay(person, requestId, walletId);
  if (!payment.error && settles) {
    settle(groupById(settles.groupId), { from: person, to: { id: requesterId }, amount: settles.amount }, 'PAID', person,
      payment.transaction.id);
  }
  return payment;
}

/** For somebody who leaves: they no longer pay what they are asked for there, and get nothing any more. */
export function endRequestsOf(person, groupId) {
  openIn(groupId).forEach((request) => {
    if (request.requesterId === person.id) {
      end(request, 'CANCELLED');
    } else if (request.payerId === person.id) {
      end(request, 'DECLINED');
    }
  });
}
