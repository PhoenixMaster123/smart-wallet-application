// What the activity page works with: TransactionFilter, TransactionPeriod,
// TransactionSearch and Statement of the application, in JavaScript.

import { accountNamed, countedFor, transactionsOf, walletsOf, CATEGORIES } from './store.js?v=2.33.1';
import { movementOf } from './ui.js?v=2.33.1';
import { time } from './format.js?v=2.33.1';
import { t } from './texts.js?v=2.33.1';

export const TYPES = { DEPOSIT: t('Money in'), WITHDRAWAL: t('Money out') };
export const STATUSES = { SUCCEEDED: t('payments|Completed'), FAILED: t('payments|Failed') };
export const CATEGORY_LABELS = Object.fromEntries(Object.entries(CATEGORIES).map(([name, { label }]) => [name, t(label)]));

/** Each from its first day up to the first one that is no longer part of it. */
const PERIODS = {
  DAYS_30: [t('Last 30 days'), (y, m, d) => [new Date(y, m, d - 29), new Date(y, m, d + 1)]],
  DAYS_90: [t('Last 90 days'), (y, m, d) => [new Date(y, m, d - 89), new Date(y, m, d + 1)]],
  THIS_MONTH: [t('This month'), (y, m, d) => [new Date(y, m, 1), new Date(y, m, d + 1)]],
  LAST_MONTH: [t('Last month'), (y, m) => [new Date(y, m - 1, 1), new Date(y, m, 1)]],
  THIS_YEAR: [t('This year'), (y, m, d) => [new Date(y, 0, 1), new Date(y, m, d + 1)]],
  LAST_YEAR: [t('Last year'), (y) => [new Date(y - 1, 0, 1), new Date(y, 0, 1)]],
};

export const PERIOD_LABELS = Object.fromEntries(Object.entries(PERIODS).map(([name, [label]]) => [name, label]));

/** The filter in the address. Parts that make no sense do not limit anything. */
export function filterFrom(address) {
  const wanted = new URLSearchParams(address);
  const oneOf = (options, value) => (Object.hasOwn(options, value ?? '') ? value : null);
  return {
    q: (wanted.get('q') ?? '').trim() || null,
    wallet: wanted.get('wallet') || null,
    type: oneOf(TYPES, wanted.get('type')),
    status: oneOf(STATUSES, wanted.get('status')),
    period: oneOf(PERIODS, wanted.get('period')),
    category: oneOf(CATEGORIES, wanted.get('category')),
  };
}

/** The address of the same filter with one part changed, or left out if it is null. */
export function linkWith(filter, part, value) {
  const query = new URLSearchParams(Object.entries({ ...filter, [part]: value }).filter(([, wanted]) => wanted !== null));
  return `transactions.html${query.size > 0 ? `?${query}` : ''}`;
}

/** Looks for the text where a row in the feed shows it: in names, notes and amounts, and in who has made it. */
function mentions(row, text) {
  const wanted = text.toLowerCase();
  const places = [row.title, row.note, row.madeBy, CATEGORY_LABELS[row.chosenCategory], !row.person && row.action, !row.counterparty && row.description];
  if (places.some((place) => (place || '').toLowerCase().includes(wanted))) {
    return true;
  }
  if (!/^\d{1,12}([.,]\d{1,2})?$/.test(text)) {
    return false;
  }
  // "12" finds 12.75 as well, "12.75" only itself.
  const amount = Number(text.replace(',', '.'));
  return /[.,]/.test(text) ? row.amount === amount : row.amount >= amount && row.amount < amount + 1;
}

/** The user's movements that match, the newest first. */
export function search(user, filter, now = new Date()) {
  const [from, until] = filter.period
    ? PERIODS[filter.period][1](now.getFullYear(), now.getMonth(), now.getDate())
    : [];

  return transactionsOf(user.id)
    .map((transaction) => movementOf(transaction))
    .filter((row) => !filter.wallet || row.walletId === filter.wallet)
    .filter((row) => !filter.type || row.type === filter.type)
    .filter((row) => !filter.status || row.status === filter.status)
    .filter((row) => !filter.period || (new Date(row.createdOn) >= from && new Date(row.createdOn) < until))
    .filter((row) => !filter.category || countedFor(row) === filter.category)
    .filter((row) => !filter.q || mentions(row, filter.q));
}

/** Rows in groups of one day each, in the order they come in. */
export function byDay(rows) {
  const days = new Map();
  for (const row of rows) {
    const day = row.createdOn.slice(0, 10);
    days.set(day, [...(days.get(day) ?? []), row]);
  }
  return [...days.values()];
}

const PEOPLE_SUGGESTED = 5;
const PAYMENTS_SHOWN = 5;

/** With whom somebody else had to do in a shared wallet does not matter. */
function rowsOf(user) {
  return transactionsOf(user.id).filter(({ madeBy }) => !madeBy).map((transaction) => movementOf(transaction));
}

/** RecentPeople: who the user exchanged money with, the latest first. */
function recentPeople(user, wanted) {
  const names = rowsOf(user)
    .filter((row) => row.person && !row.failed && wanted(row))
    .map((row) => row.title)
    // Nobody can pay somebody who has left
    .filter((name) => !accountNamed(name)?.closedOn);
  return [...new Set(names)].slice(0, PEOPLE_SUGGESTED);
}

/** The latest transfers in both directions, also those that failed. */
export function latestTransfers(user) {
  return rowsOf(user).filter((row) => row.person).slice(0, PAYMENTS_SHOWN);
}

/** The latest payments with a card, without those that were declined. */
export function latestBills(user) {
  return rowsOf(user).filter((row) => row.card && !row.failed).slice(0, PAYMENTS_SHOWN);
}

/** Those who got money from the user. */
export function peoplePaidBy(user) {
  return recentPeople(user, (row) => !row.incoming);
}

/** Those who got money from the user or sent them some. */
export function peopleAround(user) {
  return recentPeople(user, () => true);
}

/**
 * Names and notes are typed by other people. A cell that begins like a formula
 * would be calculated on opening the file, so an apostrophe goes before it.
 */
function text(value) {
  const cell = (value ?? '').replace(/[\p{Cc}\p{Zl}\p{Zp}]+/gu, ' ').replaceAll(';', ',').trim();
  const formula = /^[=+\-@\uFF1D\uFF0B\uFF0D\uFF20]/.test(cell);
  return `"${formula ? "'" : ''}${cell.replaceAll('"', '""')}"`;
}

/** The rows as CSV. The mark in front makes Excel read it as UTF-8. */
export function statement(user, rows) {
  const names = Object.fromEntries(walletsOf(user.id).map((wallet) => [wallet.id, wallet.nickname]));
  const lines = rows.map((row) => [
    row.createdOn.slice(0, 10), time(row.createdOn), text(row.title), text(row.action), text(row.note),
    (row.incoming ? row.amount : -row.amount).toFixed(2), row.currency, row.failed ? t('Failed') : t('Completed'), text(row.failureReason),
    row.balanceLeft.toFixed(2), text(names[row.walletId]), row.id,
    text(CATEGORY_LABELS[countedFor(row)]), text(row.madeBy),
  ].join(','));
  const header = [
    t('Date'), t('Time'), t('Name'), t('Type'), t('Note'), t('Amount'), t('Currency'), t('Status'), t('Reason'),
    t('Balance after'), t('Wallet'), t('Transaction ID'), t('Category'), t('payment|By'),
  ].join(',');
  return `\uFEFF${[header, ...lines].join('\r\n')}\r\n`;
}
