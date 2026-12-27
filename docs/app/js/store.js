// The demo's stand-in for the database and the HTTP session.
//
// State lives in sessionStorage so it survives a link click, but nothing is
// meant to outlive a visit: reloading the page throws the registry away and
// drops you back on the login screen. Every write mirrors what the
// corresponding service does in src/main/java/app - the arithmetic and the
// failure reasons are the same, so the demo tells the same story the real
// application would.

import {
  SEED_USERS, SEED_WALLETS, SEED_SUBSCRIPTIONS, SEED_TRANSACTIONS, SEED_CARDS, SEED_POCKETS, SEED_MEMBERS,
  SEED_REQUESTS, SEED_BUDGETS, SEED_SCHEDULES, SEED_RECURRING, SEED_GROUPS, SEED_GROUP_MEMBERS, SEED_BILLS,
  SUBSCRIPTION_PRICES, SMART_WALLET_IDENTIFIER,
} from './seed.js?v=2.32.0';
import { dayOf, localIso, periodAfter } from './dates.js?v=2.32.0';
import { convert, inEuro, price, priceIn, rateOf } from './rates.js?v=2.32.0';

export { localIso };

const KEY = 'smart-wallet-demo-v20';

// Set just before a reload the demo asks for itself, so that reload is not
// mistaken for the visitor pressing F5.
const SELF_RELOAD_KEY = 'smart-wallet-demo-self-reload';
const NOTICE_KEY = 'smart-wallet-demo-notice';

// WalletService failure reasons, verbatim.
const INACTIVE_WALLET_FAILURE_REASON = 'Inactive wallet';
const INSUFFICIENT_FUNDS_FAILURE_REASON = 'Not enough funds';
const WALLET_NOT_OWNED_BY_USER_FAILURE_REASON = 'Wallet not owned by user';
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun',
                'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

function freshState() {
  return {
    // What the HTTP session knows: who is logged in, or how far somebody has got
    session: {},
    users: structuredClone(SEED_USERS),
    wallets: structuredClone(SEED_WALLETS),
    subscriptions: structuredClone(SEED_SUBSCRIPTIONS),
    transactions: structuredClone(SEED_TRANSACTIONS),
    cards: structuredClone(SEED_CARDS),
    // Shops that charge a card again and again, and shops that may not
    recurring: structuredClone(SEED_RECURRING),
    blockedShops: [],
    pockets: structuredClone(SEED_POCKETS),
    // Who saves in the pockets of others, or is invited to
    members: structuredClone(SEED_MEMBERS),
    requests: structuredClone(SEED_REQUESTS),
    // Groups that share their bills, who is in them or invited to, and who has paid what for whom
    groups: structuredClone(SEED_GROUPS),
    groupMembers: structuredClone(SEED_GROUP_MEMBERS),
    bills: structuredClone(SEED_BILLS),
    budgets: structuredClone(SEED_BUDGETS),
    schedules: structuredClone(SEED_SCHEDULES),
    // Which exchange rates somebody waits for
    alerts: [],
    orders: [],
    // What everything paid to one person or at one shop counts for
    categoryRules: [],
    // What people were told, and how many of the transactions they were told about
    news: { told: [], payments: 0 },
  };
}

function read() {
  try {
    const raw = sessionStorage.getItem(KEY);
    if (raw) {
      const parsed = JSON.parse(raw);
      if (parsed && Array.isArray(parsed.users)) {
        // Ensure all seeded users, wallets, and subscriptions exist
        for (const su of SEED_USERS) {
          if (!parsed.users.some((u) => u.username.toLowerCase() === su.username.toLowerCase())) {
            parsed.users.push(structuredClone(su));
          }
        }
        for (const sw of SEED_WALLETS) {
          if (!parsed.wallets.some((w) => w.id === sw.id)) {
            parsed.wallets.push(structuredClone(sw));
          }
        }
        for (const ss of SEED_SUBSCRIPTIONS) {
          if (!parsed.subscriptions.some((s) => s.id === ss.id)) {
            parsed.subscriptions.push(structuredClone(ss));
          }
        }
        return parsed;
      }
    }
  } catch {
    // Private windows and blocked site data both land here; fall through to a
    // fresh in-memory state rather than breaking the page.
  }
  return freshState();
}

let state = read();

export function persist() {
  try {
    sessionStorage.setItem(KEY, JSON.stringify(state));
  } catch {
    // Nothing to do - the demo still works, it just will not survive a reload.
  }
}

/** The stored rows of one kind, for the module of a feature. It calls persist() after a change. */
export function rows(kind) {
  return state[kind];
}

/**
 * Reloads the current page without losing the demo's state.
 *
 * The pages redraw themselves by reloading after a write - a top-up, a wallet
 * switch - and those reloads have to survive the guard below, so they leave a
 * marker behind on the way out.
 */
