// CategoryService of the application: people decide what their payments count for.

import { allLike, persist, rows } from './store.js?v=2.20.0';
import { SPENDING } from './budgets.js?v=2.20.0';

/** Only money that was spent counts for something. */
export function canChange({ type, status, category }) {
  return type === 'WITHDRAWAL' && status === 'SUCCEEDED' && SPENDING.includes(category);
}

function ruleFor(user, { person, name }) {
  return rows('categoryRules').find((rule) => rule.ownerId === user.id && rule.person === person && rule.name === name);
}

/** What everything that is paid to them counts for, or null if nobody has decided that. */
export function categoryForAll(user, dealings) {
  return ruleFor(user, dealings)?.category ?? null;
}

/** A payment that is back in its first category is like one that was never changed. */
function put(payments, category) {
  for (const payment of payments) {
    payment.chosenCategory = category === payment.category ? null : category;
  }
  persist();
}

export function changeCategory(payment, category) {
  put([payment], category);
}

/** Also changes all others to the same person or at the same shop, and those that follow. */
export function changeAll(user, payment, dealings, category) {
  const rules = rows('categoryRules');
  const rule = ruleFor(user, dealings);

  if (category === payment.category) {
    rules.splice(0, rules.length, ...rules.filter((other) => other !== rule));
  } else if (rule) {
    rule.category = category;
  } else {
    rules.push({ ownerId: user.id, person: dealings.person, name: dealings.name, category });
  }
  put(allLike(payment).filter(({ type }) => type === 'WITHDRAWAL'), category);
}
