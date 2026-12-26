// ExchangeService of the application: money between two wallets of one person.

import { charge, credit, planOf, walletsOf } from './store.js?v=2.15.0';
import { quote } from './rates.js?v=2.15.0';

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

export function exchange(user, fromId, toId, amount) {
  const given = quoteFor(user, fromId, toId, amount);
  if (!given) {
    return { field: 'to', error: 'Choose two different wallets' };
  }
  const [from, to] = [fromId, toId].map((id) => walletsOf(user.id).find((wallet) => wallet.id === id));
  if (given.tooMuch) {
    return { field: 'amount', error: `There is not that much in ${from.nickname}` };
  }
  if (given.received === 0) {
    return { field: 'amount', error: 'This is too little to exchange' };
  }

  // Each side keeps what the other one was.
  const purpose = (other, otherAmount) => ({
    description: `${given.converted ? 'Exchange' : 'Move'} ${amount.toFixed(2)} ${from.currency} to ${given.received.toFixed(2)} ${to.currency}`,
    category: given.converted ? 'EXCHANGE' : 'OWN_WALLETS',
    counterparty: other.nickname,
    conversion: given.converted
      ? { amount: otherAmount, currency: other.currency, rate: given.rate, fee: given.fee } : null,
  });

  const transaction = charge(user, from.id, amount, purpose(to, given.received));
  credit(to.id, given.received, purpose(from, amount));
  return { transaction };
}