export function refresh(notice) {
  if (notice) {
    leaveNotice(notice);
  }
  try {
    sessionStorage.setItem(SELF_RELOAD_KEY, '1');
  } catch {
    // Without the marker the reload starts over, which is no worse than the
    // storage being unavailable in the first place.
  }
  window.location.reload();
}

/** The cookie `amounts` of the application: whether no amounts should be on the screen. */
export function hidesAmounts() {
  return Boolean(state.hidesAmounts);
}

export function switchAmounts() {
  state.hidesAmounts = !state.hidesAmounts;
  persist();
  refresh();
}

/** False if the browser blocks the storage. Every page would begin with nobody logged in. */
export function canRemember() {
  persist();
  try {
    return sessionStorage.getItem(KEY) !== null;
  } catch {
    return false;
  }
}

/** Something for the page that comes next to say. */
export function leaveNotice(notice) {
  try {
    sessionStorage.setItem(NOTICE_KEY, notice);
  } catch {
    // It is not said then, but it was done all the same.
  }
}

/** What the last form did, once: the page shows it after it has reloaded. */
export function takeNotice() {
  try {
    const notice = sessionStorage.getItem(NOTICE_KEY);
    sessionStorage.removeItem(NOTICE_KEY);
    return notice;
  } catch {
    return null;
  }
}

function wasSelfReload() {
  try {
    const marked = sessionStorage.getItem(SELF_RELOAD_KEY) === '1';
    sessionStorage.removeItem(SELF_RELOAD_KEY);
    return marked;
  } catch {
    return false;
  }
}

function isBrowserReload() {
  const [navigation] = performance.getEntriesByType('navigation');
  if (navigation) {
    return navigation.type === 'reload';
  }
  // Safari below 15 has no navigation timing entry, only the legacy counter.
  return Boolean(performance.navigation) && performance.navigation.type === 1;
}

function isLoginPage() {
  const path = window.location.pathname;
  return path.endsWith('/') || path.endsWith('/index.html');
}

// Pressing F5 starts the demo over: the seeded registry comes back and the
// visitor lands on the login page, rather than carrying half-finished state
// into a session the browser no longer has a page for.
if (isBrowserReload() && !wasSelfReload()) {
  reset();
  if (!isLoginPage()) {
    window.location.replace('index.html');
  }
}

export function uuid() {
  if (crypto.randomUUID) {
    return crypto.randomUUID();
  }
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    return (c === 'x' ? r : (r & 0x3) | 0x8).toString(16);
  });
}

export function nowIso() {
  return localIso(new Date());
}

/* ------------------------------------------------------------------ session */

/** For what a page has to remember until the next one. Call persist() after a change. */
export function session() {
  return state.session;
}

/** The account with this name, in small or in capital letters. */
export function accountNamed(username) {
  return state.users.find((u) => u.username.toLowerCase() === username.toLowerCase()) ?? null;
}

/** RejectedException.unknownPerson: real names are short, so the beginning of a long text is enough. */
function unknownPerson(username) {
  const signs = [...username];
  return `Nobody here is called ${signs.length > 30 ? `${signs.slice(0, 30).join('')}…` : username}. Check the spelling.`;
}

/** RejectedException.closedAccount */
const closedAccount = ({ username }) => `${username} has closed their account.`;

/** UserService.getByUsername: somebody to have a payment with, or why that is not possible. */
export function personNamed(username, field) {
  const user = accountNamed(username);
  if (!user) {
    return { field, error: unknownPerson(username) };
  }
  if (user.closedOn) {
    return { field, error: closedAccount(user) };
  }
  // That the account is deactivated is only for its owner to know
  return user.active ? { user } : { field, error: `Payments with ${user.username} are not possible at the moment.` };
}

/** Returns the page that follows: a link that was opened before, or the home page. */
export function signIn(user) {
  const next = state.session.wanted ?? 'home.html';
  state.session = { userId: user.id, since: nowIso() };
  persist();
  return next;
}

export function register(username, password, country) {
  const cleanUsername = (username || '').trim();
  if (!cleanUsername) {
    return { error: 'Username cannot be blank' };
  }
  if (!password) {
    return { error: 'Password cannot be blank' };
  }
  if (state.users.some((u) => u.username.toLowerCase() === cleanUsername.toLowerCase())) {
    return { error: 'This username is already taken. Choose another one.' };
  }

  const userId = uuid();
  const now = nowIso();

  const newUser = {
    id: userId,
    username: cleanUsername,
    password,
    ownPassword: true,
    firstName: '',
    lastName: '',
    email: '',
    profilePicture: '',
    role: 'USER',
    country: country || 'BULGARIA',
    active: true,
    createdOn: now,
    updatedOn: now,
  };

  const defaultWallet = {
    id: uuid(),
    ownerId: userId,
    nickname: 'Vault Zero',
    status: 'ACTIVE',
    balance: 20.00,
    currency: 'EUR',
    main: true,
    createdOn: now,
    updatedOn: now,
  };

  state.users.push(newUser);
  state.wallets.push(defaultWallet);
  openPlan(newUser, 'DEFAULT', 'MONTHLY');

  return { user: newUser, next: signIn(newUser) };
}

