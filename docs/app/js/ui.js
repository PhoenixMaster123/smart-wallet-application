// The frame and the shared pieces of the pages: templates/fragments/layout.html
// and parts.html in JavaScript, with the same markup and the same class names.

import {
  countedFor, hidesAmounts, requireUser, planOf, refresh, switchAmounts, takeNotice, localIso, PLANS, CATEGORIES,
} from './store.js?v=2.33.0';
import { dayAndMonth, initials, money, noteText, shareText, tone, walletText } from './format.js?v=2.33.0';
import { escaped, language, reasonOf, t, translateTemplate } from './texts.js?v=2.33.0';
import { lastComingDay } from './dates.js?v=2.33.0';
import { CURRENCIES, currencyName } from './rates.js?v=2.33.0';
import { countUnread, tellNews } from './notifications.js?v=2.33.0';
import { FREQUENCIES, runDue } from './schedules.js?v=2.33.0';
import { runRenewals } from './plans.js?v=2.33.0';
import { runRecurring } from './recurring.js?v=2.33.0';
import { runSavings } from './savings.js?v=2.33.0';

const ICONS = 'images/icons.svg?v=2.33.0';

/* ------------------------------------------------------------------ markup */

/** Text that goes into the page as it is, because html`` made it. */
class Markup {
  constructor(text) {
    this.text = text;
  }

  toString() {
    return this.text;
  }
}

function fill(value) {
  if (value instanceof Markup) {
    return value.text;
  }
  if (Array.isArray(value)) {
    return value.map(fill).join('');
  }
  if (value === null || value === undefined || value === false) {
    return '';
  }
  return escaped(value);
}

/** The pieces of the templates that were filled already, in the language of the page. */
const translated = new WeakMap();

function piecesOf(strings) {
  if (language === 'en') {
    return strings;
  }
  if (!translated.has(strings)) {
    translated.set(strings, translateTemplate(strings.join('\0')).split('\0'));
  }
  return translated.get(strings);
}

/**
 * Markup from a template literal. What stands in it is translated, and everything filled in is
 * escaped, the way th:text does it, because names and descriptions are typed by visitors.
 */
export function html(strings, ...values) {
  return new Markup(piecesOf(strings).reduce((text, part, index) => text + fill(values[index - 1]) + part));
}

/* ------------------------------------------------------------------ pieces */

export function icon(name) {
  return html`<svg class="icon" aria-hidden="true"><use href="${ICONS}#${name}"></use></svg>`;
}

export function brandMark() {
  return html`<svg class="brand-mark" aria-hidden="true"><use href="${ICONS}#mark"></use></svg>`;
}

export function brand(href) {
  return html`<a class="brand" translate="no" href="${href}">${brandMark()}Smart Wallet</a>`;
}

/** Initials on a colour of their own, under the picture if there is one. */
export function avatar(name, picture) {
  // Only web addresses: the field takes whatever a visitor types into it.
  const link = /^https?:\/\//i.test(picture || '') ? picture : null;
  return html`<span class="avatar tone-${tone(name)}" aria-hidden="true"><span>${initials(name)}</span>${
    link && html`<img alt="" loading="lazy" referrerpolicy="no-referrer" src="${link}">`}</span>`;
}

export function iconAvatar(name) {
  return html`<span class="avatar" aria-hidden="true">${icon(name)}</span>`;
}

/** Whoever shares a wallet and takes something for themselves, or puts it there, sends it to nobody. */
function transferred({ madeBy, counterparty }, incoming) {
  if (madeBy && madeBy === counterparty) {
    return incoming ? t('Added') : t('Taken out');
  }
  return incoming ? t('Received') : t('Sent');
}

/** Movement.isByTheOther: whether to say who has made it. If it was the person in the title, that says it already. */
export function isByTheOther({ madeBy, person, title }) {
  return Boolean(madeBy) && !(person && title === madeBy);
}

/**
 * Movement.getWording: "Sent", "Sent by boris99", or why it failed. Whoever shares a wallet cannot have sent
 * what arrives there from somebody else, but may have asked for it.
 */
