// The registry the demo opens on: the accounts the running application seeds
// on first start, and a couple of months of movements behind them.
//
// The history is here rather than left empty because every page reads better
// with something in it - the dashboard, the wallet activity, the transactions
// list and the analytics all draw from these rows. It is built from one ledger
// of events so the two sides of a transfer always agree, and the balances the
// wallets open with are whatever the ledger adds up to.
//
// Nothing here reaches a server: there is no backend behind GitHub Pages.

import { dayOf, localIso, nextAfter, periodAfter } from './dates.js?v=2.33.0';
import { convert, quote, rateOf } from './rates.js?v=2.33.0';
import { divide } from './split.js?v=2.33.0';

export const SMART_WALLET_IDENTIFIER = 'SMART WALLET PLATFORM';

// SubscriptionService.getUpgradePrice, kept in the same shape.
export const SUBSCRIPTION_PRICES = {
  DEFAULT: { MONTHLY: 0.00, YEARLY: 0.00 },
  PREMIUM: { MONTHLY: 19.99, YEARLY: 199.99 },
  ULTIMATE: { MONTHLY: 49.99, YEARLY: 499.99 },
};

/** Midnight-anchored so a page opened at any hour tells the same story. */
function at(daysAgo, hour, minute) {
  const date = new Date();
  date.setDate(date.getDate() - daysAgo);
  date.setHours(hour, minute, 0, 0);
  return date;
}

/** For what is going on at the moment. */
const minutesAgo = (minutes) => localIso(new Date(Date.now() - minutes * 60_000));

function daysAhead(days) {
  const date = new Date();
  date.setDate(date.getDate() + days);
  date.setHours(0, 0, 0, 0);
  return localIso(date);
}

/** The last day of a month that was paid for some days ago. */
function monthFrom(daysAgo) {
  return periodAfter('MONTHLY', dayOf(at(daysAgo, 0, 0)));
}

export const SEED_USERS = [
  {
    id: 'a4f1c9e2-3b7d-4c81-9f26-5d8e0a1b7c34',
    username: 'example',
    password: 'password123',
    firstName: 'Demo',
    lastName: 'User',
    email: 'example@smartwallet.com',
    profilePicture: '',
    role: 'USER',
    country: 'BULGARIA',
    active: true,
    createdOn: '2025-01-08T21:39:00',
    updatedOn: '2025-01-08T21:39:00',
    // Where they are logged in besides the browser of the visitor
    devices: [{ id: 'phone', name: 'Safari', system: 'iPhone', phone: true, since: minutesAgo(47), lastUsed: minutesAgo(12) }],
  },
  {
    id: 'b7e2d0a4-6c19-4f53-8a7b-2e9f4c6d1a85',
    username: 'admin',
    password: 'password123',
    firstName: 'System',
    lastName: 'Admin',
    email: 'admin@smartwallet.com',
    profilePicture: '',
    role: 'ADMIN',
    country: 'BULGARIA',
    active: true,
    createdOn: '2024-12-11T21:09:00',
    updatedOn: '2024-12-11T21:09:00',
  },
  {
    id: '3f76daea-f0ea-4654-be8c-905c31ff7eb8',
    username: 'Vik1234',
    password: 'password123',
    firstName: 'Viktor',
    lastName: 'Todorov',
    email: 'vik@example.com',
    profilePicture: '',
    role: 'USER',
    country: 'BULGARIA',
    active: true,
    createdOn: '2025-01-08T21:39:00',
    updatedOn: '2025-01-08T21:39:00',
  },
  {
    id: '9c8d7e6f-5a4b-3c2d-1e0f-9a8b7c6d5e4f',
    username: 'ivan123',
    password: 'password123',
    firstName: 'Ivan',
    lastName: 'Petrov',
    email: 'ivan@example.com',
    profilePicture: '',
    role: 'ADMIN',
    country: 'BULGARIA',
    active: true,
    createdOn: '2024-12-11T21:09:00',
    updatedOn: '2024-12-11T21:09:00',
  },
];