export function signOut() {
  state.session = {};
  persist();
}

export function currentUser() {
  return state.users.find((u) => u.id === state.session.userId) ?? null;
}

/** Sends anyone who is not signed in back to the login page. */
/** The shortcuts in manifest.webmanifest. The login leads back to them. */
const SHORTCUTS = ['transfers.html', 'requests.html', 'exchange.html'];

export function requireUser() {
  const user = currentUser();
  if (!user) {
    const page = window.location.pathname.split('/').pop();
    if (SHORTCUTS.includes(page)) {
      state.session.wanted = page + window.location.search;
      persist();
    }
    window.location.href = 'index.html';
    return null;
  }
  return user;
}

export function reset() {
  state = freshState();
  persist();
}

/* ------------------------------------------------------------------- reads */

/**
 * Newest first, the way the repositories order their findAllBy... queries.
 *
 * Timestamps have no sub-second part, so several rows written in the same
 * second compare equal; the position in the list breaks the tie and keeps the
 * one written last at the top.
 */
function newestFirst(rows, userId) {
  return rows
    .map((row, index) => ({ row, index }))
    .filter(({ row }) => row.ownerId === userId)
    .sort((a, b) => b.row.createdOn.localeCompare(a.row.createdOn) || b.index - a.index)
    .map(({ row }) => row);
}

/** Whether this person can use a wallet, alone or together with somebody. */
export function isUsedBy({ ownerId, partnerId }, userId) {
  return userId !== undefined && [ownerId, partnerId].includes(userId);
}

/** Those that nobody else can use: the main one first, then in the order they were opened. */
export function ownWalletsOf(userId) {
  const wallets = state.wallets.filter((w) => w.ownerId === userId && !w.sharedOn);
  return [...wallets.filter((w) => w.main), ...wallets.filter((w) => !w.main)];
}

/** All that this person can use. The one for two people comes last. */
export function walletsOf(userId) {
  return [...ownWalletsOf(userId), ...state.wallets.filter((w) => w.sharedOn && isUsedBy(w, userId))];
}

/** The one who shares the wallet with this person, or null. */
export function otherIn({ ownerId, partnerId }, userId) {
  const otherId = ownerId === userId ? partnerId : ownerId;
  return state.users.find(({ id }) => id === otherId) ?? null;
}

/** Since when this person has the wallet: from its first day, or from the one on which they have joined. */
export function sinceOf({ ownerId, ownerSince, partnerSince, createdOn }, userId) {
  return (ownerId === userId ? ownerSince : partnerSince) ?? createdOn;
}

function ownWallet(user, walletId) {
  return state.wallets.find((w) => w.id === walletId && isUsedBy(w, user.id)) ?? null;
}

function ownerOf(wallet) {
  return state.users.find((user) => user.id === wallet.ownerId);
}

export function mainWalletOf(userId) {
  return walletsOf(userId).find((w) => w.main) ?? walletsOf(userId)[0] ?? null;
}

export function subscriptionsOf(userId) {
  return newestFirst(state.subscriptions, userId);
}

export function activeSubscriptionOf(userId) {
  return subscriptionsOf(userId).find((s) => s.status === 'ACTIVE') ?? null;
}

export function transactionsOf(userId) {
  return newestFirst(state.transactions, userId);
}

/** The latest movements of one wallet that this person has seen, on either side of them. */
export function latestOfWallet(user, wallet, count) {
  return transactionsOf(user.id)
    .filter((t) => t.sender === wallet.id || t.receiver === wallet.id)
    .slice(0, count);
}

export function transactionById(id) {
  return state.transactions.find((t) => t.id === id) ?? null;
}

/** The total of all wallets, in euros. */
export function balanceOf(userId) {
  return round(walletsOf(userId).reduce((sum, wallet) => sum + inEuro(wallet.balance, wallet.currency), 0));
}

export function isMultiCurrency(userId) {
  return new Set(walletsOf(userId).map((wallet) => wallet.currency)).size > 1;
}

/** SubscriptionType: what the plans are called, cost and allow. The fee is in thousandths. */
export const PLANS = [
  { type: 'DEFAULT', name: 'Standard', walletLimit: 1, cardLimit: 1, exchangeFee: 10, price: SUBSCRIPTION_PRICES.DEFAULT },
  { type: 'PREMIUM', name: 'Premium', walletLimit: 2, cardLimit: 3, exchangeFee: 5, price: SUBSCRIPTION_PRICES.PREMIUM },
  { type: 'ULTIMATE', name: 'Ultimate', walletLimit: 5, cardLimit: 10, exchangeFee: 0, price: SUBSCRIPTION_PRICES.ULTIMATE },
];

