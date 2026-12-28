// Dates and times, kept the way the entities store them.

import { t } from './texts.js?v=2.33.1';

/**
 * A LocalDateTime, the way the entities store one: no zone, no offset.
 *
 * toISOString() would convert to UTC, and the pages parse these strings back as
 * local time, so every stored timestamp would come out shifted by the offset.
 */
export function localIso(date) {
  const pad = (n) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
       + `T${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}

/** A LocalDate like 2027-01-31. As text they compare in the order of time. */
export function dayOf(date) {
  return localIso(date).slice(0, 10);
}

/** The same day some months later, or the last one if that month is shorter. */
function plusMonths(year, month, day, months) {
  const lastDay = new Date(year, month + months, 0).getDate();
  return new Date(year, month - 1 + months, Math.min(day, lastDay));
}

/** SubscriptionPeriod.after: the day on which a period is over that begins on this one. */
export function periodAfter(period, day) {
  const [year, month, date] = day.split('-').map(Number);
  return dayOf(plusMonths(year, month, date, period === 'YEARLY' ? 12 : 1));
}

/** ComingDays: the last day that can be chosen for something that is still to come. */
const YEARS_AHEAD = 30;

export function lastComingDay() {
  const [year, month, date] = dayOf(new Date()).split('-').map(Number);
  return dayOf(plusMonths(year, month, date, 12 * YEARS_AHEAD));
}

/** What is wrong with a day that is too far away, or null. */
export function reachProblem(day) {
  return day > lastComingDay() ? t('Choose a day in the next %d years', YEARS_AHEAD) : null;
}

export function daysAfter(day, count) {
  const [year, month, date] = day.split('-').map(Number);
  return dayOf(new Date(year, month - 1, date + count));
}

/** The date that comes so many weeks or months after the first one. */
export function dateAt(frequency, firstDay, count) {
  const [year, month, date] = firstDay.split('-').map(Number);
  return dayOf(frequency === 'WEEKLY'
    ? new Date(year, month - 1, date + 7 * count) : plusMonths(year, month, date, count));
}

/**
 * Frequency.after: the next date after a certain day, or null if there is none.
 * It is always counted from the first one, so the 31st becomes the last day of
 * a shorter month and the 31st again after it.
 */
export function nextAfter(frequency, firstDay, day) {
  if (frequency === 'ONCE') {
    return null;
  }
  let next = firstDay;
  for (let count = 1; next <= day; count += 1) {
    next = dateAt(frequency, firstDay, count);
  }
  return next;
}