// Opening state. Every balance below is replaced by what the ledger adds up to.
const BASE_WALLETS = [
  {
    id: 'dccacda6-12d3-422c-8ad0-23992ef55a1b',
    ownerId: 'a4f1c9e2-3b7d-4c81-9f26-5d8e0a1b7c34',
    nickname: 'Vault Zero',
    status: 'ACTIVE',
    balance: 0.00,
    currency: 'EUR',
    main: true,
    createdOn: '2025-01-08T21:39:00',
    updatedOn: '2025-01-08T21:39:00',
  },
  {
    id: '6d0f2b95-7c1e-4a38-91d4-0e5b8a3c7f26',
    ownerId: 'a4f1c9e2-3b7d-4c81-9f26-5d8e0a1b7c34',
    nickname: 'New York',
    status: 'ACTIVE',
    balance: 0.00,
    currency: 'USD',
    main: false,
    createdOn: '2025-10-02T18:20:00',
    updatedOn: '2025-10-02T18:20:00',
  },
  {
    id: 'f3b8c1d7-49a2-4e60-b5c3-7a1d8e2f9b04',
    ownerId: 'b7e2d0a4-6c19-4f53-8a7b-2e9f4c6d1a85',
    nickname: 'Vault Zero',
    status: 'ACTIVE',
    balance: 0.00,
    currency: 'EUR',
    main: true,
    createdOn: '2024-12-11T21:09:00',
    updatedOn: '2024-12-11T21:09:00',
  },
  {
    id: 'e1a2b3c4-d5e6-7f8a-9b0c-1d2e3f4a5b6c',
    ownerId: '3f76daea-f0ea-4654-be8c-905c31ff7eb8',
    nickname: 'Vault Zero',
    status: 'ACTIVE',
    balance: 0.00,
    currency: 'EUR',
    main: true,
    createdOn: '2025-01-08T21:39:00',
    updatedOn: '2025-01-08T21:39:00',
  },
  {
    id: '8a7b6c5d-4e3f-2a1b-0c9d-8e7f6a5b4c3d',
    ownerId: '9c8d7e6f-5a4b-3c2d-1e0f-9a8b7c6d5e4f',
    nickname: 'Vault Zero',
    status: 'ACTIVE',
    balance: 0.00,
    currency: 'EUR',
    main: true,
    createdOn: '2024-12-11T21:09:00',
    updatedOn: '2024-12-11T21:09:00',
  },
  // For two people: the example shares this one, and somebody is invited to the other one
  {
    id: '2f9d4c18-6b3a-4e75-a0c2-8d1e7b5f3a96',
    ownerId: 'a4f1c9e2-3b7d-4c81-9f26-5d8e0a1b7c34',
    partnerId: '9c8d7e6f-5a4b-3c2d-1e0f-9a8b7c6d5e4f',
    nickname: 'Household',
    status: 'ACTIVE',
    balance: 0.00,
    currency: 'EUR',
    main: false,
    createdOn: localIso(at(23, 18, 5)),
    sharedOn: localIso(at(23, 18, 5)),
    partnerSince: localIso(at(23, 19, 30)),
    updatedOn: localIso(at(23, 19, 30)),
  },
  {
    id: '3a0e5d29-7c4b-4f86-b1d3-9e2f8c6a4ba7',
    ownerId: 'b7e2d0a4-6c19-4f53-8a7b-2e9f4c6d1a85',
    invitedId: '3f76daea-f0ea-4654-be8c-905c31ff7eb8',
    invitedOn: localIso(at(2, 9, 10)),
    nickname: 'Garden',
    status: 'ACTIVE',
    balance: 0.00,
    currency: 'USD',
    main: false,
    createdOn: localIso(at(2, 9, 10)),
    sharedOn: localIso(at(2, 9, 10)),
    updatedOn: localIso(at(2, 9, 10)),
  },
];

export const SEED_CARDS = [
  {
    id: 'c0a7d1e2-4b83-4f96-a1d5-7e2c9b60f3a1',
    ownerId: 'a4f1c9e2-3b7d-4c81-9f26-5d8e0a1b7c34',
    walletId: 'dccacda6-12d3-422c-8ad0-23992ef55a1b',
    name: 'Everyday',
    lastFour: '4821',
    colour: 'Iris',
    status: 'ACTIVE',
    singleUse: false,
    monthlyLimit: 150.00,
    createdOn: localIso(at(46, 17, 5)),
  },
  {
    id: 'c1b8e2f3-5c94-4a07-b2e6-8f3dac71e4b2',
    ownerId: 'a4f1c9e2-3b7d-4c81-9f26-5d8e0a1b7c34',
    walletId: '6d0f2b95-7c1e-4a38-91d4-0e5b8a3c7f26',
    name: 'New York',
    lastFour: '7306',
    colour: 'Pine',
    status: 'ACTIVE',
    singleUse: false,
    monthlyLimit: null,
    createdOn: localIso(at(13, 12, 20)),
  },
  {
    id: 'c2c9f304-6da5-4b18-83f7-904ebd82f5c3',
    ownerId: 'a4f1c9e2-3b7d-4c81-9f26-5d8e0a1b7c34',
    walletId: 'dccacda6-12d3-422c-8ad0-23992ef55a1b',
    name: 'Online shop',
    lastFour: '0937',
    colour: 'Berry',
    status: 'USED',
    singleUse: true,
    monthlyLimit: null,
    createdOn: localIso(at(25, 20, 10)),
  },
  {
    id: 'c3dae415-7eb6-4c29-94a8-a15fce9306d4',
    ownerId: '9c8d7e6f-5a4b-3c2d-1e0f-9a8b7c6d5e4f',
    walletId: '2f9d4c18-6b3a-4e75-a0c2-8d1e7b5f3a96',
    name: 'Household',
    lastFour: '3305',
    colour: 'Ocean',
    status: 'ACTIVE',
    singleUse: false,
    monthlyLimit: null,
    createdOn: localIso(at(22, 8, 40)),
  },
];

