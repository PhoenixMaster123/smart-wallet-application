// SavingService and SavingJob of the application: what goes into pockets every
// week or every month. Like the scheduled transfers, it is put aside when a
// page opens, because there is nobody else to do it here.

import { charge, decline, persist, rows } from './store.js?v=2.33.0';
import { dateAt, dayOf, lastComingDay, nextAfter, reachProblem } from './dates.js?v=2.33.0';
import { nextSaving, pocketsOf, progressOf, purpose, putIn } from './pockets.js?v=2.33.0';
import { t } from './texts.js?v=2.33.0';

/** Nobody waits longer than thirty years for something. */
const MOST_DATES = 53 * 30;

const cents = (amount) => Math.round(amount * 100);
const today = () => dayOf(new Date());
const ownPocket = (user, pocketId) => pocketsOf(user).find(({ id }) => id === pocketId);

/** SavingPlan.firstDateAfter: the first of its dates after a certain day, whatever has been put aside so far. */
export function firstDateAfter({ frequency, firstDay }, day) {
  return firstDay > day ? firstDay : nextAfter(frequency, firstDay, day);
}

/** Pocket.getReachedOn: when there is enough at this pace, or null if that is too far away or nothing goes in. */
export function reachedOn(pocket) {
  const { saving, targetAmount } = pocket;
  if (!saving?.nextDate || targetAmount === null) {
    return null;
  }
  const dates = Math.ceil(cents(progressOf(pocket).missing) / cents(saving.amount));
  if (dates > MOST_DATES) {
    return null;
  }
  let next = 0;
  while (dateAt(saving.frequency, saving.firstDay, next) < saving.nextDate) {
    next += 1;
  }
  const date = dateAt(saving.frequency, saving.firstDay, next + dates - 1);
  return date > lastComingDay() ? null : date;
}

/** Begins with it, or changes how much and when. What was paused goes on with that. */
export function saveRegularly(user, pocketId, { amount, frequency, firstDay }) {
  const error = firstDay <= today() ? t('Choose a day from tomorrow on') : reachProblem(firstDay);
  if (error) {
    return { field: 'firstDay', error };
  }
  const pocket = ownPocket(user, pocketId);
  const before = pocket.saving;
  // If the dates stay, they are still counted from the same one. Otherwise the 31st became the 28th for good.
  const sameDates = before?.frequency === frequency && firstDateAfter(before, today()) === firstDay;
  pocket.saving = { amount, frequency, firstDay: sameDates ? before.firstDay : firstDay, nextDate: firstDay };
  persist();
  return { pocket };
}

/** Dates that come while it is paused are skipped. */
export function setSavingPaused(user, pocketId, paused) {
  const pocket = ownPocket(user, pocketId);
  const { saving } = pocket;
  if (paused !== (saving.nextDate === null)) {
    saving.nextDate = paused ? null : firstDateAfter(saving, today());
  }
  persist();
  return pocket;
}

export function stopSaving(user, pocketId) {
  const pocket = ownPocket(user, pocketId);
  pocket.saving = null;
  persist();
  return pocket;
}

function saveNext(pocket) {
  const { saving } = pocket;
  const owner = rows('users').find(({ id }) => id === pocket.ownerId);
  const amount = nextSaving(pocket);
  const what = purpose(pocket, 'Regular saving to');
  saving.nextDate = firstDateAfter(saving, saving.nextDate);

  const movement = owner.active ? charge(owner, pocket.walletId, amount, what)
    : decline(owner, pocket.walletId, amount, what, 'The account was deactivated');
  if (movement.status === 'SUCCEEDED') {
    putIn(pocket, amount);
  } else {
    // So that its owner is told
    movement.unsaved = true;
  }
}

/** Puts aside what is meant for every date that has come. */
export function runSavings(day = today()) {
  for (const pocket of rows('pockets')) {
    while (pocket.saving?.nextDate && pocket.saving.nextDate <= day) {
      saveNext(pocket);
      persist();
    }
  }
}
