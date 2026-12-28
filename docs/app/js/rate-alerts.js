// RateAlertService of the application: who wants to know when an exchange rate
// gets somewhere. An alert is deleted when its owner is told.

import { nowIso, persist, rows, uuid } from './store.js?v=2.33.1';
import { rateOf, shorten } from './rates.js?v=2.33.1';
import { tell } from './notifications.js?v=2.33.1';
import { said, t } from './texts.js?v=2.33.1';

const LIMIT = 10;

/** The newest first. */
export function alertsOf(user) {
  return rows('alerts').filter(({ ownerId }) => ownerId === user.id).reverse();
}

/** RateAlertRequest: what is wrong with a rate, or null. */
export function rateProblem(text) {
  if (text === '') {
    return t('Enter a rate');
  }
  if (!/^-?(\d+([.,]\d*)?|[.,]\d+)$/.test(text)) {
    return t('Enter a rate like 1.0695');
  }
  if (Number(text.replace(',', '.')) <= 0) {
    return t('Enter a rate above zero');
  }
  return /^\d{0,6}([.,]\d{0,6})?$/.test(text) ? null : t('Enter a rate like 1.0695, with at most six decimals');
}

/** Waits for the rate to rise or to fall, whichever takes it there from where it is now. */
export function createAlert(user, from, to, target) {
  const now = rateOf(from, to);
  const refused = (error) => ({ field: 'rate', error });

  // The page shows fewer digits than there are
  if (target === now || target === shorten(now)) {
    return refused(t('That is the rate right now'));
  }
  const existing = alertsOf(user);
  if (existing.some((alert) => alert.from === from && alert.to === to && alert.target === target)) {
    return refused(t('You will be told about this one already'));
  }
  if (existing.length >= LIMIT) {
    return refused(t('You can have %d alerts. Delete one of them first.', LIMIT));
  }

  const alert = { id: uuid(), ownerId: user.id, from, to, target, rising: target > now, createdOn: nowIso() };
  rows('alerts').push(alert);
  persist();
  return { alert };
}

function remove(alert) {
  const alerts = rows('alerts');
  alerts.splice(alerts.indexOf(alert), 1);
}

export function deleteAlert(user, id) {
  alertsOf(user).filter((alert) => alert.id === id).forEach(remove);
  persist();
}

/** What ExchangeRatesJob does when a rate gets there. The rates of the demo never change, so here somebody has to ask for it. */
export function reachAlerts(user) {
  alertsOf(user).forEach((alert) => {
    tell(user.id, 'RATE_REACHED', alert.id, {
      title: said('1 %s is %s %s now', alert.from, { rate: shorten(alert.target) }, alert.to),
      detail: said(alert.rising ? 'You wanted to know when it rises to %s.' : 'You wanted to know when it falls to %s.', { rate: alert.target }),
      link: 'exchange.html',
    });
    remove(alert);
  });
  persist();
}