export function wordingOf(row, what = row.action) {
  if (!isByTheOther(row)) {
    return row.failed ? row.failureReason : what;
  }
  if (row.failed) {
    return t('%s, tried by %s', row.failureReason, row.madeBy);
  }
  return t(row.person && row.incoming ? '%s, requested by %s' : '%s by %s', what, row.madeBy);
}

/** Movement.getMeans: the same with the card it was paid with, if there was one. */
export function meansOf(row) {
  return wordingOf(row, row.card ?? row.action);
}

/** Movement.getHeading: what it is called on a page of its own. */
export function headingOf({ person, title, madeBy, action, failed, incoming }) {
  if (!person) {
    return title;
  }
  if (title === madeBy) {
    return t('%s by %s', action, title);
  }
  if (failed) {
    return t(incoming ? 'Transfer from %s' : 'Transfer to %s', title);
  }
  return t(incoming ? 'Received from %s' : 'Sent to %s', title);
}

/** DtoMapper.toMovement: a transaction as one row of a feed. */
export function movementOf(transaction) {
  const incoming = transaction.type === 'DEPOSIT';
  const failed = transaction.status === 'FAILED';
  const kind = CATEGORIES[transaction.category];
  const category = CATEGORIES[countedFor(transaction)];
  const row = {
    ...transaction,
    // The user's own wallet that the money left or arrived in.
    walletId: incoming ? transaction.receiver : transaction.sender,
    incoming,
    failed,
    failureReason: failed ? reasonOf(transaction) : null,
    person: false,
    icon: category.icon,
    // "Bills", if somebody has put it there and the action does not say so.
    tag: failed || category === kind ? null : t(category.label),
    card: transaction.card ? `${transaction.card.name} •• ${transaction.card.lastFour}` : null,
    conversion: transaction.conversion ?? null,
    // The currencies that were given and taken in a conversion.
    paidIn: incoming ? transaction.conversion?.currency : transaction.currency,
    arrivedIn: incoming ? transaction.currency : transaction.conversion?.currency,
  };

  switch (kind) {
    case CATEGORIES.TRANSFER:
      return {
        ...row,
        title: transaction.counterparty,
        action: transferred(transaction, incoming),
        person: true,
        // Nothing arrives anywhere if the payment failed.
        conversion: row.failed ? null : row.conversion,
        otherSide: t(incoming ? '%s sent' : '%s got', transaction.counterparty),
      };
    case CATEGORIES.SUBSCRIPTION: {
      const plan = PLANS.find(({ type }) => transaction.description.endsWith(` ${type}`));
      return { ...row, title: t('%s plan', plan.name), action: t(kind.wording), otherSide: t('Plan price') };
    }
    case CATEGORIES.TOP_UP:
      return { ...row, title: t(kind.wording), action: t('Top-up') };
    case CATEGORIES.EXCHANGE:
    case CATEGORIES.OWN_WALLETS:
    case CATEGORIES.POCKET:
    case CATEGORIES.ROUND_UP:
      return {
        ...row,
        title: t(incoming ? 'wallet|From %s' : 'wallet|To %s', transaction.counterparty),
        action: t(kind.wording),
        otherSide: incoming ? t('You exchanged') : t('You got'),
      };
    default:
      if (kind.shop) {
        return { ...row, title: transaction.counterparty, action: t(category.label), tag: null };
      }
      return { ...row, title: transaction.description, action: incoming ? t('Received') : t('Paid') };
  }
}

/** An amount with its sign. Money in is green; money out stays neutral, because spending is normal. */
export function amount(row) {
  return html`<strong class="num${row.incoming && !row.failed && ' gain'}">${row.incoming ? '+' : '-'}${money(row.amount, row.currency)}</strong>`;
}

/** One row of a feed. `when` is what the page wants to say about the time. */
export function movement(row, when, address = `transaction.html?id=${encodeURIComponent(row.id)}`) {
  return html`
    <a class="row${row.failed && ' row-failed'}" href="${address}">
      ${row.person ? avatar(row.title) : iconAvatar(row.icon)}
      <span class="row-text"><strong>${row.title}</strong><span${isByTheOther(row) && html` class="row-by"`}>${wordingOf(row)}${row.tag && `, ${row.tag}`}, ${when}${noteText(row.note)}</span></span>
      <span class="row-end">
        ${amount(row)}
        ${row.failed && html`<span>Failed</span>`}
      </span>
    </a>`;
}

