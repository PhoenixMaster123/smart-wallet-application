// CardService and BlockedShopService of the application: made-up cards that pay
// from a wallet, and the shops that get nothing from them.

import {
  charge, decline, nowIso, persist, planOf, rows, transactionsOf, uuid, walletsOf,
} from './store.js?v=2.33.0';
import { roundUp } from './pockets.js?v=2.33.0';
import { count, t } from './texts.js?v=2.33.0';

const FROZEN_CARD_FAILURE_REASON = 'Card is frozen';
const USED_CARD_FAILURE_REASON = 'Card was already used';
const BLOCKED_SHOP_FAILURE_REASON = 'Shop is blocked';
const DEACTIVATED_ACCOUNT_FAILURE_REASON = 'The account was deactivated';
const MONTHLY_LIMIT_FAILURE_REASON = 'Over the monthly limit';

/** CardColour: the name is also the end of a class in components.css. */
export const COLOURS = ['Indigo', 'Iris', 'Pine', 'Berry', 'Ocean', 'Graphite'];

/** Shop: made-up shops where a card can be tried out. */
export const SHOPS = {
  CORNER_MARKET: { name: 'Corner Market', category: 'GROCERIES' },
  NOODLE_HOUSE: { name: 'Noodle House', category: 'RESTAURANTS' },
  CITY_TRAM: { name: 'City Tram', category: 'TRANSPORT' },
  PAPER_AND_PEN: { name: 'Paper & Pen', category: 'SHOPPING' },
  CINEMA_LUMEN: { name: 'Cinema Lumen', category: 'ENTERTAINMENT' },
  MAGPIE_MUSIC: { name: 'Magpie Music', category: 'ENTERTAINMENT' },
  LINDEN_PHARMACY: { name: 'Linden Pharmacy', category: 'HEALTH' },
  SKYLINE_TRAVEL: { name: 'Skyline Travel', category: 'TRAVEL' },
  TOWN_ENERGY: { name: 'Town Energy', category: 'BILLS' },
};

/** Shop.of: where a card has paid, or was to pay. Undefined if it was another kind of payment. */
export function shopOf({ card, counterparty }) {
  return card ? Object.keys(SHOPS).find((id) => SHOPS[id].name === counterparty) : undefined;
}

/** In the order they are offered. */
export function blockedShopsOf(user) {
  const blocked = rows('blockedShops').filter(({ ownerId }) => ownerId === user.id).map(({ shop }) => shop);
  return Object.keys(SHOPS).filter((shop) => blocked.includes(shop));
}

/** Returns what was done, as a sentence. */
export function setShopBlocked(user, shop, blocked) {
  const others = rows('blockedShops').filter((row) => row.ownerId !== user.id || row.shop !== shop);
  rows('blockedShops').splice(0, Infinity, ...others, ...(blocked ? [{ ownerId: user.id, shop, createdOn: nowIso() }] : []));
  persist();
  return blocked ? t('%s is blocked. Your cards decline what it charges.', SHOPS[shop].name)
    : t('%s can charge your cards again.', SHOPS[shop].name);
}

/** In the order they were created, with the ones that are used up at the end. */
export function cardsOf(user) {
  const cards = rows('cards').filter((card) => card.ownerId === user.id);
  return [...cards.filter((card) => card.status !== 'USED'), ...cards.filter((card) => card.status === 'USED')];
}

/** Used cards leave their place to new ones. */
export function cardsInUse(user) {
  return cardsOf(user).filter((card) => card.status !== 'USED').length;
}

export function canCreateCard(user) {
  return cardsInUse(user) < planOf(user.id).cardLimit;
}

export function cardLimitLabel(plan) {
  return count(plan.cardLimit, '%d card', '%d cards');
}