export function planOf(userId) {
  return PLANS.find(({ type }) => type === (activeSubscriptionOf(userId)?.type ?? 'DEFAULT'));
}

export function walletLimitLabel(plan) {
  return plan.walletLimit === 1 ? '1 wallet' : `${plan.walletLimit} wallets`;
}

export function exchangeFeeLabel(plan) {
  return `${plan.exchangeFee / 10}%`;
}

/* --------------------------------------------------------------- analytics */

/**
 * TransactionCategory: what kinds of movements there are, and what stands for them.
 * With an internal one the money stays with the same person, so it was not spent.
 * The ones of a shop are what was bought with a card.
 */
export const CATEGORIES = {
  TRANSFER: { label: 'Transfers', icon: 'send' },
  SUBSCRIPTION: { label: 'Subscriptions', icon: 'crown', wording: 'Plan payment' },
  TOP_UP: { label: 'Top-ups', icon: 'plus', wording: 'Money added' },
  EXCHANGE: { label: 'Exchanges', icon: 'repeat', wording: 'Exchange', internal: true },
  OWN_WALLETS: { label: 'Own wallets', icon: 'arrow-left-right', wording: 'Between your wallets', internal: true },
  POCKET: { label: 'Pockets', icon: 'piggy-bank', wording: 'Pocket', internal: true },
  ROUND_UP: { label: 'Round-ups', icon: 'coins', wording: 'Round-up', internal: true },
  GROCERIES: { label: 'Groceries', icon: 'shopping-cart', wording: 'Groceries', shop: true },
  RESTAURANTS: { label: 'Restaurants', icon: 'utensils', wording: 'Restaurants', shop: true },
  TRANSPORT: { label: 'Transport', icon: 'train-front', wording: 'Transport', shop: true },
  SHOPPING: { label: 'Shopping', icon: 'shopping-bag', wording: 'Shopping', shop: true },
  ENTERTAINMENT: { label: 'Entertainment', icon: 'clapperboard', wording: 'Entertainment', shop: true },
  HEALTH: { label: 'Health', icon: 'heart-pulse', wording: 'Health', shop: true },
  TRAVEL: { label: 'Travel', icon: 'plane', wording: 'Travel', shop: true },
  BILLS: { label: 'Bills', icon: 'zap', wording: 'Bills', shop: true },
  OTHER: { label: 'Other', icon: 'receipt-text' },
};

const WEEKS_CHARTED = 8;
const COUNTERPARTIES_CHARTED = 5;
const OTHERS_SHOWN = 5;

/** TransactionCategory.countedFor: what its owner has chosen, or else what kind of movement it is. */
export function countedFor({ category, chosenCategory }) {
  return chosenCategory ?? category;
}

function categoryOf(transaction) {
  return CATEGORIES[countedFor(transaction)].label;
}

/** Who the money moved to or from. Anything but a transfer moved against the platform. */
function counterpartyOf(transaction) {
  return transaction.counterparty ?? 'Smart Wallet';
}

function startOfWeek(date) {
  const start = new Date(date);
  // Monday, the way a European week reads.
  const weekday = (start.getDay() + 6) % 7;
  start.setDate(start.getDate() - weekday);
  start.setHours(0, 0, 0, 0);
  return start;
}

/** Amounts by name as parts of a total, the largest first. */
export function shareOut(totals, total) {
  return [...totals.entries()]
    .map(([name, amount]) => ({
      name,
      amount: round(amount),
      share: total > 0 ? amount / total : 0,
    }))
    .sort((a, b) => b.amount - a.amount);
}

/** Adds up in euros what has the same key. */
export function sumBy(rows, pick) {
  const totals = new Map();
  for (const row of rows) {
    const key = pick(row);
    totals.set(key, (totals.get(key) ?? 0) + inEuro(row.amount, row.currency));
  }
  return totals;
}

/** What really came in or went out. */
function settledOf(userId) {
  return transactionsOf(userId).filter((t) => t.status === 'SUCCEEDED' && !CATEGORIES[t.category].internal);
}

/** What was spent from that moment on, by category and in euros. If there is a last payment, nothing after it counts. */
export function spentSince(userId, from, last = null) {
  const settled = settledOf(userId);
  return sumBy(settled.slice(Math.max(settled.indexOf(last), 0))
    .filter((t) => t.type === 'WITHDRAWAL' && new Date(t.createdOn) >= from), countedFor);
}

/** From the one moment on and before the other. Null leaves that side open. */
function within({ createdOn }, start, end) {
  const moment = new Date(createdOn);
  return (start === null || moment >= start) && (end === null || moment < end);
}

function totalOf(rows, type) {
  return round(rows
    .filter((t) => t.type === type)
    .reduce((sum, t) => sum + inEuro(t.amount, t.currency), 0));
}