/** The mark of the app as a chart: a capsule per week, all on one scale. */
export function capsules(summary, detailed) {
  const title = t('Money in and out per week, the last %s weeks', summary.weeks.length);
  return html`
    <div class="capsules${detailed && ' capsules-labelled'}" style="--axis: ${summary.axis}" role="${detailed ? 'group' : 'img'}" aria-label="${title}">
      ${summary.weeks.map((week) => html`
        <div class="capsule" style="--in: ${week.moneyIn / summary.range}; --out: ${week.moneyOut / summary.range}"
             ${detailed && html`tabindex="0" role="img" aria-label="${t('Week of %s: %s in, %s out', dayAndMonth(week.start), money(week.moneyIn), money(week.moneyOut))}"`}>
          ${week.moneyIn > 0 && html`<span class="capsule-in"></span>`}${week.moneyOut > 0 && html`<span class="capsule-out"></span>`}
          ${week.moneyIn === 0 && week.moneyOut === 0 && html`<span class="capsule-none"></span>`}
          ${detailed && html`<span class="capsule-label">${dayAndMonth(week.start)}</span>`}
          <span class="capsule-tip" aria-hidden="true"><span>${t('Week of %s', dayAndMonth(week.start))}</span><span>${t('money|In %s', money(week.moneyIn))}</span><span>${t('money|Out %s', money(week.moneyOut))}</span></span>
        </div>`)}
    </div>`;
}

export const key = html`<p class="key"><span><i></i>Money in</span><span><i></i>Money out</span></p>`;

/** The chart with a heading, an optional explanation and the numbers as a table. */
export function weeks(summary, explanation) {
  return html`
    <section class="panel">
      <div class="panel-head"><h2>${t('Last %s weeks', summary.weeks.length)}</h2>${key}</div>
      ${capsules(summary, true)}
      ${explanation && html`<p class="hint after">${explanation}</p>`}
      <details class="more">
        <summary>Show as a table</summary>
        <div class="table-wrap">
          <table class="table">
            <thead><tr><th scope="col">Week of</th><th scope="col" class="num">Money in</th><th scope="col" class="num">Money out</th></tr></thead>
            <tbody>${summary.weeks.map((week) => html`<tr><td>${dayAndMonth(week.start)}</td><td class="num">${money(week.moneyIn)}</td><td class="num">${money(week.moneyOut)}</td></tr>`)}</tbody>
          </table>
        </div>
      </details>
    </section>`;
}

/** The category that analytics and reports call by this name. */
function categoryNamed(label) {
  return Object.keys(CATEGORIES).find((name) => CATEGORIES[name].label === label);
}

/** Amounts by name, largest first. `linkTo` gives the address of what a category is made of. */
export function ranked(entries, people, linkTo) {
  return html`
    <ul class="ranked">
      ${entries.map((entry) => html`
        <li>
          ${people ? avatar(entry.name) : iconAvatar(CATEGORIES[categoryNamed(entry.name)].icon)}
          ${linkTo
            ? html`<a class="ranked-name" href="${linkTo(categoryNamed(entry.name))}">${t(entry.name)}</a>`
            : html`<span class="ranked-name">${people ? entry.name : t(entry.name)}</span>`}
          <span class="num">${money(entry.amount)}</span>
          <span class="bar" aria-hidden="true"><span style="width: ${entry.share * 100}%"></span></span>
          <span class="ranked-share">${shareText(entry.share)}</span>
        </li>`)}
    </ul>`;
}

/** How many there are of each kind. */
export function counted(entries) {
  return html`
    <ul class="ranked ranked-plain">
      ${entries.map(({ name, count, share }) => html`
        <li>
          <span class="ranked-name">${name}</span>
          <span class="num">${count}</span>
          <span class="bar" aria-hidden="true">${count > 0 && html`<span style="width: ${share * 100}%"></span>`}</span>
          <span class="ranked-share">${shareText(share)}</span>
        </li>`)}
    </ul>`;
}

