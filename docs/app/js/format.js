// How the pages write money, names and dates: app.web.view.ViewFormat in
// JavaScript, so an amount reads the same in the demo as in the application.

import { hidesAmounts } from './store.js?v=2.33.1';
import { shorten } from './rates.js?v=2.33.1';
import { LANGUAGES, language, t } from './texts.js?v=2.33.1';

const { currencyLast, months } = LANGUAGES[language];

const SYMBOLS = { EUR: '€', USD: '$', GBP: '£' };

const HIDDEN = '••••';

/** The decimal point of an amount and what follows it, which can be the currency as well. */
const DECIMALS = /[.,]\d\d\D*$/;

/** "." or "," */
const [, decimalPoint] = numeral(0, 1);

/** The avatar tints in tokens.css. */
const TONES = 6;

/** "1,234.50", or "1.234,50" in German. */
function numeral(number, decimals) {
  return number.toLocaleString(language, { minimumFractionDigits: decimals, maximumFractionDigits: decimals });
}

function withCurrency(number, currency) {
  const symbol = SYMBOLS[currency];
  if (currencyLast) {
    return `${number}\u00a0${symbol ?? currency}`;
  }
  // "€12.00", but "CHF 12.00": a code would run into the number.
  return symbol ? `${symbol}${number}` : `${currency}\u00a0${number}`;
}

function amountOf(amount, currency, hidden) {
  const rounded = Math.round(Math.abs(amount) * 100) / 100;
  return `${amount < 0 && rounded > 0 ? '-' : ''}${withCurrency(hidden ? HIDDEN : numeral(rounded, 2), currency)}`;
}

/** Somebody's own money. It is hidden while they want that. */
export function money(amount, currency = 'EUR') {
  return amountOf(amount, currency, hidesAmounts());
}

/** What everybody may see, like a price, or what somebody has just typed and is about to confirm. */
export function exact(amount, currency = 'EUR') {
  return amountOf(amount, currency, false);
}

/** "1234.50", the way somebody types it into a field, if there is an amount. There it can always be read. */
export function asTyped(amount) {
  return amount?.toFixed(2).replace('.', decimalPoint);
}

/** The amount up to the decimal point, for a balance set in two sizes. */
export function major(amount, currency) {
  return money(amount, currency).replace(DECIMALS, '');
}

/** The decimal point and what follows it. */
export function minor(amount, currency) {
  return money(amount, currency).match(DECIMALS)?.[0] ?? '';
}

/** "€50" for a round amount on a button. */
export function whole(amount, currency) {
  return withCurrency(numeral(amount, 0), currency);
}

/** "1.0695", with five digits that count. */
export function rateNumber(rate) {
  return exactRateNumber(shorten(rate));
}

/** With every digit that somebody has typed. */
export function exactRateNumber(rate) {
  return rate.toLocaleString(language, { maximumFractionDigits: 20 });
}

/** "1 EUR = 1.0695 USD" */
export function rateText(rate, from, to) {
  return `1 ${from} = ${rateNumber(rate)} ${to}`;
}

export function exactRateText(rate, from, to) {
  return `1 ${from} = ${exactRateNumber(rate)} ${to}`;
}

/** "0.5%", with as many decimals as the number has. */
export function percentage(percent) {
  return t('%s%%', exactRateNumber(percent));
}

/** "34%" for 0.342 */
export function shareText(share) {
  return percentage(Math.round(share * 100));
}

/** "+1.2%", with the sign, for something that goes up and down. */
export function change(percent) {
  return `${percent > 0 ? '+' : ''}${t('%s%%', numeral(percent, 1))}`;
}

/** What a notification says. It was written without knowing who would read it in which language. */
export function told(text) {
  return typeof text === 'object' ? t(text.text, ...text.values.map(valueOf)) : text;
}

function valueOf(value) {
  if (value.currency) {
    return money(value.amount, value.currency);
  }
  if (value.day) {
    return date(value.day);
  }
  return value.rate ? exactRateNumber(value.rate) : told(value);
}

/** "Vault Zero, €36.03", the way a list of wallets has it. */
export function walletText({ nickname, balance, currency, status }) {
  return t(status === 'ACTIVE' ? '%s, %s' : '%s, %s (frozen)', nickname, money(balance, currency));
}

/** What somebody wrote to go with something, after a space. Nothing if they did not. */
export function noteText(note) {
  return note ? ` ${t('“%s”', note)}` : '';
}

