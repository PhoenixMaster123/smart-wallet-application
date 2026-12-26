// How the pages write money, names and dates: app.web.view.ViewFormat in
// JavaScript, so an amount reads the same in the demo as in the application.

const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June',
  'July', 'August', 'September', 'October', 'November', 'December'];
const WEEKDAYS = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'];

const SYMBOLS = { EUR: '€', USD: '$', GBP: '£' };

/** The avatar tints in tokens.css. */
const TONES = 6;

export function money(amount, currency = 'EUR') {
  const rounded = Math.round(Math.abs(amount) * 100) / 100;
  // "€12.00", but "CHF 12.00": a code would run into the number.
  const symbol = SYMBOLS[currency] ?? `${currency}\u00a0`;
  const number = rounded.toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  return `${amount < 0 && rounded > 0 ? '-' : ''}${symbol}${number}`;
}

/** The amount up to the decimal point, for a balance set in two sizes. */
export function major(amount, currency) {
  return money(amount, currency).slice(0, -3);
}

/** The decimal point and what follows it. */
export function minor(amount, currency) {
  return money(amount, currency).slice(-3);
}

/** "1.0695", with five digits that count. */
export function rateNumber(rate) {
  return String(Number(rate.toPrecision(5)));
}

/** "1 EUR = 1.0695 USD" */
export function rateText(rate, from, to) {
  return `1 ${from} = ${rateNumber(rate)} ${to}`;
}

/** "+1.2%", with the sign, for something that goes up and down. */
export function change(percent) {
  return `${percent > 0 ? '+' : ''}${percent.toFixed(1)}%`;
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
  return words.charAt(0) + words.slice(1).toLowerCase();
}

/** @param moment a Date, or its text with or without a time */
export function date(moment) {
  // Without a time it would be midnight in London, which is the day before in New York
  const d = new Date(/^\d{4}-\d\d-\d\d$/.test(moment) ? `${moment}T00:00` : moment);
  return `${d.getDate()} ${MONTHS[d.getMonth()].slice(0, 3)} ${d.getFullYear()}`;
}

/** "24 Dec", where the year is clear. */
export function dayAndMonth(moment) {
  return date(moment).slice(0, -5);
}

/** "2026-12" reads as December 2026. */
export function monthAndYear(month) {
  const [year, number] = month.split('-');
  return `${MONTHS[number - 1]} ${year}`;
}

/** "1 to 26 December 2026", for two days of the same month. */
export function period(from, to) {
  const [first, last] = [from, to].map((day) => Number(day.slice(8)));
  return `${first === last ? '' : `${first} to `}${last} ${monthAndYear(to.slice(0, 7))}`;
}

export function time(iso) {
  const d = new Date(iso);
  return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
}

/** "today at 18:36", in the middle of a sentence. */
export function moment(iso, now = new Date()) {
  const yesterday = new Date(now);
  yesterday.setDate(yesterday.getDate() - 1);
  const recent = [now, yesterday].some((one) => one.toDateString() === new Date(iso).toDateString());
  return `${recent ? day(iso, now).toLowerCase() : date(iso)} at ${time(iso)}`;
}

export function dateTime(iso) {
  return `${date(iso)}, ${time(iso)}`;
}

export function month(moment) {
  return MONTHS[moment.getMonth()];
}

/** The heading over the movements of one day. */
export function day(iso, now = new Date()) {
  const d = new Date(iso);
  const yesterday = new Date(now);
  yesterday.setDate(yesterday.getDate() - 1);
  if (d.toDateString() === now.toDateString()) {
    return 'Today';
  }
  if (d.toDateString() === yesterday.toDateString()) {
    return 'Yesterday';
  }
  return d.getFullYear() === now.getFullYear()
    ? `${WEEKDAYS[d.getDay()]}, ${d.getDate()} ${MONTHS[d.getMonth()]}`
    : `${d.getDate()} ${MONTHS[d.getMonth()]} ${d.getFullYear()}`;
}