export function empty(name, title, text, action) {
  return html`<div class="empty">${icon(name)}<h2>${title}</h2><p>${text}</p>${action}</div>`;
}

/**
 * The options of a wallet field. A frozen wallet is listed but cannot be chosen.
 * `textOf` can say more about each of them, `priceOf` what somebody asks for in
 * its currency.
 */
export function walletOptions(wallets, wanted, textOf = walletText, priceOf = () => null) {
  const usable = wallets.filter((wallet) => wallet.status === 'ACTIVE');
  const chosen = usable.find((wallet) => wallet.id === wanted) ?? usable[0];
  return wallets.map((wallet) => html`
    <option value="${wallet.id}" ${wallet.status !== 'ACTIVE' && 'disabled'} ${wallet === chosen && 'selected'} ${
      priceOf(wallet) && html`data-price="${priceOf(wallet)}"`}>${textOf(wallet)}</option>`);
}

/** Wallets and pockets are two views of a person's money. */
export function walletTabs(current) {
  return html`
    <nav class="segments" aria-label="Wallets and pockets">
      <a href="wallets.html" ${current === 'wallets' && html`aria-current="page"`}>Wallets</a>
      <a href="pockets.html" ${current === 'pockets' && html`aria-current="page"`}>Pockets</a>
    </nav>`;
}

/** Sending money and asking for it. `waiting` counts the requests that wait for this person. */
export function paymentTabs(current, waiting) {
  return html`
    <nav class="segments" aria-label="Payments">
      <a href="transfers.html" ${current === 'send' && html`aria-current="page"`}>Send</a>
      <a href="requests.html" ${current === 'requests' && html`aria-current="page"`}>Requests${waiting > 0 && html` <span class="count">${waiting}</span>`}</a>
      <a href="scheduled.html" ${current === 'scheduled' && html`aria-current="page"`}>Scheduled</a>
      <a href="groups.html" ${current === 'groups' && html`aria-current="page"`}>Groups</a>
    </nav>`;
}

/** Where the money went, and where it was meant to stop. */
export function analyticsTabs(current) {
  return html`
    <nav class="segments" aria-label="Spending and budgets">
      <a href="analytics.html" ${current === 'spending' && html`aria-current="page"`}>Spending</a>
      <a href="budgets.html" ${current === 'budgets' && html`aria-current="page"`}>Budgets</a>
    </nav>`;
}

/** The bar of a budget. A colour of its own says that it gets close, next to the words for it. */
export function budgetBar({ state, spent, percent }) {
  const kind = { FINE: '', EXCEEDED: ' bar-loss' }[state] ?? ' bar-warn';
  return html`<span class="bar${kind}" aria-hidden="true">${spent > 0 && html`<span style="width: ${Math.min(percent, 100)}%"></span>`}</span>`;
}

/* ------------------------------------------------------------------- frame */

// An app that is installed has a name and shortcuts in the language in which it was installed
if (language !== 'en') {
  document.querySelector('link[rel="manifest"]').href = `manifest-${language}.webmanifest`;
}

const PAGES = [
  ['home', 'house', t('Home')],
  ['wallets', 'wallet', t('Wallets')],
  ['cards', 'credit-card', t('Cards')],
  ['transfers', 'send', t('Payments')],
  ['exchange', 'repeat', t('Exchange')],
  ['transactions', 'history', t('Activity')],
  ['analytics', 'chart-no-axes-column', t('Analytics')],
];
// There is room for five on a phone. The others are in the menu there.
const IN_TABS = ['home', 'wallets', 'transfers', 'cards', 'transactions'];
const ADMIN_PAGES = [
  ['users', 'users', t('Users')],
  ['reports', 'chart-pie', t('Reports')],
];

function links(pages, active) {
  return pages.map(([page, symbol, text]) => html`
    <a href="${page}.html" ${page === active && html`aria-current="page"`}>${icon(symbol)}<span>${text}</span></a>`);
}

/** What the menu holds on a phone, because the sidebar is not there. */
function menuLinks(pages) {
  return pages.map(([page, symbol, text]) => html`<a href="${page}.html">${icon(symbol)}${text}</a>`);
}

