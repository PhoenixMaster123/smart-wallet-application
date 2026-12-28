// ExchangeService of the application: money between two wallets that one person can use.

import {
  charge, credit, decline, planOf, walletsOf,
} from './store.js?v=2.33.1';
import { quote } from './rates.js?v=2.33.1';
import { t } from './texts.js?v=2.33.1';

export function usableWallets(user) {
  return walletsOf(user.id).filter((wallet) => wallet.status === 'ACTIVE');
}

/** What an exchange gives right now, or null if the wallets do not allow one. */
export function quoteFor(user, fromId, toId, amount) {
  const find = (id) => usableWallets(user).find((wallet) => wallet.id === id);
  const from = find(fromId);
  const to = find(toId);
  if (!from || !to || from === to) {
    return null;
  }
  return { ...quote(planOf(user.id).exchangeFee, amount, from.currency, to.currency), tooMuch: amount > from.balance };
}

/** One side of the exchange, with what happened on the other one. */
function purpose({ amount, received, converted, from, to, rate, fee }, other, otherAmount) {
  return {
    description: `${converted ? 'Exchange' : 'Move'} ${amount.toFixed(2)} ${from} to ${received.toFixed(2)} ${to}`,
    category: converted ? 'EXCHANGE' : 'OWN_WALLETS',
    counterparty: other.nickname,
    conversion: converted ? { amount: otherAmount, currency: other.currency, rate, fee } : null,
  };
}

/** Moves what was quoted, or records why that is not possible. Nothing may leave the one wallet that cannot arrive in the other. */
export function move(user, from, to, given) {
  const leaving = purpose(given, to, given.received);
  const transaction = to.status === 'ACTIVE' ? charge(user, from.id, given.amount, leaving)
    : decline(user, from.id, given.amount, leaving, '%s is frozen');
  if (transaction.status === 'SUCCEEDED') {
    credit(user, to.id, given.received, purpose(given, from, given.amount));
  }
  return transaction;
}

export function exchange(user, fromId, toId, amount) {
  const given = quoteFor(user, fromId, toId, amount);
  if (!given) {
    return { field: 'to', error: t('Choose two different wallets') };
  }
  const [from, to] = [fromId, toId].map((id) => walletsOf(user.id).find((wallet) => wallet.id === id));
  if (given.tooMuch) {
    return { field: 'amount', error: t('There is not that much in %s', from.nickname) };
  }
  if (given.received === 0) {
    return { field: 'amount', error: t('This is too little to exchange') };
  }
  return { transaction: move(user, from, to, given) };
}