/** WeeklyChart: money in and out of the last weeks, the oldest first. */
export function weeklyChart(transactions) {
  const weeks = [];
  const thisWeek = startOfWeek(new Date());
  for (let back = WEEKS_CHARTED - 1; back >= 0; back -= 1) {
    const start = new Date(thisWeek);
    start.setDate(start.getDate() - back * 7);
    const end = new Date(start);
    end.setDate(end.getDate() + 7);

    const rows = transactions.filter((t) => within(t, start, end));
    weeks.push({
      label: `${start.getDate()} ${MONTHS[start.getMonth()]}`,
      moneyIn: totalOf(rows, 'DEPOSIT'),
      moneyOut: totalOf(rows, 'WITHDRAWAL'),
    });
  }

  // One scale for both sides of the chart: the best week in plus the heaviest
  // week out fill its height, and the axis sits where they meet.
  const peakIn = Math.max(...weeks.map((week) => week.moneyIn));
  const range = peakIn + Math.max(...weeks.map((week) => week.moneyOut));
  return { weeks, range: range || 1, axis: range ? peakIn / range : 0.5 };
}

/**
 * Everything the analytics page draws, for one user over one window.
 *
 * `days` is how far back the summary reaches; null covers everything. The
 * weekly chart always runs over the last eight weeks regardless, so the shape
 * of the last two months stays comparable whichever window is selected.
 */
export function analyticsOf(userId, days) {
  const settled = settledOf(userId);
  // Whole days, like the activity that a category leads to
  const today = new Date();
  const daysAgo = (count) => new Date(today.getFullYear(), today.getMonth(), today.getDate() - count);
  const from = days === null ? null : daysAgo(days - 1);
  const previousFrom = days === null ? null : daysAgo(2 * days - 1);

  const current = settled.filter((t) => within(t, from, null));
  const previous = from === null ? [] : settled.filter((t) => within(t, previousFrom, from));

  const moneyIn = totalOf(current, 'DEPOSIT');
  const moneyOut = totalOf(current, 'WITHDRAWAL');
  const previousOut = totalOf(previous, 'WITHDRAWAL');

  const spent = current.filter((t) => t.type === 'WITHDRAWAL');
  const categories = shareOut(sumBy(spent, categoryOf), moneyOut);
  const everyone = shareOut(sumBy(spent, counterpartyOf), moneyOut);

  // Past the fifth name the list stops saying anything, so the tail is one.
  const counterparties = everyone.slice(0, COUNTERPARTIES_CHARTED);
  const tail = everyone.slice(COUNTERPARTIES_CHARTED);
  if (tail.length > 0) {
    counterparties.push({
      name: CATEGORIES.OTHER.label,
      amount: round(tail.reduce((sum, entry) => sum + entry.amount, 0)),
      share: tail.reduce((sum, entry) => sum + entry.share, 0),
    });
  }

  return {
    from,
    moneyIn,
    moneyOut,
    net: round(moneyIn - moneyOut),
    previousOut,
    // Null rather than Infinity when there is nothing to compare against.
    outChange: previousOut > 0 ? (moneyOut - previousOut) / previousOut : null,
    categories,
    counterparties,
    ...weeklyChart(settled),
    movements: current.length,
  };
}

/** AnalyticsService.getAllLike: everything with the same person or shop, nothing if nobody is on the other side. */
export function allLike(payment) {
  const person = payment.category === 'TRANSFER';
  if (!person && !payment.card) {
    return [];
  }
  // A pocket can have the name of a shop, and a shop the name of a person
  return transactionsOf(payment.ownerId).filter((t) => t.counterparty === payment.counterparty
    && (person ? t.category === 'TRANSFER' : t.card));
}

/**
 * AnalyticsService.dealingsAround: the same person or shop in everything else, or null if nobody is on the other side.
 * What somebody who shares a wallet with the user has sent to a person is between those two.
 */
export function dealingsAround(payment) {
  const all = allLike(payment).filter(({ category, madeBy }) => category !== 'TRANSFER' || !madeBy);
  if (!all.includes(payment)) {
    return null;
  }
  const settled = all.filter(({ status }) => status === 'SUCCEEDED');
  return {
    name: payment.counterparty,
    person: payment.category === 'TRANSFER',
    paid: totalOf(settled, 'WITHDRAWAL'),
    received: totalOf(settled, 'DEPOSIT'),
    payments: settled.length,
    mixed: settled.some(({ currency }) => currency !== 'EUR'),
    others: all.filter((t) => t !== payment).slice(0, OTHERS_SHOWN),
  };
}

/* ------------------------------------------------------------------ writes */

/** TransactionService.followRule: its owner may have decided what everything paid to that person or at that shop counts for. */
function followRule(tx) {
  const person = tx.category === 'TRANSFER';
  if (tx.type === 'WITHDRAWAL' && (person || tx.card)) {
    tx.chosenCategory = state.categoryRules.find((rule) => rule.ownerId === tx.ownerId
      && rule.person === person && rule.name === tx.counterparty)?.category ?? null;
  }
}