// What is in them is what the ledger adds up to, as with the wallets.
const BASE_POCKETS = [
  {
    id: 'd0e1a2b3-7c84-4d95-b6a7-08192a3b4c5d',
    ownerId: 'a4f1c9e2-3b7d-4c81-9f26-5d8e0a1b7c34',
    walletId: 'dccacda6-12d3-422c-8ad0-23992ef55a1b',
    name: 'Holiday',
    balance: 0.00,
    targetAmount: 600.00,
    targetDate: daysAhead(165).slice(0, 10),
    saving: { amount: 20.00, frequency: 'WEEKLY', firstDay: daysAhead(5).slice(0, 10), nextDate: daysAhead(5).slice(0, 10) },
    createdOn: localIso(at(40, 12, 0)),
  },
  {
    id: 'd1f2b3c4-8d95-4ea6-87b8-192a3b4c5d6e',
    ownerId: 'a4f1c9e2-3b7d-4c81-9f26-5d8e0a1b7c34',
    walletId: 'dccacda6-12d3-422c-8ad0-23992ef55a1b',
    name: 'Rainy day',
    balance: 0.00,
    targetAmount: null,
    targetDate: null,
    createdOn: localIso(at(24, 9, 30)),
  },
  {
    id: 'd2a3c4d5-9ea6-4fb7-98c9-2a3b4c5d6e7f',
    ownerId: '9c8d7e6f-5a4b-3c2d-1e0f-9a8b7c6d5e4f',
    walletId: '8a7b6c5d-4e3f-2a1b-0c9d-8e7f6a5b4c3d',
    name: 'Weekend in the mountains',
    balance: 0.00,
    targetAmount: 240.00,
    targetDate: daysAhead(48).slice(0, 10),
    createdOn: localIso(at(9, 19, 10)),
  },
];

// One who saves with the example already, and one who would like the example to
const BASE_MEMBERS = [
  {
    id: 'e1b2c3d4-0fa7-4b18-a9d0-3b4c5d6e7f80',
    pocketId: 'd0e1a2b3-7c84-4d95-b6a7-08192a3b4c5d',
    personId: '3f76daea-f0ea-4654-be8c-905c31ff7eb8',
    status: 'JOINED',
    added: 0.00,
    remaining: 0.00,
    createdOn: localIso(at(28, 17, 40)),
    invitedOn: localIso(at(28, 17, 40)),
  },
  {
    id: 'e2c3d4e5-10b8-4c29-bae1-4c5d6e7f8091',
    pocketId: 'd2a3c4d5-9ea6-4fb7-98c9-2a3b4c5d6e7f',
    personId: 'a4f1c9e2-3b7d-4c81-9f26-5d8e0a1b7c34',
    status: 'INVITED',
    added: 0.00,
    remaining: 0.00,
    createdOn: localIso(at(1, 18, 5)),
    invitedOn: localIso(at(1, 18, 5)),
  },
];

/**
 * What happened, in the order it happened, newest last.
 *
 * A transfer is one entry and becomes two transactions, the way
 * WalletService.transfer books it: a withdrawal from the sender paired with a
 * deposit to the recipient, both carrying the same description. An exchange is
 * one as well, between the two wallets of the same person. A payment is what a
 * card has bought: a withdrawal alone, because the shops are made up. A pocket
 * takes its money from the wallet it belongs to. From ROUND_UPS on, the card
 * payments from that wallet are rounded up into the pocket. A SHARE comes from
 * somebody who saves in it as well: they send it to the owner, and it goes on
 * into the pocket. With the name of a wallet, it is not the first one in that
 * currency but the one for two people.
 */