export function fullName(user) {
  return [user.firstName, user.lastName].filter(Boolean).join(' ') || user.username;
}

function frame(title, active, user, content) {
  const name = fullName(user);
  const admin = user.role === 'ADMIN';
  const notice = takeNotice();
  const unread = countUnread(user);
  const amounts = amountsSwitch();

  return html`
    <a class="skip" href="#main">Skip to content</a>
    <div class="side">
      ${brand('home.html')}
      <nav class="nav" aria-label="${t('menu|Main')}">${links(PAGES, active)}</nav>
      ${admin && html`<nav class="nav nav-end" aria-label="Administration">${links(ADMIN_PAGES, active)}</nav>`}
    </div>
    <header class="top">
      <h1>${title}</h1>
      ${title !== t('Activity') && html`
        <form class="search" role="search" method="get" action="transactions.html">
          ${icon('search')}
          <input class="input" type="search" name="q" autocomplete="off" aria-label="Search your activity" placeholder="Search your activity">
        </form>`}
      <a class="icon-button" href="notifications.html" aria-label="${unread > 0 ? t('Notifications, %s unread', unread) : t('Notifications')}" ${active === 'notifications' && html`aria-current="page"`}>${icon('bell')}${
        unread > 0 && html`<span class="count" aria-hidden="true">${unread > 99 ? '99+' : unread}</span>`}</a>
      <details class="menu">
        <summary aria-label="Your account">${avatar(name, user.profilePicture)}</summary>
        <div class="menu-panel">
          <p class="menu-who"><strong>${name}</strong><span class="muted small">${t('%s, %s plan', user.username, planOf(user.id).name)}</span></p>
          <hr>
          <div class="menu-phone">${menuLinks(PAGES.filter(([page]) => !IN_TABS.includes(page)))}<hr></div>
          <a href="profile.html">${icon('user')}Profile</a>
          <a href="security.html">${icon('shield-check')}Security</a>
          <a href="subscriptions.html">${icon('crown')}Plans</a>
          <button type="button" data-theme-toggle>${icon('moon')}<span>Use dark theme</span><span hidden>Use light theme</span></button>
          <button type="button" data-amounts>${icon(amounts.symbol)}<span>${amounts.label}</span></button>
          <button type="button" data-install hidden>${icon('download')}Install app</button>
          ${admin && html`<div class="menu-phone"><hr>${menuLinks(ADMIN_PAGES)}</div>`}
          <hr>
          <a href="index.html?logout=true">${icon('log-out')}Log out</a>
        </div>
      </details>
    </header>
    <main class="main" id="main">${notice && html`<p class="notice" role="status">${icon('circle-check')}<span>${notice}</span></p>`}${content}</main>
    <footer class="foot">© 2026 Smart Wallet</footer>
    <nav class="tabs" aria-label="${t('menu|Main')}">${links(IN_TABS.map((name) => PAGES.find(([page]) => page === name)), active)}</nav>`;
}

/**
 * Draws a signed-in page: the frame, and in it what `content` returns for the
 * user. Sends visitors who may not see it somewhere else, like the application.
 *
 * The script that calls this stands in the head with blocking="render", so a
 * page is shown together with its content and not empty before that.
 */
export function page(title, active, content, { adminOnly = false } = {}) {
  const user = requireUser();
  if (!user) {
    return;
  }
  if (adminOnly && user.role !== 'ADMIN') {
    window.location.replace('home.html');
    return;
  }
  runDue();
  runRenewals();
  runRecurring();
  runSavings();
  tellNews();
  document.title = `${title} - Smart Wallet`;
  document.body.className = 'app';
  document.body.insertAdjacentHTML('afterbegin', frame(title, active, user, content(user)));
}

/** Draws a page for somebody who is not signed in. What stands beside it is always the same. */
export function signPage(title, content) {
  document.title = `${title} - Smart Wallet`;
  document.querySelector('.sign-box').innerHTML = html`<h1>${title}</h1>${content}`;
}

// The back button can restore a page from memory, drawn before the visitor's
// last transfer. Draw it again from what is stored now.
window.addEventListener('pageshow', (event) => {
  if (event.persisted) {
    refresh();
  }
});