function recordTransaction(tx) {
  followRule(tx);
  state.transactions.push(tx);
  persist();
  return tx;
}

/**
 * Transaction.copyFor: the same movement for the other one of two people who share the wallet. If the rest of the
 * money is in a wallet that only its owner can use, they see that it was this person, and nothing about that wallet.
 */
function copyFor(other, { username }, tx) {
  const { internal } = CATEGORIES[tx.category];
  return {
    ...tx,
    id: uuid(),
    ownerId: other.id,
    madeBy: username,
    category: internal ? 'TRANSFER' : tx.category,
    chosenCategory: null,
    counterparty: internal ? username : tx.counterparty,
    conversion: tx.conversion ? { ...tx.conversion, fee: null } : null,
  };
}

/** WalletService.recordForOther: what moves in a wallet of two people is in the activity of both. */
function recordForOther(wallet, user, tx) {
  const other = otherIn(wallet, user.id);
  if (other) {
    recordTransaction(copyFor(other, user, tx));
  }
  return tx;
}

/**
 * WalletService.charge. Ownership is checked first, exactly as the service
 * does, and a rejected charge is still recorded as a FAILED transaction.
 *
 * `purpose` says what the money was moved for, like Purpose does:
 * { description, category, counterparty, note, conversion, card, roundUpOf }
 */
export function charge(user, walletId, amount, purpose) {
  const wallet = state.wallets.find((w) => w.id === walletId);

  const tx = {
    id: uuid(),
    ownerId: user.id,
    sender: wallet ? wallet.id : String(walletId),
    receiver: SMART_WALLET_IDENTIFIER,
    amount,
    currency: wallet ? wallet.currency : 'EUR',
    type: 'WITHDRAWAL',
    ...purpose,
    failureReason: null,
    status: 'SUCCEEDED',
    createdOn: nowIso(),
    balanceLeft: wallet ? wallet.balance : 0,
  };

  if (!wallet || !isUsedBy(wallet, user.id)) {
    tx.status = 'FAILED';
    tx.failureReason = WALLET_NOT_OWNED_BY_USER_FAILURE_REASON;
  } else if (wallet.status !== 'ACTIVE') {
    tx.status = 'FAILED';
    tx.failureReason = INACTIVE_WALLET_FAILURE_REASON;
  } else if (wallet.balance < amount) {
    tx.status = 'FAILED';
    tx.failureReason = INSUFFICIENT_FUNDS_FAILURE_REASON;
  } else {
    wallet.balance = round(wallet.balance - amount);
    wallet.updatedOn = nowIso();
  }

  tx.balanceLeft = wallet ? wallet.balance : 0;
  recordTransaction(tx);
  return tx.status === 'SUCCEEDED' ? recordForOther(wallet, user, tx) : tx;
}

/** WalletService.decline: a payment that was turned down before it came to the wallet. */
export function decline(user, walletId, amount, purpose, reason) {
  const wallet = ownWallet(user, walletId);
  return recordTransaction({
    id: uuid(),
    ownerId: user.id,
    sender: wallet.id,
    receiver: SMART_WALLET_IDENTIFIER,
    amount,
    currency: wallet.currency,
    type: 'WITHDRAWAL',
    ...purpose,
    failureReason: reason,
    status: 'FAILED',
    createdOn: nowIso(),
    balanceLeft: wallet.balance,
  });
}

/** WalletService.credit: `user` can use the wallet and either puts the money there or gets it from somebody. */
export function credit(user, walletId, amount, purpose) {
  const wallet = state.wallets.find((w) => w.id === walletId);
  if (!wallet) {
    return null;
  }

  if (wallet.status !== 'ACTIVE') {
    return recordTransaction({
      id: uuid(),
      ownerId: user.id,
      sender: SMART_WALLET_IDENTIFIER,
      receiver: wallet.id,
      amount,
      currency: wallet.currency,
      type: 'DEPOSIT',
      ...purpose,
      failureReason: INACTIVE_WALLET_FAILURE_REASON,
      status: 'FAILED',
      createdOn: nowIso(),
      balanceLeft: wallet.balance,
    });
  }

  wallet.balance = round(wallet.balance + amount);
  wallet.updatedOn = nowIso();

  return recordForOther(wallet, user, recordTransaction({
    id: uuid(),
    ownerId: user.id,
    sender: SMART_WALLET_IDENTIFIER,
    receiver: wallet.id,
    amount,
    currency: wallet.currency,
    type: 'DEPOSIT',
    ...purpose,
    failureReason: null,
    status: 'SUCCEEDED',
    createdOn: nowIso(),
    balanceLeft: wallet.balance,
  }));
}

function round(n) {
  return Math.round(n * 100) / 100;
}