const SEED_LEDGER = [
  { daysAgo: 56, hour: 9, minute: 12, kind: 'TOP_UP', to: 'example', amount: 250.00 },
  { daysAgo: 54, hour: 10, minute: 5, kind: 'TOP_UP', to: 'admin', amount: 400.00 },
  { daysAgo: 53, hour: 18, minute: 41, kind: 'TOP_UP', to: 'ivan123', amount: 90.00 },
  { daysAgo: 52, hour: 8, minute: 24, kind: 'TOP_UP', to: 'Vik1234', amount: 60.00 },
  { daysAgo: 51, hour: 13, minute: 2, kind: 'TRANSFER', from: 'example', to: 'ivan123', amount: 42.50, note: 'Concert tickets' },
  { daysAgo: 50, hour: 7, minute: 30, kind: 'SUBSCRIPTION', from: 'ivan123', type: 'PREMIUM', period: 'MONTHLY' },
  { daysAgo: 49, hour: 19, minute: 55, kind: 'TRANSFER', from: 'Vik1234', to: 'example', amount: 18.00, note: 'Lunch, thank you!' },
  { daysAgo: 47, hour: 7, minute: 15, kind: 'SUBSCRIPTION', from: 'example', type: 'PREMIUM', period: 'MONTHLY' },
  { daysAgo: 46, hour: 18, minute: 12, kind: 'PAYMENT', card: '4821', shop: 'Corner Market', category: 'GROCERIES', amount: 23.40 },
  { daysAgo: 45, hour: 16, minute: 38, kind: 'TRANSFER', from: 'example', to: 'admin', amount: 26.40 },
  { daysAgo: 41, hour: 11, minute: 20, kind: 'TOP_UP', to: 'example', amount: 220.00 },
  { daysAgo: 40, hour: 7, minute: 5, kind: 'SUBSCRIPTION', from: 'admin', type: 'ULTIMATE', period: 'MONTHLY' },
  { daysAgo: 40, hour: 12, minute: 5, kind: 'POCKET', pocket: 'Holiday', amount: 90.00 },
  { daysAgo: 40, hour: 12, minute: 6, kind: 'ROUND_UPS', pocket: 'Holiday' },
  { daysAgo: 38, hour: 21, minute: 47, kind: 'TRANSFER', from: 'example', to: 'ivan123', amount: 64.00, note: 'Your part of the train' },
  { daysAgo: 36, hour: 20, minute: 0, kind: 'PAYMENT', card: '4821', shop: 'Cinema Lumen', category: 'ENTERTAINMENT', amount: 18.00 },
  { daysAgo: 34, hour: 12, minute: 9, kind: 'TRANSFER', from: 'ivan123', to: 'example', amount: 45.00 },
  { daysAgo: 33, hour: 15, minute: 26, kind: 'TRANSFER', from: 'admin', to: 'ivan123', amount: 90.00 },
  { daysAgo: 30, hour: 9, minute: 51, kind: 'TRANSFER', from: 'example', to: 'Vik1234', amount: 12.75 },
  { daysAgo: 27, hour: 18, minute: 22, kind: 'SHARE', from: 'Vik1234', pocket: 'Holiday', amount: 30.00 },
  { daysAgo: 26, hour: 17, minute: 33, kind: 'TOP_UP', to: 'example', amount: 210.00 },
  { daysAgo: 25, hour: 20, minute: 15, kind: 'PAYMENT', card: '0937', shop: 'Paper & Pen', category: 'SHOPPING', amount: 39.90 },
  { daysAgo: 24, hour: 9, minute: 35, kind: 'POCKET', pocket: 'Rainy day', amount: 25.00 },
  { daysAgo: 23, hour: 18, minute: 12, kind: 'TOP_UP', to: 'example', wallet: 'Household', amount: 80.00 },
  { daysAgo: 22, hour: 8, minute: 35, kind: 'TOP_UP', to: 'ivan123', wallet: 'Household', amount: 80.00 },
  { daysAgo: 22, hour: 20, minute: 14, kind: 'TRANSFER', from: 'example', to: 'ivan123', amount: 33.20 },
  { daysAgo: 21, hour: 17, minute: 22, kind: 'PAYMENT', card: '4821', shop: 'Corner Market', category: 'GROCERIES', amount: 31.85 },
  { daysAgo: 20, hour: 0, minute: 10, kind: 'RENEWAL', from: 'ivan123', type: 'PREMIUM', period: 'MONTHLY' },
  { daysAgo: 19, hour: 21, minute: 10, kind: 'PAYMENT', card: '4821', shop: 'Magpie Music', category: 'ENTERTAINMENT', amount: 9.99 },
  { daysAgo: 18, hour: 14, minute: 48, kind: 'TRANSFER', from: 'admin', to: 'example', amount: 27.50, note: 'Books' },
  { daysAgo: 17, hour: 0, minute: 10, kind: 'RENEWAL', from: 'example', type: 'PREMIUM', period: 'MONTHLY' },
  { daysAgo: 15, hour: 0, minute: 5, kind: 'TRANSFER', from: 'example', to: 'Vik1234', amount: 58.90, note: 'Birthday present for Mum', scheduled: true },
  { daysAgo: 14, hour: 18, minute: 30, kind: 'PAYMENT', card: '3305', shop: 'Town Energy', category: 'BILLS', amount: 46.20 },
  { daysAgo: 13, hour: 12, minute: 15, kind: 'EXCHANGE', from: 'example', to: 'USD', amount: 80.00, feePerMille: 5 },
  { daysAgo: 12, hour: 8, minute: 5, kind: 'PAYMENT', card: '4821', shop: 'City Tram', category: 'TRANSPORT', amount: 12.00 },
  { daysAgo: 11, hour: 10, minute: 42, kind: 'TOP_UP', to: 'example', amount: 120.00 },
  { daysAgo: 11, hour: 10, minute: 50, kind: 'POCKET', pocket: 'Holiday', amount: 60.00 },
  { daysAgo: 10, hour: 0, minute: 10, kind: 'RENEWAL', from: 'admin', type: 'ULTIMATE', period: 'MONTHLY' },
  { daysAgo: 9, hour: 19, minute: 15, kind: 'POCKET', pocket: 'Weekend in the mountains', amount: 60.00 },
  { daysAgo: 8, hour: 0, minute: 5, kind: 'TRANSFER', from: 'example', to: 'ivan123', amount: 21.30, note: 'Phone bill', scheduled: true, chosenCategory: 'BILLS' },
  { daysAgo: 7, hour: 17, minute: 55, kind: 'TRANSFER', from: 'example', to: 'Vik1234', wallet: 'Household', amount: 28.50, note: 'Paint for the kitchen' },
  { daysAgo: 6, hour: 19, minute: 40, kind: 'PAYMENT', card: '4821', shop: 'Noodle House', category: 'RESTAURANTS', amount: 27.50 },
  { daysAgo: 5, hour: 0, minute: 12, kind: 'PAYMENT', card: '4821', shop: 'City Tram', category: 'TRANSPORT', amount: 12.00, recurring: 'WEEKLY' },
  { daysAgo: 5, hour: 18, minute: 3, kind: 'TRANSFER', from: 'example', to: 'admin', amount: 47.60 },
  { daysAgo: 4, hour: 21, minute: 12, kind: 'TRANSFER', from: 'example', to: 'ivan123', amount: 24.00, currency: 'USD', note: 'Museum tickets' },
  { daysAgo: 3, hour: 11, minute: 39, kind: 'TRANSFER', from: 'Vik1234', to: 'example', amount: 15.00, note: 'Taxi' },
  { daysAgo: 3, hour: 18, minute: 20, kind: 'PAYMENT', card: '3305', shop: 'Corner Market', category: 'GROCERIES', amount: 12.60 },
  { daysAgo: 2, hour: 12, minute: 45, kind: 'PAYMENT', card: '4821', shop: 'Corner Market', category: 'GROCERIES', amount: 14.20 },
  { daysAgo: 2, hour: 16, minute: 21, kind: 'TRANSFER', from: 'admin', to: 'Vik1234', amount: 35.00 },
  { daysAgo: 1, hour: 10, minute: 24, kind: 'PAYMENT', card: '7306', shop: 'Skyline Travel', category: 'TRAVEL', amount: 320.00, declined: 'Not enough funds' },
  { daysAgo: 1, hour: 20, minute: 58, kind: 'TRANSFER', from: 'example', to: 'ivan123', amount: 9.90, note: 'Pizza night' },
];

