// StatementService and MonthlyStatement of the application: what one wallet got and spent in a month.
// Months are text like 2026-12, which compares in the order of time and is what every date begins with.

import { sinceOf, transactionsOf } from './store.js?v=2.33.1';
import { dayOf } from './dates.js?v=2.33.1';

const cents = (amount) => Math.round(amount * 100);
const sum = (numbers) => numbers.reduce((total, number) => total + number, 0);
const monthOf = (moment) => moment.slice(0, 7);

/** All that there is a statement for, the latest first. */
function monthsSince(since) {
  const first = monthOf(since);
  const now = new Date();
  const months = [monthOf(dayOf(now))];
  while (months.at(-1) > first) {
    months.push(monthOf(dayOf(new Date(now.getFullYear(), now.getMonth() - months.length, 1))));
  }
  return months;
}

/** @param asked a month that they have not had the wallet in is replaced by the nearest that they have */
export function statementOf(user, wallet, asked) {
  const since = sinceOf(wallet, user.id);
  const months = monthsSince(since);
  const month = /^\d{4}-(0[1-9]|1[0-2])$/.test(asked)
    ? months.find((seen) => seen <= asked) ?? months.at(-1) : months[0];

  const change = ({ type, amount }) => (type === 'DEPOSIT' ? cents(amount) : -cents(amount));
  const settled = transactionsOf(user.id)
    .filter((tx) => tx.status === 'SUCCEEDED' && (tx.sender === wallet.id || tx.receiver === wallet.id))
    // They may have been in a shared wallet before, and left it for a while
    .filter((tx) => !wallet.sharedOn || tx.createdOn >= since);
  const movements = settled.filter((tx) => monthOf(tx.createdOn) === month).reverse();
  const changes = movements.map(change);

  // Only the balance of today is stored, so the one at the end of a month is that without what moved later
  const closing = cents(wallet.balance) - sum(settled.filter((tx) => monthOf(tx.createdOn) > month).map(change));
  const opening = closing - sum(changes);

  const [year, number] = month.split('-').map(Number);
  const lastDay = dayOf(new Date(year, number, 0));
  const today = dayOf(new Date());
  const opened = since.slice(0, 10);

  return {
    months,
    month,
    from: opened > `${month}-01` ? opened : `${month}-01`,
    to: today < lastDay ? today : lastDay,
    opening: opening / 100,
    moneyIn: sum(changes.filter((cent) => cent > 0)) / 100,
    moneyOut: -sum(changes.filter((cent) => cent < 0)) / 100,
    closing: closing / 100,
    movements,
    // What was in the wallet after each of them
    balances: changes.map((_, index) => (opening + sum(changes.slice(0, index + 1))) / 100),
  };
}
