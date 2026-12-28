// ReportService of the application: what happens on the whole platform, in euros.

import {
  CATEGORIES, PLANS, rows, shareOut, sumBy, weeklyChart,
} from './store.js?v=2.33.1';
import { SPENDING } from './budgets.js?v=2.33.1';
import { inEuro } from './rates.js?v=2.33.1';
import { reasonOf } from './texts.js?v=2.33.1';

// With today
const DAYS = 30;
const REASONS_SHOWN = 5;

const round = (amount) => Math.round(amount * 100) / 100;
const sum = (amounts) => round(amounts.reduce((total, amount) => total + amount, 0));
const partOf = (count, all) => (all === 0 ? 0 : count / all);

/** What wallets and pockets hold together, the currency that is worth the most first. */
function currenciesHeld() {
  const held = new Map();
  const add = (currency, amount) => held.set(currency, round((held.get(currency) ?? 0) + amount));
  const wallets = rows('wallets');
  wallets.forEach(({ currency, balance }) => add(currency, balance));
  rows('pockets').forEach(({ walletId, balance }) => add(wallets.find(({ id }) => id === walletId).currency, balance));

  const everything = sum([...held].map(([currency, amount]) => inEuro(amount, currency)));
  return [...held]
    .map(([currency, amount]) => ({ currency, amount, share: partOf(inEuro(amount, currency), everything) }))
    .sort((a, b) => b.share - a.share);
}

/** What people send each other stays on the platform, and so does what they move between their own wallets. */
const crosses = ({ status, category }) => status === 'SUCCEEDED' && category !== 'TRANSFER' && !CATEGORIES[category].internal;

function reasonsOf(failed) {
  const reasons = new Map();
  failed.forEach(({ failureReason }) => reasons.set(failureReason, (reasons.get(failureReason) ?? 0) + 1));
  return [...reasons]
    .map(([reason, count]) => ({ name: reason, count, share: partOf(count, failed.length) }))
    .sort((a, b) => b.count - a.count || a.name.localeCompare(b.name))
    .slice(0, REASONS_SHOWN)
    // It is about payments of different people, so there is nobody to name
    .map((entry) => ({ ...entry, name: reasonOf({ failureReason: entry.name }) }));
}

/** What is written down twice, because two people share the wallet, counts once. */
const recorded = () => rows('transactions').filter(({ madeBy }) => !madeBy);

/** Everything the page shows. What it says about payments, new people and paid plans is about the last days. */
export function platformReport() {
  const today = new Date();
  const firstDay = new Date(today.getFullYear(), today.getMonth(), today.getDate() - DAYS + 1);
  const recent = ({ createdOn }) => new Date(createdOn) >= firstDay;

  const users = rows('users').filter(({ closedOn }) => !closedOn);
  const active = rows('subscriptions').filter(({ status }) => status === 'ACTIVE');
  const currencies = currenciesHeld();
  const payments = recorded().filter((tx) => tx.type === 'WITHDRAWAL' && SPENDING.includes(tx.category) && recent(tx));
  const settled = payments.filter(({ status }) => status === 'SUCCEEDED');
  const failed = payments.filter(({ status }) => status !== 'SUCCEEDED');
  const paid = sum(settled.map(({ amount, currency }) => inEuro(amount, currency)));

  return {
    people: {
      registered: users.length,
      active: users.filter((user) => user.active).length,
      recent: users.filter(recent).length,
      admins: users.filter(({ role }) => role === 'ADMIN').length,
    },
    held: sum(currencies.map(({ currency, amount }) => inEuro(amount, currency))),
    wallets: rows('wallets').filter(({ ownerId }) => users.some(({ id }) => id === ownerId)).length,
    pockets: rows('pockets').length,
    currencies,
    chart: weeklyChart(recorded().filter(crosses)),
    payments: payments.length,
    paid,
    categories: shareOut(sumBy(settled, ({ category }) => CATEGORIES[category].label), paid),
    failed: failed.length,
    failedShare: partOf(failed.length, payments.length),
    reasons: reasonsOf(failed),
    plans: PLANS.map(({ type, name }) => {
      const count = active.filter((subscription) => subscription.type === type).length;
      return { name, count, share: partOf(count, active.length) };
    }),
    paidForPlans: sum(settled.filter(({ category }) => category === 'SUBSCRIPTION')
      .map(({ amount, currency }) => inEuro(amount, currency))),
  };
}