/** Whoever is deactivated could not get at the money. The sender is not told which of the two it is. */
export function canReceive(wallet, person = ownerOf(wallet)) {
  return wallet.status === 'ACTIVE' && person.active && isUsedBy(wallet, person.id);
}

/**
 * Where money in this currency arrives: in a wallet that has it as well if there is one, otherwise in the main one.
 * What is sent to somebody by name never arrives where another can take it.
 */
export function receivingWallet(recipient, currency) {
  const usable = ownWalletsOf(recipient.id).filter((wallet) => canReceive(wallet));
  return usable.find((wallet) => wallet.currency === currency) ?? usable[0];
}

/** Whether an amount can arrive at somebody, and is worth at least a cent there. */
export function canBeSent(recipient, amount, currency) {
  const into = receivingWallet(recipient, currency);
  return Boolean(into) && convert(amount, currency, into.currency) > 0;
}

/**
 * WalletService.transfer: a withdrawal from the sender paired with a deposit to
 * the recipient. It arrives in a wallet with the same currency if there is one,
 * and is converted for the main wallet otherwise. The deposit only runs if the
 * withdrawal succeeded. Returns the withdrawal, which is what the controller
 * redirects to.
 */
export function transfer(sender, walletId, recipientUsername, amount, note = null) {
  const recipient = accountNamed(recipientUsername);
  if (!recipient) {
    return { error: unknownPerson(recipientUsername) };
  }

  const wallet = ownWallet(sender, walletId);
  const recipientWallet = receivingWallet(recipient, wallet.currency);
  if (!recipientWallet) {
    return { error: recipient.closedOn ? closedAccount(recipient) : `${recipientUsername} cannot receive money at the moment.` };
  }
  if (recipient.id === sender.id) {
    return { error: "This is your own username. Enter somebody else's." };
  }

  const arriving = convert(amount, wallet.currency, recipientWallet.currency);
  if (arriving === 0) {
    return { field: 'amount', error: `This is too little to convert it for ${recipient.username}` };
  }

  return { transaction: send(sender, wallet, recipient, recipientWallet, amount, arriving, note) };
}

/**
 * WalletService.payInto: sends money of which a certain amount has to arrive. If
 * the wallets have different currencies, the sender pays what that takes. They may
 * share the wallet that it goes into with the receiver.
 */
export function payInto(receiver, into, arriving, sender, walletId, note) {
  const from = ownWallet(sender, walletId);
  if (from.id === into.id) {
    return { field: 'wallet', error: `The money goes into ${into.nickname}. Choose another wallet.` };
  }
  if (from.status !== 'ACTIVE') {
    return { field: 'wallet', error: `${from.nickname} is frozen. Unfreeze it first.` };
  }
  if (!canReceive(into, receiver)) {
    return { field: 'wallet', error: `${receiver.username} cannot receive money at the moment.` };
  }

  const needed = price(arriving, into.currency, from.currency);
  if (from.balance < needed) {
    return { field: 'wallet', error: `There is not that much in ${from.nickname}` };
  }

  return { transaction: send(sender, from, receiver, into, needed, arriving, note) };
}

/** Takes the amount out of one wallet and puts what arrives of it into the other. */
function send(sender, from, recipient, into, amount, arriving, note) {
  // Each side keeps what the other one was, if that has another currency.
  const conversion = (side, otherAmount) => (from.currency === into.currency ? null : {
    amount: otherAmount, currency: side.currency, rate: rateOf(from.currency, into.currency), fee: 0,
  });
  const description = `Transfer ${sender.username} <> ${recipient.username} (${amount.toFixed(2)} ${from.currency})`;
  const purpose = { description, category: 'TRANSFER', note };
  const withdrawalTx = charge(sender, from.id, amount,
    { ...purpose, counterparty: recipient.username, conversion: conversion(into, arriving) });

  if (withdrawalTx.status === 'SUCCEEDED') {
    credit(recipient, into.id, arriving,
      { ...purpose, counterparty: sender.username, conversion: conversion(from, amount) });
  }

  return withdrawalTx;
}

/** The plan a user has from now on. A yearly one is only paid again if its owner wants that. */
export function openPlan(user, type, period) {
  state.subscriptions.push({
    id: uuid(),
    ownerId: user.id,
    status: 'ACTIVE',
    period,
    type,
    price: SUBSCRIPTION_PRICES[type][period],
    renewalAllowed: period === 'MONTHLY',
    createdOn: nowIso(),
    expiryOn: `${periodAfter(period, dayOf(new Date()))}T00:00:00`,
    announcedFor: null,
  });
  persist();
}

/** WalletService.chargePrice: charges a wallet for something that has a price in euros. */
export function chargePrice(user, walletId, euros, purpose) {
  const currency = ownWallet(user, walletId)?.currency ?? 'EUR';
  const conversion = currency === 'EUR' || euros === 0
    ? null : { amount: euros, currency: 'EUR', rate: rateOf(currency, 'EUR'), fee: 0 };
  return charge(user, walletId, priceIn(euros, currency), { ...purpose, conversion });
}

