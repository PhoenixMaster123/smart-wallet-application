// ExchangeOrderService of the application: exchanges that wait for a better rate.
// Until then the money stays in its wallet, and when it happens the order is deleted.

import {
  nowIso, persist, planOf, rows, uuid, walletsOf,
} from './store.js?v=2.33.0';
import { quote, rateOf, shorten } from './rates.js?v=2.33.0';
import { move } from './exchange.js?v=2.33.0';
import { t } from './texts.js?v=2.33.0';

const LIMIT = 10;

/** With the two wallets as they are now. */
function withWallets(order) {
  const [from, to] = [order.fromId, order.toId].map((id) => rows('wallets').find((wallet) => wallet.id === id));
  return { ...order, from, to };
}

/** The newest first. */
export function ordersOf(user) {
  return rows('orders').filter(({ ownerId }) => ownerId === user.id).reverse().map(withWallets);
}

/** Whether the money is there does not matter yet. It is checked when the rate is good enough. */
export function createOrder(user, fromId, toId, amount, target) {
  const [from, to] = [fromId, toId].map((id) => walletsOf(user.id).find((wallet) => wallet.id === id));
  const refused = (field, error) => ({ field, error });

  if (!from || !to || from.currency === to.currency) {
    return refused('rate', t('Choose two wallets with different currencies.'));
  }
  const frozen = [from, to].find(({ status }) => status !== 'ACTIVE');
  if (frozen) {
    return refused('rate', t('%s is frozen. Unfreeze it first.', frozen.nickname));
  }
  // The page shows fewer digits than there are
  const now = rateOf(from.currency, to.currency);
  if (target <= Math.max(now, shorten(now))) {
    return refused('rate', t('1 %s buys that much already. You can exchange it now.', from.currency));
  }
  if (quote(planOf(user.id).exchangeFee, amount, from.currency, to.currency).received === 0) {
    return refused('amount', t('This is too little to exchange'));
  }

  const waiting = ordersOf(user);
  if (waiting.some((other) => other.fromId === fromId && other.toId === toId && other.amount === amount && other.target === target)) {
    return refused('rate', t('This exchange is waiting already'));
  }
  if (waiting.length >= LIMIT) {
    return refused('rate', t('%d exchanges are waiting already. Cancel one of them first.', LIMIT));
  }

  const order = { id: uuid(), ownerId: user.id, fromId, toId, amount, target, createdOn: nowIso() };
  rows('orders').push(order);
  persist();
  return { order: withWallets(order) };
}

function remove({ id }) {
  const orders = rows('orders');
  orders.splice(orders.findIndex((order) => order.id === id), 1);
}

/** Returns what will not be exchanged. */
export function cancelOrder(user, id) {
  const order = ordersOf(user).find((waiting) => waiting.id === id);
  remove(order);
  persist();
  return order;
}

/**
 * What ExchangeRatesJob does when the rate is good enough, the oldest first. The rates of the demo never
 * change, so here somebody has to ask for it, and each exchange gets the rate that it has waited for.
 */
export function carryOutOrders(user) {
  ordersOf(user).reverse().forEach((order) => {
    const { from, to, amount, target } = order;
    const payment = move(user, from, to, quote(planOf(user.id).exchangeFee, amount, from.currency, to.currency, target));
    // So that its owner is told
    payment.awaited = true;
    remove(order);
  });
  persist();
}