function round(n) {
  return Math.round(n * 100) / 100;
}

/** Stable enough to look like the real thing and to stay put between reloads. */
function seedId(index) {
  return `5eed0000-0000-4000-8000-${String(index).padStart(12, '0')}`;
}

function buildRegistry() {
  const wallets = structuredClone(BASE_WALLETS);
  const pockets = structuredClone(BASE_POCKETS);
  const members = structuredClone(BASE_MEMBERS);
  const transactions = [];

  const idOf = (username) => SEED_USERS.find((u) => u.username === username).id;
  const walletFor = (username, currency = 'EUR', name = null) => wallets.find((w) => (
    name === null ? w.ownerId === idOf(username) && w.currency === currency : w.nickname === name));

  const record = (wallet, moment, type, amount, purpose, failureReason = null, personId = wallet.ownerId) => {
    const incoming = type === 'DEPOSIT';
    if (failureReason === null) {
      wallet.balance = round(wallet.balance + (incoming ? amount : -amount));
      wallet.updatedOn = localIso(moment);
    }

    const transaction = {
      id: seedId(transactions.length + 1),
      ownerId: personId,
      sender: incoming ? SMART_WALLET_IDENTIFIER : wallet.id,
      receiver: incoming ? wallet.id : SMART_WALLET_IDENTIFIER,
      amount,
      currency: wallet.currency,
      type,
      ...purpose,
      failureReason,
      status: failureReason === null ? 'SUCCEEDED' : 'FAILED',
      createdOn: localIso(moment),
      balanceLeft: wallet.balance,
    };
    transactions.push(transaction);

    // Whoever shares the wallet by then has it in their activity as well
    if (wallet.partnerId && transaction.createdOn >= wallet.partnerSince) {
      transactions.push({
        ...transaction,
        id: seedId(transactions.length + 1),
        ownerId: personId === wallet.ownerId ? wallet.partnerId : wallet.ownerId,
        madeBy: SEED_USERS.find(({ id }) => id === personId).username,
      });
    }
  };

  const intoPocket = (pocket, moment, amount) => {
    record(wallets.find((wallet) => wallet.id === pocket.walletId), moment, 'WITHDRAWAL', amount,
      { description: `To pocket ${pocket.name}`, category: 'POCKET', counterparty: pocket.name });
    pocket.balance = round(pocket.balance + amount);
  };

  for (const event of SEED_LEDGER) {
    const moment = at(event.daysAgo, event.hour, event.minute);

    if (event.kind === 'TOP_UP') {
      record(walletFor(event.to, 'EUR', event.wallet), moment, 'DEPOSIT', event.amount,
        { description: `Top-up ${event.amount.toFixed(2)} EUR`, category: 'TOP_UP' }, null, idOf(event.to));
      continue;
    }

    if (event.kind === 'SUBSCRIPTION' || event.kind === 'RENEWAL') {
      const { from, type, period } = event;
      record(walletFor(from), moment, 'WITHDRAWAL', SUBSCRIPTION_PRICES[type][period], event.kind === 'RENEWAL'
        ? { description: `Renewal of ${period} ${type}`, category: 'SUBSCRIPTION', renewed: { type, until: monthFrom(event.daysAgo) } }
        : { description: `Upgrade request for ${period} ${type}`, category: 'SUBSCRIPTION' });
      continue;
    }

    if (event.kind === 'PAYMENT') {
      const { id, name, lastFour, walletId, ownerId } = SEED_CARDS.find((card) => card.lastFour === event.card);
      const wallet = wallets.find((own) => own.id === walletId);
      record(wallet, moment, 'WITHDRAWAL', event.amount, {
        description: `Card payment at ${event.shop}`,
        category: event.category,
        counterparty: event.shop,
        card: { id, name, lastFour },
        recurring: event.recurring,
      }, event.declined, ownerId);

      const pocket = pockets.find((own) => own.id === wallet.roundUpsInto);
      const change = round(Math.ceil(event.amount) - event.amount);
      if (pocket && change > 0 && !event.declined) {
        record(wallet, moment, 'WITHDRAWAL', change, {
          description: `Round-up to pocket ${pocket.name}`,
          category: 'ROUND_UP',
          counterparty: pocket.name,
          roundUpOf: transactions.at(-1).id,
        });
        pocket.balance = round(pocket.balance + change);
        pocket.roundedUp = round((pocket.roundedUp ?? 0) + change);
      }
      continue;
    }

    if (event.kind === 'ROUND_UPS') {
      const pocket = pockets.find(({ name }) => name === event.pocket);
      wallets.find((wallet) => wallet.id === pocket.walletId).roundUpsInto = pocket.id;
      continue;
    }

    if (event.kind === 'POCKET') {
      intoPocket(pockets.find(({ name }) => name === event.pocket), moment, event.amount);
      continue;
    }

    if (event.kind === 'SHARE') {
      const pocket = pockets.find(({ name }) => name === event.pocket);
      const [person, owner] = [({ username }) => username === event.from, ({ id }) => id === pocket.ownerId]
        .map((wanted) => SEED_USERS.find(wanted));
      const purpose = {
        description: `Transfer ${person.username} <> ${owner.username} (${event.amount.toFixed(2)} EUR)`,
        category: 'TRANSFER',
        note: pocket.name,
      };
      record(walletFor(person.username), moment, 'WITHDRAWAL', event.amount, { ...purpose, counterparty: owner.username });
      record(wallets.find((wallet) => wallet.id === pocket.walletId), moment, 'DEPOSIT', event.amount,
        { ...purpose, counterparty: person.username });
      intoPocket(pocket, moment, event.amount);

      const member = members.find(({ pocketId, personId }) => pocketId === pocket.id && personId === person.id);
      member.added = round(member.added + event.amount);
      member.remaining = round(member.remaining + event.amount);
      continue;
    }

    if (event.kind === 'EXCHANGE') {
      const [from, to] = [walletFor(event.from), walletFor(event.from, event.to)];
      const { rate, fee, received } = quote(event.feePerMille, event.amount, from.currency, to.currency);
      const purpose = {
        description: `Exchange ${event.amount.toFixed(2)} ${from.currency} to ${received.toFixed(2)} ${to.currency}`,
        category: 'EXCHANGE',
      };
      record(from, moment, 'WITHDRAWAL', event.amount, { ...purpose, counterparty: to.nickname,
        conversion: { amount: received, currency: to.currency, rate, fee } });
      record(to, moment, 'DEPOSIT', received, { ...purpose, counterparty: from.nickname,
        conversion: { amount: event.amount, currency: from.currency, rate, fee } });
      continue;
    }

    const currency = event.currency ?? 'EUR';
    const arriving = convert(event.amount, currency, 'EUR');
    const conversion = (amount, other) => (currency === 'EUR'
      ? null : { amount, currency: other, rate: rateOf(currency, 'EUR'), fee: 0 });
    const purpose = {
      description: `Transfer ${event.from} <> ${event.to} (${event.amount.toFixed(2)} ${currency})`,
      category: 'TRANSFER',
      note: event.note,
    };
    record(walletFor(event.from, currency, event.wallet), moment, 'WITHDRAWAL', event.amount,
      { ...purpose, counterparty: event.to, conversion: conversion(arriving, 'EUR'), scheduled: event.scheduled,
        chosenCategory: event.chosenCategory }, null, idOf(event.from));
    record(walletFor(event.to), moment, 'DEPOSIT', arriving,
      { ...purpose, counterparty: event.from, conversion: conversion(event.amount, currency) });
  }

  return { wallets, transactions, pockets, members };
}