/**
 * SubscriptionService.upgrade: charge the chosen wallet, then complete the
 * current subscription and open the new one. A failed charge changes nothing.
 */
export function upgrade(user, type, period, walletId) {
  const price = SUBSCRIPTION_PRICES[type]?.[period];
  if (price === undefined) {
    return { error: `Price for subscription type ${type} and period ${period} not found` };
  }

  const active = activeSubscriptionOf(user.id);
  if (price > 0 && active?.type === type && active.period === period) {
    return { error: `You already have the ${planOf(user.id).name} plan. Nothing was charged.` };
  }

  const chargeTx = chargePrice(user, walletId, price,
    { description: `Upgrade request for ${period} ${type}`, category: 'SUBSCRIPTION' });

  if (chargeTx.status === 'FAILED') {
    return { transaction: chargeTx };
  }

  if (active) {
    active.status = 'COMPLETED';
    active.expiryOn = nowIso();
  }
  openPlan(user, type, period);

  return { transaction: chargeTx };
}

/** SubscriptionService.switchToFree: ends the plan now, whatever is left of the time that was paid for. */
export function switchToFree(user) {
  const active = activeSubscriptionOf(user.id);
  active.status = 'COMPLETED';
  active.expiryOn = nowIso();
  openPlan(user, 'DEFAULT', 'MONTHLY');
}

/** WalletService.topUp */
export function topUp(user, walletId, amount) {
  const wallet = ownWallet(user, walletId);
  if (wallet.status !== 'ACTIVE') {
    return { error: `${wallet.nickname} is frozen. Unfreeze it before you add money.` };
  }
  credit(user, walletId, amount, { description: `Top-up ${amount.toFixed(2)} ${wallet.currency}`, category: 'TOP_UP' });
  return { wallet };
}

/** WalletUtils.isEligibleToUnlockNewWallet. The one for two people does not count. */
export function canOpenWallet(userId) {
  const plan = planOf(userId);
  return plan.type !== 'DEFAULT' && ownWalletsOf(userId).length < plan.walletLimit;
}

/** WalletService.create: one that is empty. */
export function createWallet(user, nickname, currency, fields = {}) {
  const now = nowIso();
  const wallet = {
    id: uuid(),
    ownerId: user.id,
    nickname,
    status: 'ACTIVE',
    balance: 0.00,
    currency,
    main: false,
    createdOn: now,
    updatedOn: now,
    ...fields,
  };
  state.wallets.push(wallet);
  persist();
  return wallet;
}

/** WalletService.open: another, empty wallet if the plan still allows one. */
export function openWallet(user, nickname, currency) {
  if (!canOpenWallet(user.id)) {
    const plan = planOf(user.id);
    return { error: `Your ${plan.name} plan includes ${walletLimitLabel(plan)}. Switch to a larger plan to open more.` };
  }
  return { wallet: createWallet(user, nickname, currency) };
}

function changeWallet(user, walletId, fields) {
  const wallet = ownWallet(user, walletId);
  Object.assign(wallet, fields, { updatedOn: nowIso() });
  persist();
  return wallet;
}

/** WalletService.rename */
export function renameWallet(user, walletId, nickname) {
  return changeWallet(user, walletId, { nickname });
}

/** WalletService.setFrozen */
export function setWalletFrozen(user, walletId, frozen) {
  return changeWallet(user, walletId, { status: frozen ? 'INACTIVE' : 'ACTIVE' });
}

/** WalletService.makeMain */
export function makeMainWallet(user, walletId) {
  ownWalletsOf(user.id).forEach((wallet) => { wallet.main = wallet.id === walletId; });
  persist();
  return ownWallet(user, walletId);
}

/** UserService.updateProfile. */
export function updateProfile(userId, fields) {
  const user = state.users.find((u) => u.id === userId);
  if (!user) {
    return;
  }
  Object.assign(user, fields);
  user.updatedOn = nowIso();
  persist();
}

/** Admin: UserService.getAll */
export function allUsers() {
  return state.users;
}

/** Everyone you could send money to - the demo has no user search. */
export function otherUsers(userId) {
  return state.users.filter((u) => u.id !== userId && u.active);
}

/** Admin: UserService.switchStatus */
export function switchUserStatus(userId) {
  const user = state.users.find((u) => u.id === userId);
  if (!user) {
    return;
  }
  user.active = !user.active;
  user.updatedOn = nowIso();
  persist();
}

/** Admin: UserService.switchRole */
export function switchUserRole(userId) {
  const user = state.users.find((u) => u.id === userId);
  if (!user) {
    return;
  }
  user.role = user.role === 'USER' ? 'ADMIN' : 'USER';
  user.updatedOn = nowIso();
  persist();
}