/** What the button that hides all amounts does next. */
export function amountsSwitch() {
  return hidesAmounts() ? { symbol: 'eye', label: t('Show amounts') } : { symbol: 'eye-off', label: t('Hide amounts') };
}

document.addEventListener('click', (event) => {
  if (event.target.closest('[data-amounts]')) {
    switchAmounts();
  }
});

/* ------------------------------------------------------------------- forms */

/** fragments/forms.html: a dialog, and the fields that go into one. */
export function dialog(id, title, content) {
  return html`
    <dialog class="dialog" id="${id}" aria-labelledby="${id}-title">
      <div class="dialog-head">
        <h2 id="${id}-title">${title}</h2>
        <button class="icon-button" type="button" data-close aria-label="Close">${icon('x')}</button>
      </div>
      ${content}
    </dialog>`;
}

export function amountField(id, name, label) {
  return html`
    <div class="field">
      <label for="${id}-${name}">${label}</label>
      <input class="input input-amount" type="text" inputmode="decimal" autocomplete="off" placeholder="0.00" autofocus id="${id}-${name}" name="${name}">
    </div>`;
}

/** An amount that is only one of several things in a dialog. */
export function smallAmountField(id, name, label, initial) {
  return html`
    <div class="field">
      <label for="${id}-${name}">${label}</label>
      <input class="input num" type="text" inputmode="decimal" autocomplete="off" placeholder="0.00" id="${id}-${name}" name="${name}" value="${initial}">
    </div>`;
}

/** A day from tomorrow on, but none that is only a typing mistake. */
export function dateField(id, name, label, initial) {
  const tomorrow = new Date();
  tomorrow.setDate(tomorrow.getDate() + 1);
  return html`
    <div class="field">
      <label for="${id}-${name}">${label}</label>
      <input class="input" type="date" min="${localIso(tomorrow).slice(0, 10)}" max="${lastComingDay()}" id="${id}-${name}" name="${name}" value="${initial}">
    </div>`;
}

export function frequencyField(id, frequencies, initial) {
  return html`
    <div class="field">
      <label for="${id}-frequency">How often</label>
      <select class="input" id="${id}-frequency" name="frequency">${frequencies.map((value) => html`<option value="${value}"${value === initial && ' selected'}>${t(FREQUENCIES[value])}</option>`)}</select>
    </div>`;
}

export function textField(id, name, label, initial, placeholder, limit) {
  return html`
    <div class="field">
      <label for="${id}-${name}">${label}</label>
      <input class="input" type="text" autocomplete="off" autofocus placeholder="${placeholder}" maxlength="${limit}" id="${id}-${name}" name="${name}" value="${initial}">
    </div>`;
}

/** `first`: whether to type into it as soon as its dialog opens. */
export function passwordField(id, name, label, autocomplete, { hint = null, first = false } = {}) {
  return html`
    <div class="field">
      <label for="${id}-${name}">${label}</label>
      <div class="secret">
        <input class="input" type="password" ${first && 'autofocus'} autocomplete="${autocomplete}" id="${id}-${name}" name="${name}">
        <button class="icon-button" type="button" aria-label="Show password" aria-pressed="false" data-reveal>${icon('eye')}</button>
      </div>
      ${hint && html`<p class="hint">${hint}</p>`}
    </div>`;
}

/** A dialog that asks for the password before it goes on. */
export function confirmDialog(id, title, explanation, action, { hint = null, danger = false } = {}) {
  return dialog(id, title, html`
    <p class="muted">${explanation}</p>
    <form class="form after" data-do="${id}" novalidate>
      ${passwordField(id, 'password', t('Your password'), 'current-password', { hint, first: true })}
      <button class="button button-wide${danger && ' button-danger'}" type="submit">${action}</button>
    </form>`);
}

/** People to choose from. `attribute` says what a tap on one of them does. */
export function people(names, attribute) {
  return names.length > 0 && html`
    <div class="people" role="group" aria-label="People you exchanged money with lately">
      ${names.map((name) => html`<button class="person" type="button" ${attribute} value="${name}">${avatar(name)}<span>${name}</span></button>`)}
    </div>`;
}