const registry = buildRegistry();

export const SEED_WALLETS = registry.wallets;

export const SEED_TRANSACTIONS = registry.transactions;

export const SEED_POCKETS = registry.pockets;

export const SEED_MEMBERS = registry.members;

// In the order they were made. The paid ones are transfers in the ledger, too.
const SEED_ASKED = [
  { from: 'admin', to: 'example', amount: 35.00, note: 'Ski pass', asked: at(6, 9, 5), status: 'DECLINED', answered: at(6, 9, 48) },
  { from: 'example', to: 'Vik1234', amount: 15.00, note: 'Taxi', asked: at(4, 8, 20), status: 'PAID', answered: at(3, 11, 39) },
  { from: 'example', to: 'ivan123', amount: 8.40, note: 'Coffee and cake', asked: at(2, 17, 12), status: 'OPEN' },
  { from: 'Vik1234', to: 'example', amount: 18.00, note: 'Cinema and popcorn', asked: at(1, 19, 45), status: 'OPEN' },
  { from: 'ivan123', to: 'example', amount: 9.90, note: 'Pizza night', asked: at(1, 20, 31), status: 'PAID', answered: at(1, 20, 58) },
];

export const SEED_REQUESTS = SEED_ASKED.map(({ from, to, asked, answered, ...request }, index) => {
  const [requester, payer] = [from, to].map((name) => SEED_USERS.find(({ username }) => username === name));
  return {
    ...request,
    id: `5eed0000-0000-4000-9000-${String(index + 1).padStart(12, '0')}`,
    requesterId: requester.id,
    payerId: payer.id,
    walletId: SEED_WALLETS.find((wallet) => wallet.ownerId === requester.id && wallet.main).id,
    createdOn: localIso(asked),
    answeredOn: answered ? localIso(answered) : null,
  };
});