/** What the card has paid since the first of the month. Declined payments do not count. */
export function spentThisMonth(card, now = new Date()) {
  const firstOfMonth = new Date(now.getFullYear(), now.getMonth(), 1);
  const cents = transactionsOf(card.ownerId)
    .filter((payment) => payment.card?.id === card.id && payment.status === 'SUCCEEDED')
    .filter((payment) => new Date(payment.createdOn) >= firstOfMonth)
    .reduce((sum, payment) => sum + Math.round(payment.amount * 100), 0);
  return cents / 100;
}

export function createCard(user, { name, wallet, colour, singleUse }) {
  const from = walletsOf(user.id).find(({ id }) => id === wallet);
  if (!from) {
    return { field: 'wallet', error: t('Choose a wallet') };
  }
  if (from.status !== 'ACTIVE') {
    return { field: 'wallet', error: t('%s is frozen. Unfreeze it first.', from.nickname) };
  }
  if (!canCreateCard(user)) {
    const plan = planOf(user.id);
    return {
      field: 'name',
      error: t('Your %s plan includes %s. Switch to a larger plan to create more.', plan.name, cardLimitLabel(plan)),
    };
  }

  const card = {
    id: uuid(),
    ownerId: user.id,
    walletId: from.id,
    name,
    lastFour: String(Math.floor(Math.random() * 10000)).padStart(4, '0'),
    colour,
    status: 'ACTIVE',
    singleUse: Boolean(singleUse),
    monthlyLimit: null,
    createdOn: nowIso(),
  };
  rows('cards').push(card);
  persist();
  return { card };
}

function ownCard(user, cardId) {
  return cardsOf(user).find((card) => card.id === cardId);
}

/** Freezes or unfreezes a card. One that is used up stays like that. */
export function setCardFrozen(user, cardId, frozen) {
  const card = ownCard(user, cardId);
  if (card.status !== 'USED') {
    card.status = frozen ? 'FROZEN' : 'ACTIVE';
    persist();
  }
  return card;
}

/** `limit` is in the currency of the card's wallet, or null for none. */
export function setCardLimit(user, cardId, limit) {
  const card = ownCard(user, cardId);
  card.monthlyLimit = limit;
  persist();
  return card;
}

/** Shops that charge it regularly get nothing more. */
export function deleteCard(user, cardId) {
  const card = ownCard(user, cardId);
  rows('recurring').splice(0, Infinity, ...rows('recurring').filter((contract) => contract.cardId !== cardId));
  rows('cards').splice(rows('cards').indexOf(card), 1);
  persist();
  return card;
}

function reasonToDecline(user, card, shopId, amount) {
  if (card.status === 'USED') {
    return USED_CARD_FAILURE_REASON;
  }
  if (card.status === 'FROZEN') {
    return FROZEN_CARD_FAILURE_REASON;
  }
  if (blockedShopsOf(user).includes(shopId)) {
    return BLOCKED_SHOP_FAILURE_REASON;
  }
  // In cents, because 0.1 + 0.2 is more than 0.3 here
  const total = Math.round((spentThisMonth(card) + amount) * 100);
  if (card.monthlyLimit !== null && total > Math.round(card.monthlyLimit * 100)) {
    return MONTHLY_LIMIT_FAILURE_REASON;
  }
  // A shop can also charge a card when nobody is there
  return user.active ? null : DEACTIVATED_ACCOUNT_FAILURE_REASON;
}

/** Pays from the wallet of the card, rounded up if a pocket collects the change, or records why it declined. */
export function payWithCard(user, cardId, shopId, amount) {
  const card = ownCard(user, cardId);
  const shop = SHOPS[shopId];
  const purpose = {
    description: `Card payment at ${shop.name}`,
    category: shop.category,
    counterparty: shop.name,
    card: { id: card.id, name: card.name, lastFour: card.lastFour },
  };

  const reason = reasonToDecline(user, card, shopId, amount);
  if (reason) {
    return decline(user, card.walletId, amount, purpose, reason);
  }

  const payment = charge(user, card.walletId, amount, purpose);
  if (payment.status === 'SUCCEEDED') {
    roundUp(user, payment);
    if (card.singleUse) {
      card.status = 'USED';
      persist();
    }
  }
  return payment;
}