/** "bread, butter and jam" */
export function list(things) {
  return things.length < 2 ? things.join('') : t('%s and %s', things.slice(0, -1).join(', '), things.at(-1));
}

/** First and last name give one letter each, a single name its first two. */
export function initials(name) {
  const words = (name || '').trim().split(/\s+/).filter(Boolean);
  if (words.length === 0) {
    return '?';
  }
  const letters = words.length > 1
    ? [...words[0]][0] + [...words[words.length - 1]][0]
    : [...words[0]].slice(0, 2).join('');
  return letters.toUpperCase();
}

/** One of the avatar tints, 1 to 6. The same name always gets the same one. */
export function tone(name) {
  let hash = 0;
  for (let i = 0; i < (name || '').length; i += 1) {
    hash = (Math.imul(31, hash) + name.charCodeAt(i)) | 0;
  }
  return ((Math.imul(hash, 1855) >>> 8) % TONES) + 1;
}

/** BULGARIA reads as Bulgaria. */
export function label(value) {
  const words = (value || '').replaceAll('_', ' ');
  return t(words.charAt(0) + words.slice(1).toLowerCase());
}

/** What stands for the signs in the pattern of a date. Browsers shorten months in another way than Java. */
const SIGNS = {
  EEEE: (day) => day.toLocaleDateString(language, { weekday: 'long' }),
  MMMM: (day) => day.toLocaleDateString(language, { month: 'long' }),
  MMM: (day) => months.split(' ')[day.getMonth()],
  yyyy: (day) => day.getFullYear(),
  HH: (day) => String(day.getHours()).padStart(2, '0'),
  mm: (day) => String(day.getMinutes()).padStart(2, '0'),
  d: (day) => day.getDate(),
};

function asDate(moment) {
  // Without a time it would be midnight in London, which is the day before in New York
  return new Date(/^\d{4}-\d\d-\d\d$/.test(moment) ? `${moment}T00:00` : moment);
}

/** The patterns are texts like all others, because each language has an order of its own. */
function written(moment, pattern) {
  const day = asDate(moment);
  return t(pattern).replace(/'([^']*)'|EEEE|MMMM?|yyyy|HH|mm|d/g, (sign, words) => words ?? SIGNS[sign](day));
}

function capitalised(words) {
  return words.charAt(0).toUpperCase() + words.slice(1);
}

/** @param moment a Date, or its text with or without a time */
export function date(moment) {
  return written(moment, 'd MMM yyyy');
}

/** "24 Dec", where the year is clear. */
export function dayAndMonth(moment) {
  return written(moment, 'd MMM');
}

/** "24 Dec", or "24 Dec 2025" if that is not this year. */
export function shortDate(moment, now = new Date()) {
  return asDate(moment).getFullYear() === now.getFullYear() ? dayAndMonth(moment) : date(moment);
}

/** "2026-12" reads as December 2026. */
export function monthAndYear(month) {
  return written(`${month}-01`, 'MMMM yyyy');
}

/** "1 to 26 December 2026", for two days of the same month. */
export function period(from, to) {
  const last = written(to, 'd MMMM yyyy');
  return from === to ? last : t('%d to %s', Number(from.slice(8)), last);
}

export function time(iso) {
  return written(iso, 'HH:mm');
}

function dayBefore(now) {
  const yesterday = new Date(now);
  yesterday.setDate(yesterday.getDate() - 1);
  return yesterday;
}

/** "today at 18:36", in the middle of a sentence. */
export function moment(iso, now = new Date()) {
  const day = new Date(iso).toDateString();
  if (day === now.toDateString()) {
    return t('today at %s', time(iso));
  }
  return day === dayBefore(now).toDateString()
    ? t('yesterday at %s', time(iso)) : t('%s at %s', date(iso), time(iso));
}

export function dateTime(iso) {
  return `${date(iso)}, ${time(iso)}`;
}

/** "December", for a heading. */
export function month(moment) {
  return capitalised(moment.toLocaleDateString(language, { month: 'long' }));
}

/** The heading over the movements of one day. */
export function day(iso, now = new Date()) {
  const d = new Date(iso);
  if (d.toDateString() === now.toDateString()) {
    return t('Today');
  }
  if (d.toDateString() === dayBefore(now).toDateString()) {
    return t('Yesterday');
  }
  return capitalised(written(d, d.getFullYear() === now.getFullYear() ? 'EEEE, d MMMM' : 'd MMMM yyyy'));
}