// Groups that share their bills: in the first one the example owes something, in
// the second one it gets something back, and it is invited to the third one. What
// was paid at a shop is in the ledger, too.
const SEED_SHARING = [
  {
    name: 'Flat', people: ['ivan123', 'example'], invited: [], made: at(43, 18, 30),
    bills: [
      { paidBy: 'ivan123', description: 'Electricity', amount: 61.80, on: at(24, 19, 5) },
      { paidBy: 'example', shop: 'Corner Market', amount: 31.85, on: at(21, 17, 22) },
    ],
  },
  {
    name: 'Vienna', people: ['example', 'Vik1234', 'ivan123'], invited: [], made: at(12, 20, 10),
    bills: [
      { paidBy: 'example', description: 'Train tickets', amount: 96.00, on: at(11, 9, 20) },
      { paidBy: 'Vik1234', inCashTo: 'example', amount: 32.00, on: at(10, 21, 15) },
      { paidBy: 'ivan123', description: 'Museum', amount: 42.00, on: at(7, 15, 30) },
      { paidBy: 'example', shop: 'Noodle House', amount: 27.50, on: at(6, 19, 40) },
      { paidBy: 'Vik1234', description: 'Taxi', amount: 18.00, on: at(6, 22, 5), without: 'example' },
    ],
  },
  {
    name: 'Birthday present', people: ['Vik1234', 'ivan123'], invited: ['example'], made: at(1, 17, 25),
    bills: [{ paidBy: 'Vik1234', description: 'Espresso machine', amount: 189.00, on: at(1, 17, 40) }],
  },
];

function buildGroups() {
  const groups = [];
  const groupMembers = [];
  const bills = [];
  const idOf = (kind, rows) => `5eed000${kind}-0000-4000-8000-${String(rows.length + 1).padStart(12, '0')}`;
  const person = (name) => SEED_USERS.find(({ username }) => username === name).id;

  for (const { name, people, invited, made, bills: paid } of SEED_SHARING) {
    const group = { id: idOf(1, groups), name, currency: 'EUR', createdOn: localIso(made) };
    groups.push(group);

    [...people, ...invited].forEach((username, i) => groupMembers.push({
      id: idOf(2, groupMembers), groupId: group.id, personId: person(username), inviterId: person(people[0]),
      createdOn: localIso(made),
      // One after the other
      joinedOn: people.includes(username) ? localIso(new Date(made.getTime() + i * 60_000)) : null,
    }));

    for (const { paidBy, description, shop, inCashTo, without, amount, on } of paid) {
      // Whoever has paid bears the first cent that is left over
      const others = people.filter((username) => ![paidBy, without].includes(username));
      const moment = localIso(on);
      bills.push({
        id: idOf(3, bills), groupId: group.id, kind: inCashTo ? 'CASH' : 'BILL',
        payerId: person(paidBy), adderId: person(inCashTo ?? paidBy), description: description ?? shop ?? null, amount,
        paidOn: moment, createdOn: moment,
        transactionId: shop ? SEED_TRANSACTIONS.find((tx) => tx.counterparty === shop && tx.createdOn === moment).id : null,
        shares: divide(amount, inCashTo ? [inCashTo] : [paidBy, ...others], false).shares
          .map((share) => ({ personId: person(share.person), amount: share.amount })),
      });
    }
  }
  return { groups, groupMembers, bills };
}

const sharing = buildGroups();

export const SEED_GROUPS = sharing.groups;

export const SEED_GROUP_MEMBERS = sharing.groupMembers;

export const SEED_BILLS = sharing.bills;

// What people were told about until then has been read already.
export const SEEN_UNTIL = localIso(at(2, 0, 0));

// The most to spend in a month, for everything or for one category.
export const SEED_BUDGETS = [
  { category: null, amount: 350.00 },
  { category: 'GROCERIES', amount: 80.00 },
  { category: 'RESTAURANTS', amount: 25.00 },
].map((budget, index) => ({
  ...budget,
  id: `5eed0000-0000-4000-a000-${String(index + 1).padStart(12, '0')}`,
  ownerId: SEED_USERS.find(({ username }) => username === 'example').id,
  createdOn: localIso(at(38 - index, 9, 0)),
}));

