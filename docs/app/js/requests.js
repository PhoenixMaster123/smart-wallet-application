// PaymentRequestService and Split of the application: asking other people for
// money. A request is answered only while it is open.

import {
  nowIso, payInto, persist, rows, uuid, walletsOf,
} from './store.js?v=2.13.0';
import { price } from './rates.js?v=2.13.0';

const ANSWERED_SHOWN = 20;
const PEOPLE_PER_BILL = 20;

/** PaymentRequestStatus, and how it ended for the one who was asked and the one who asked. */
const STATUSES = {
  OPEN: { word: 'open' },
  PAID: { word: 'paid', toPay: 'You paid', asked: 'Paid' },
  DECLINED: { word: 'declined', toPay: 'You declined', asked: 'Declined' },
  CANCELLED: { word: 'cancelled', toPay: 'Taken back', asked: 'You cancelled' },
};

const cents = (amount) => Math.round(amount * 100);
const userById = (userId) => rows('users').find(({ id }) => id === userId);
const walletById = (walletId) => rows('wallets').find(({ id }) => id === walletId);

/** RequestEntry: a request the way one of its two people sees it. */
function entry(request, user) {
  const toPay = request.payerId === user.id;
  return {
    ...request,
    toPay,
    person: userById(toPay ? request.requesterId : request.payerId).username,
    currency: walletById(request.walletId).currency,
    outcome: STATUSES[request.status][toPay ? 'toPay' : 'asked'],
  };
}

/** The latest first. The one written last wins if two are from the same second. */
function entriesOf(user, isOpen, moment) {
  return rows('requests')
    .filter((request) => [request.requesterId, request.payerId].includes(user.id) && (request.status === 'OPEN') === isOpen)
    .map((request) => entry(request, user))
    .reverse()
    .sort((a, b) => b[moment].localeCompare(a[moment]));
}

/** What this user is asked for and what they ask for, as long as nobody has answered. */
export function openRequests(user) {
  return entriesOf(user, true, 'createdOn');
}

/** The latest ones that were paid, declined or cancelled. */
export function answeredRequests(user) {
  return entriesOf(user, false, 'answeredOn').slice(0, ANSWERED_SHOWN);
}

/** How many requests wait for this user to pay or decline them. */
export function countToPay(user) {
  return openRequests(user).filter(({ toPay }) => toPay).length;
}

/** What the request would take from a wallet. */
export function priceFrom(wallet, { amount, currency }) {
  return price(amount, currency, wallet.currency);
}

/** The wallet to pay it from: one with the same currency is better, but it has to have enough. */
export function suggestedWallet(request, wallets) {
  const enough = wallets.filter((wallet) => wallet.status === 'ACTIVE' && wallet.balance >= priceFrom(wallet, request));
  return enough.find(({ currency }) => currency === request.currency) ?? enough[0] ?? null;
}

/** The usernames in a text with commas or spaces between them. */
export function namesIn(text) {
  return [...new Set(text.split(/[,;\s]+/).filter(Boolean))];
}

/**
 * Split.of: a bill in whole cents that add up to exactly the total. Cents that
 * are left over are spread from the front, starting with the one who divides it.
 */
export function divide(total, names, sharing) {
  const parts = names.length + (sharing ? 1 : 0);
  const whole = cents(total);
  const amounts = Array.from({ length: parts },
    (_, part) => (Math.floor(whole / parts) + (part < whole % parts ? 1 : 0)) / 100);
  const own = sharing ? amounts.shift() : null;
  return {
    own,
    shares: names.map((person, i) => ({ person, amount: amounts[i] })),
    requested: amounts.reduce((sum, amount) => sum + cents(amount), 0) / 100,
  };
}

/** Where the money is to arrive, or why it cannot. */
function receiving(requester, walletId) {
  const wallet = walletsOf(requester.id).find(({ id }) => id === walletId);
  if (!wallet) {
    return { field: 'wallet', error: 'Choose a wallet' };
  }
  return wallet.status === 'ACTIVE' ? { wallet }
    : { field: 'wallet', error: `${wallet.nickname} is frozen. Unfreeze it first.` };
}

function named(username, field) {
  const user = rows('users').find((candidate) => candidate.username === username);
  return user ? { user } : { field, error: `Nobody here is called ${username}. Check the spelling.` };
}

function save(requester, payer, wallet, amount, note) {
  const request = {
    id: uuid(),
    requesterId: requester.id,
    payerId: payer.id,
    walletId: wallet.id,
    amount,
    note: note || null,
    status: 'OPEN',
    createdOn: nowIso(),
    answeredOn: null,
  };
  rows('requests').push(request);
  persist();
  return entry(request, requester);
}

export function ask(requester, { username, amount, wallet, note }) {
  const into = receiving(requester, wallet);
  if (into.error) {
    return into;
  }
  const payer = named(username, 'username');
  if (payer.error) {
    return payer;
  }
  if (payer.user.id === requester.id) {
    return { field: 'username', error: "This is your own username. Enter somebody else's." };
  }
  return { request: save(requester, payer.user, into.wallet, amount, note) };
}

/** One request for each of the others, or none at all if one of them is not possible. */
export function split(requester, { amount, people, sharing, wallet, note }) {
  const names = namesIn(people);
  if (names.length === 0) {
    return { field: 'people', error: 'Enter who pays a share' };
  }
  if (names.length > PEOPLE_PER_BILL) {
    return { field: 'people', error: `Split it between at most ${PEOPLE_PER_BILL} people` };
  }

  const into = receiving(requester, wallet);
  if (into.error) {
    return into;
  }
  const payers = names.map((name) => named(name, 'people'));
  const unknown = payers.find(({ error }) => error);
  if (unknown) {
    return unknown;
  }
  if (payers.some(({ user }) => user.id === requester.id)) {
    return { field: 'people', error: 'Leave out your own username.' };
  }

  const { shares } = divide(amount, names, sharing);
  if (shares.some((share) => share.amount === 0)) {
    return { field: 'amount', error: `This is too little to split it between ${names.length + (sharing ? 1 : 0)} people` };
  }
  return { requests: payers.map(({ user }, i) => save(requester, user, into.wallet, shares[i].amount, note)) };
}

/** The request if it is still open. `side` is who may answer it that way. */
function stillOpen(user, requestId, side) {
  const request = rows('requests').find(({ id }) => id === requestId);
  if (request?.[side] !== user.id) {
    return { error: 'There is no such request.' };
  }
  return request.status === 'OPEN' ? { request }
    : { error: `This request has already been ${STATUSES[request.status].word}.` };
}

function answer(user, request, status) {
  Object.assign(request, { status, answeredOn: nowIso() });
  persist();
  return { request: entry(request, user) };
}

/** Sends exactly what was asked for. */
export function pay(user, requestId, walletId) {
  const { request, error } = stillOpen(user, requestId, 'payerId');
  if (error) {
    return { error };
  }
  const payment = payInto(walletById(request.walletId), request.amount, user, walletId, request.note);
  return payment.error ? payment : { ...answer(user, request, 'PAID'), ...payment };
}

export function decline(user, requestId) {
  const { request, error } = stillOpen(user, requestId, 'payerId');
  return error ? { error } : answer(user, request, 'DECLINED');
}

export function cancel(user, requestId) {
  const { request, error } = stillOpen(user, requestId, 'requesterId');
  return error ? { error } : answer(user, request, 'CANCELLED');
}
