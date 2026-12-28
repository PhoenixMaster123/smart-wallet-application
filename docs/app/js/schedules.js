// ScheduledTransferService and ScheduledTransferJob of the application:
// transfers that are made later. The application looks every hour whether
// something is due. There is nobody to do that here, so every page does it
// when it opens.

import {
  decline, nowIso, persist, personNamed, rows, transactionById, transfer, uuid, walletsOf,
} from './store.js?v=2.33.0';
import { dayOf, nextAfter, reachProblem } from './dates.js?v=2.33.0';
import { reasonOf, t } from './texts.js?v=2.33.0';

const DONE_SHOWN = 10;

/** Frequency: how often a transfer is made. */
export const FREQUENCIES = { ONCE: 'Once', WEEKLY: 'Every week', MONTHLY: 'Every month' };

const userById = (userId) => rows('users').find(({ id }) => id === userId);
const walletById = (walletId) => rows('wallets').find(({ id }) => id === walletId);
const today = () => dayOf(new Date());

export function tomorrow() {
  const date = new Date();
  date.setDate(date.getDate() + 1);
  return dayOf(date);
}

/** ScheduleEntry: a scheduled transfer the way its owner sees it. */
function entry(schedule) {
  const payment = transactionById(schedule.paymentId);
  return {
    ...schedule,
    recipient: userById(schedule.recipientId).username,
    currency: walletById(schedule.walletId).currency,
    repeating: schedule.frequency !== 'ONCE',
    label: FREQUENCIES[schedule.frequency],
    paidOn: payment?.createdOn ?? null,
    failed: payment?.status === 'FAILED',
    failureReason: payment ? reasonOf(payment) : null,
  };
}

const entriesOf = (user) => rows('schedules').filter(({ ownerId }) => ownerId === user.id).map(entry);

/** The next one first, and those that are paused at the end. */
export function comingUp(user) {
  return entriesOf(user)
    .filter(({ nextDate }) => nextDate !== null)
    .sort((a, b) => a.paused - b.paused || a.nextDate.localeCompare(b.nextDate));
}

/** The latest of those that were to be made once. */
export function done(user) {
  return entriesOf(user)
    .filter(({ nextDate }) => nextDate === null)
    .sort((a, b) => b.paidOn.localeCompare(a.paidOn))
    .slice(0, DONE_SHOWN);
}

export function createSchedule(user, { username, amount, wallet, frequency, firstDay, note }) {
  if (firstDay <= today()) {
    return { field: 'firstDay', error: t('Choose a day from tomorrow on') };
  }
  if (reachProblem(firstDay)) {
    return { field: 'firstDay', error: reachProblem(firstDay) };
  }
  const from = walletsOf(user.id).find(({ id }) => id === wallet);
  if (from.status !== 'ACTIVE') {
    return { field: 'wallet', error: t('%s is frozen. Unfreeze it first.', from.nickname) };
  }
  const { user: recipient, ...unknown } = personNamed(username, 'username');
  if (!recipient) {
    return unknown;
  }
  if (recipient.id === user.id) {
    return { field: 'username', error: t("This is your own username. Enter somebody else's.") };
  }

  const schedule = {
    id: uuid(),
    ownerId: user.id,
    walletId: from.id,
    recipientId: recipient.id,
    amount,
    note: note || null,
    frequency,
    firstDay,
    nextDate: firstDay,
    paused: false,
    paymentId: null,
    createdOn: nowIso(),
  };
  rows('schedules').push(schedule);
  persist();
  return { schedule: entry(schedule) };
}

function ownSchedule(user, scheduleId) {
  return rows('schedules').find(({ id, ownerId }) => id === scheduleId && ownerId === user.id);
}

/** Dates that come while it is paused are skipped. */
export function setPaused(user, scheduleId, paused) {
  const schedule = ownSchedule(user, scheduleId);
  if (schedule.paused && !paused && schedule.nextDate <= today()) {
    schedule.nextDate = nextAfter(schedule.frequency, schedule.firstDay, today());
  }
  schedule.paused = paused;
  persist();
  return entry(schedule);
}

/** The payments it has made stay in the activity. */
export function removeSchedule(user, scheduleId) {
  const schedule = ownSchedule(user, scheduleId);
  const removed = entry(schedule);
  rows('schedules').splice(rows('schedules').indexOf(schedule), 1);
  persist();
  return removed;
}

/** WalletService.transferUnattended: what is wrong with it is recorded as the reason why it failed. */
function pay({ ownerId, walletId, recipientId, amount, note }) {
  const owner = userById(ownerId);
  const recipient = userById(recipientId).username;
  const { transaction, reason } = owner.active
    ? transfer(owner, walletId, recipient, amount, note) : { reason: 'The account was deactivated' };

  const payment = transaction ?? decline(owner, walletId, amount, {
    description: `Transfer ${owner.username} <> ${recipient} (${amount.toFixed(2)} ${walletById(walletId).currency})`,
    category: 'TRANSFER',
    counterparty: recipient,
    note,
  }, reason);
  // So that its owner is told that it was made
  payment.scheduled = true;
  return payment;
}

/** Makes every transfer whose date has come, one for each date. */
export function runDue(day = today()) {
  for (const schedule of rows('schedules')) {
    while (!schedule.paused && schedule.nextDate !== null && schedule.nextDate <= day) {
      schedule.paymentId = pay(schedule).id;
      schedule.nextDate = nextAfter(schedule.frequency, schedule.firstDay, schedule.nextDate);
      persist();
    }
  }
}
