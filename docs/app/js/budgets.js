// BudgetService of the application: what was spent this month next to what
// somebody wanted to spend at most. All of it is in euros.

import {
  countedFor, nowIso, persist, rows, spentSince, uuid, CATEGORIES,
} from './store.js?v=2.33.0';
import { inEuro } from './rates.js?v=2.33.0';
import { t } from './texts.js?v=2.33.0';

/** From how many percent on it is time to be careful. */
const CLOSE_FROM = 80;

/** TransactionCategory.isSpending: what can cost money. */
export const SPENDING = Object.keys(CATEGORIES).filter((name) => !CATEGORIES[name].internal && name !== 'TOP_UP');

const cents = (amount) => Math.round(amount * 100);

/** BudgetProgress: how a budget stands, and for how many days, with today as one of them. */
export function progressOf(limit, spent, now = new Date()) {
  const left = cents(limit) - cents(spent);
  const percent = Math.floor((cents(spent) * 100) / cents(limit));
  const daysLeft = new Date(now.getFullYear(), now.getMonth() + 1, 0).getDate() - now.getDate() + 1;
  const perDay = Math.floor(left / daysLeft);

  return {
    left: left / 100,
    percent,
    state: left < 0 ? 'EXCEEDED' : left === 0 ? 'USED_UP' : percent < CLOSE_FROM ? 'FINE' : 'CLOSE',
    daysLeft,
    // No help on the last day, or if it is less than a cent
    perDay: daysLeft > 1 && perDay > 0 ? perDay / 100 : null,
  };
}

function budgetsOf(user) {
  return rows('budgets').filter((budget) => budget.ownerId === user.id);
}

/** What a budget is for. No category means everything. */
export function nameOf({ category }) {
  return category === null ? 'Everything' : CATEGORIES[category].label;
}

const firstOfMonth = (moment) => new Date(moment.getFullYear(), moment.getMonth(), 1);

/** What of it counts for this budget. */
function countFor({ category }, spent) {
  const counted = category === null ? [...spent.values()] : [spent.get(category) ?? 0];
  return counted.reduce((sum, amount) => sum + cents(amount), 0) / 100;
}

/** What a payment has done to the budgets that it counts for: how they stood before it, and how they stand with it. */
export function budgetChanges(payment) {
  const budgets = rows('budgets').filter(({ ownerId, category, createdOn }) => ownerId === payment.ownerId
    && (category === null || category === countedFor(payment)) && createdOn <= payment.createdOn);
  if (budgets.length === 0 || !SPENDING.includes(payment.category)) {
    return [];
  }

  const moment = new Date(payment.createdOn);
  const spent = spentSince(payment.ownerId, firstOfMonth(moment), payment);
  const progress = (budget, used) => ({ spent: used, ...progressOf(budget.amount, used, moment) });

  return budgets.map((budget) => {
    const used = countFor(budget, spent);
    const before = (cents(used) - cents(inEuro(payment.amount, payment.currency))) / 100;
    return { budget, before: progress(budget, before), after: progress(budget, used) };
  });
}

/** The budget for everything first, then the ones that are used the most. */
export function budgetProgress(user) {
  const now = new Date();
  const spent = spentSince(user.id, firstOfMonth(now));

  return budgetsOf(user)
    .map((budget) => {
      const used = countFor(budget, spent);
      return {
        id: budget.id,
        category: budget.category,
        name: nameOf(budget),
        icon: budget.category === null ? 'gauge' : CATEGORIES[budget.category].icon,
        limit: budget.amount,
        spent: used,
        ...progressOf(budget.amount, used, now),
      };
    })
    .sort((a, b) => (a.category !== null) - (b.category !== null) || b.percent - a.percent || a.name.localeCompare(b.name));
}

/** What a new budget can be for: null for everything, and the categories that have none yet. */
export function withoutBudget(user) {
  const taken = budgetsOf(user).map(({ category }) => category);
  return [null, ...SPENDING].filter((category) => !taken.includes(category));
}

export function createBudget(user, category, amount) {
  if (category !== null && !SPENDING.includes(category)) {
    return { field: 'category', error: t('Choose what the budget is for') };
  }
  if (!withoutBudget(user).includes(category)) {
    return { field: 'category', error: t('You already have a budget for that. Change it instead.') };
  }
  const budget = { id: uuid(), ownerId: user.id, category, amount, createdOn: nowIso() };
  rows('budgets').push(budget);
  persist();
  return { budget };
}

export function changeBudget(user, budgetId, amount) {
  const budget = budgetsOf(user).find(({ id }) => id === budgetId);
  budget.amount = amount;
  persist();
  return budget;
}

export function removeBudget(user, budgetId) {
  const budget = budgetsOf(user).find(({ id }) => id === budgetId);
  rows('budgets').splice(rows('budgets').indexOf(budget), 1);
  persist();
  return budget;
}
