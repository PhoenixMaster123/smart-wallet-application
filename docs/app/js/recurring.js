// RecurringPaymentService and RecurringPaymentJob of the application: shops that
// charge a card again and again. No real shop is connected, so this also plays
// the part of the shop. What is due is paid when a page opens, like the
// scheduled transfers, because there is nobody else to do it here.

import { nowIso, persist, rows, transactionById, uuid } from './store.js?v=2.33.1';
import { blockedShopsOf, payWithCard, SHOPS } from './cards.js?v=2.33.1';
import { FREQUENCIES } from './schedules.js?v=2.33.1';
import { dayOf, nextAfter } from './dates.js?v=2.33.1';
import { reasonOf, t } from './texts.js?v=2.33.1';

const today = () => dayOf(new Date());

/** RecurringPayment.getObstacle: why the shop will get nothing on the next date, or null if there is no reason. */
function obstacleOf(blocked, card) {
  return blocked ? t('Blocked') : { FROZEN: t('Card frozen'), USED: t('Card used') }[card.status] ?? null;
}

/** A contract with a shop the way its owner sees it. */
function entry(contract, blockedShops) {
  const card = rows('cards').find(({ id }) => id === contract.cardId);
  const payment = transactionById(contract.paymentId);
  const blocked = blockedShops.includes(contract.shop);
  return {
    ...contract,
    name: SHOPS[contract.shop].name,
    category: SHOPS[contract.shop].category,
    label: FREQUENCIES[contract.frequency],
    card,
    currency: rows('wallets').find(({ id }) => id === card.walletId).currency,
    blocked,
    obstacle: obstacleOf(blocked, card),
    paidOn: payment.createdOn,
    failed: payment.status === 'FAILED',
    failureReason: reasonOf(payment),
  };
}

/** The next one first. */
export function recurringOf(user) {
  const blocked = blockedShopsOf(user);
  return rows('recurring')
    .filter(({ ownerId }) => ownerId === user.id)
    .map((contract) => entry(contract, blocked))
    .sort((a, b) => a.nextDate.localeCompare(b.nextDate));
}

/** If it is to repeat and goes through, the shop charges the card by itself from then on. */
export function payRegularly(user, cardId, shop, amount, frequency) {
  const payment = payWithCard(user, cardId, shop, amount);
  if (frequency !== 'ONCE' && payment.status === 'SUCCEEDED') {
    rows('recurring').push({
      id: uuid(),
      ownerId: user.id,
      cardId,
      shop,
      amount,
      frequency,
      firstDay: today(),
      nextDate: nextAfter(frequency, today(), today()),
      paymentId: payment.id,
      createdOn: nowIso(),
    });
    persist();
  }
  return payment;
}

/** Only the shop could do that if it was a real one. */
export function endContract(user, contractId) {
  const contract = rows('recurring').find(({ id, ownerId }) => id === contractId && ownerId === user.id);
  const ended = entry(contract, []);
  rows('recurring').splice(rows('recurring').indexOf(contract), 1);
  persist();
  return ended;
}

/** Charges the cards for every date that has come. Each date counts once, also if the card declines. */
export function runRecurring(day = today()) {
  for (const contract of rows('recurring')) {
    const owner = rows('users').find(({ id }) => id === contract.ownerId);
    while (contract.nextDate <= day) {
      const payment = payWithCard(owner, contract.cardId, contract.shop, contract.amount);
      // So that its owner is told that a shop has done that
      payment.recurring = contract.frequency;
      contract.paymentId = payment.id;
      contract.nextDate = nextAfter(contract.frequency, contract.firstDay, contract.nextDate);
      persist();
    }
  }
}