// Transfers that are made later. The two that have already been paid are in the
// ledger as well, sent shortly after midnight.
export const SEED_SCHEDULES = [
  { to: 'ivan123', amount: 21.30, note: 'Phone bill', frequency: 'MONTHLY', first: at(8, 0, 0), paid: true },
  { to: 'Vik1234', amount: 15.00, note: 'Guitar lesson', frequency: 'WEEKLY', first: at(-3, 0, 0) },
  { to: 'Vik1234', amount: 58.90, note: 'Birthday present for Mum', frequency: 'ONCE', first: at(15, 0, 0), paid: true },
].map(({ to, first, paid = false, ...transfer }, index) => {
  const owner = SEED_USERS.find(({ username }) => username === 'example');
  const firstDay = dayOf(first);
  return {
    ...transfer,
    id: `5eed0000-0000-4000-b000-${String(index + 1).padStart(12, '0')}`,
    ownerId: owner.id,
    walletId: SEED_WALLETS.find((wallet) => wallet.ownerId === owner.id && wallet.main).id,
    recipientId: SEED_USERS.find(({ username }) => username === to).id,
    firstDay,
    nextDate: paid ? nextAfter(transfer.frequency, firstDay, firstDay) : firstDay,
    paused: false,
    paymentId: paid ? SEED_TRANSACTIONS.find((tx) => tx.ownerId === owner.id && tx.counterparty === to
      && tx.amount === transfer.amount && tx.createdOn.startsWith(firstDay)).id : null,
    createdOn: localIso(at(30 - index, 9, 0)),
  };
});

// Shops that charge a card by themselves. What they have been paid is in the
// ledger as well, the first time by hand.
export const SEED_RECURRING = [
  { shop: 'MAGPIE_MUSIC', name: 'Magpie Music', amount: 9.99, frequency: 'MONTHLY', first: at(19, 21, 10), last: at(19, 21, 10) },
  { shop: 'CITY_TRAM', name: 'City Tram', amount: 12.00, frequency: 'WEEKLY', first: at(12, 8, 5), last: at(5, 0, 12) },
].map(({ shop, name, amount, frequency, first, last }, index) => {
  const card = SEED_CARDS.find(({ lastFour }) => lastFour === '4821');
  return {
    id: `5eed0000-0000-4000-c000-${String(index + 1).padStart(12, '0')}`,
    ownerId: card.ownerId,
    cardId: card.id,
    shop,
    amount,
    frequency,
    firstDay: dayOf(first),
    nextDate: nextAfter(frequency, dayOf(first), dayOf(last)),
    paymentId: SEED_TRANSACTIONS.find((tx) => tx.counterparty === name && tx.createdOn === localIso(last)).id,
    createdOn: localIso(first),
  };
});

// Dated off today so the dashboard never opens on a subscription that ran out
// months ago. The completed rows are the tiers the ledger's charges paid for,
// and the active ones go on for a month from the day the ledger renews them.
export const SEED_SUBSCRIPTIONS = [
  {
    id: '126af97e-46af-4596-900e-1609c4769c90',
    ownerId: 'a4f1c9e2-3b7d-4c81-9f26-5d8e0a1b7c34',
    status: 'COMPLETED',
    period: 'MONTHLY',
    type: 'DEFAULT',
    price: 0.00,
    renewalAllowed: true,
    createdOn: localIso(at(56, 9, 10)),
    expiryOn: localIso(at(47, 7, 15)),
  },
  {
    id: '5f2a1b0c-9d8e-4f7a-6b5c-4d3e2f1a0b99',
    ownerId: 'a4f1c9e2-3b7d-4c81-9f26-5d8e0a1b7c34',
    status: 'ACTIVE',
    period: 'MONTHLY',
    type: 'PREMIUM',
    price: 19.99,
    renewalAllowed: true,
    createdOn: localIso(at(47, 7, 15)),
    expiryOn: `${monthFrom(17)}T00:00:00`,
  },
  {
    id: '8c1d0e9f-2a3b-4c5d-8e7f-6a5b4c3d2e11',
    ownerId: 'b7e2d0a4-6c19-4f53-8a7b-2e9f4c6d1a85',
    status: 'COMPLETED',
    period: 'MONTHLY',
    type: 'DEFAULT',
    price: 0.00,
    renewalAllowed: true,
    createdOn: localIso(at(54, 10, 0)),
    expiryOn: localIso(at(40, 7, 5)),
  },
  {
    id: '237bf08f-57ba-56a7-011f-2710d5870d01',
    ownerId: 'b7e2d0a4-6c19-4f53-8a7b-2e9f4c6d1a85',
    status: 'ACTIVE',
    period: 'MONTHLY',
    type: 'ULTIMATE',
    price: 49.99,
    renewalAllowed: true,
    createdOn: localIso(at(40, 7, 5)),
    expiryOn: `${monthFrom(10)}T00:00:00`,
  },
  {
    id: '348cf19a-68cb-67b8-122a-3821e6981e12',
    ownerId: '3f76daea-f0ea-4654-be8c-905c31ff7eb8',
    status: 'ACTIVE',
    period: 'MONTHLY',
    type: 'DEFAULT',
    price: 0.00,
    renewalAllowed: true,
    createdOn: localIso(at(52, 8, 20)),
    expiryOn: daysAhead(30),
  },
  {
    id: '459df20b-79dc-78c9-233b-4932f7092f23',
    ownerId: '9c8d7e6f-5a4b-3c2d-1e0f-9a8b7c6d5e4f',
    status: 'ACTIVE',
    period: 'MONTHLY',
    type: 'PREMIUM',
    price: 19.99,
    renewalAllowed: true,
    createdOn: localIso(at(50, 7, 30)),
    expiryOn: `${monthFrom(20)}T00:00:00`,
  },
];