/** Somebody by their username, with a few people to choose from. */
export function personField(id, name, label, suggestions, hint) {
  return html`
    <div class="field">
      <label for="${id}-${name}">${label}</label>
      <input class="input" type="text" autocomplete="off" autocapitalize="none" spellcheck="false" placeholder="Username" id="${id}-${name}" name="${name}">
      ${people(suggestions, html`data-fill="${id}-${name}"`)}
      ${hint}
    </div>`;
}

/** Which currency something new has. */
export function currencyField(id, label, initial) {
  return html`
    <div class="field">
      <label for="${id}-currency">${label}</label>
      <select class="input" id="${id}-currency" name="currency">${CURRENCIES.map((currency) => html`
        <option value="${currency}" ${currency === initial && 'selected'}>${currencyName(currency)}</option>`)}</select>
    </div>`;
}

/** The demo has no search for people, so it says who there is. */
export function accountsHint(others) {
  return html`<p class="hint">${t('Accounts in this demo: %s', others.map(({ username }) => username).join(', '))}</p>`;
}

/** AmountEditor and @Amount: what is wrong with an amount, or null. */
export function amountProblem(text) {
  if (text === '') {
    return t('Enter an amount');
  }
  if (!/^-?(\d+([.,]\d*)?|[.,]\d+)$/.test(text)) {
    return t('Enter an amount like 12.50');
  }
  if (toAmount(text) <= 0) {
    return t('Enter an amount above zero');
  }
  return /^\d{0,9}([.,]\d{0,2})?$/.test(text) ? null : t('Enter an amount like 12.50, with at most two decimals');
}

export function toAmount(text) {
  return Number(text.replace(',', '.'));
}

/** WalletRequest: what is wrong with the name of a wallet, or null. */
export function nameProblem(text, missing, limit = 30) {
  if (text === '') {
    return missing;
  }
  return text.length > limit ? t('Use at most %d characters', limit) : null;
}

/** What went wrong with a button that has no field to say it at, at the top of the page. */
export function problemWith(text) {
  document.querySelectorAll('.notice').forEach((notice) => notice.remove());
  document.querySelector('dialog[open]')?.close();
  document.getElementById('main').insertAdjacentHTML('afterbegin',
    html`<p class="notice notice-loss" role="alert">${icon('circle-alert')}<span>${text}</span></p>`);
}

/** Puts a message under a field, as the templates do with #fields.errors. */
export function showErrors(form, errors) {
  form.querySelectorAll('.error').forEach((message) => message.remove());
  form.querySelectorAll('[aria-invalid]').forEach((input) => input.removeAttribute('aria-invalid'));

  Object.entries(errors).forEach(([name, message], index) => {
    const field = form.elements[name];
    // Several boxes to tick are one field together
    const input = field instanceof RadioNodeList ? field[0] : field;
    const id = `${input.id}-error`;
    input.setAttribute('aria-invalid', 'true');
    input.setAttribute('aria-describedby', id);
    input.closest('.field').insertAdjacentHTML('beforeend', html`<p class="error" id="${id}">${message}</p>`);
    if (index === 0) {
      input.focus();
    }
  });
}

/**
 * Handles the forms of a page by their data-do name. A handler gets the values
 * and either moves on to another page or returns { field: message }, at once or
 * as a promise. It also gets the form and the button that was pressed.
 */
export function onSubmit(handlers) {
  document.addEventListener('submit', (event) => {
    const form = event.target;
    const handler = handlers[form.dataset.do];
    if (!handler) {
      return;
    }
    event.preventDefault();
    // A space at the end of a password is a part of it
    const values = Object.fromEntries([...new FormData(form)].map(([name, value]) =>
      [name, form.elements[name].type === 'password' ? value : value.trim()]));
    Promise.resolve(handler(values, form, event.submitter)).then((errors) => {
      if (errors) {
        // Like the application, which does not send passwords back
        form.querySelectorAll('input[type=password]').forEach((input) => { input.value = ''; });
      }
      showErrors(form, errors ?? {});
    });
  });
}

export function open(path) {
  window.location.href = path;
}
