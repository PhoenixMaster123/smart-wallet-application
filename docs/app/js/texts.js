// app.language of the application: what the pages say, in the language of whoever reads them.
//
// A text is known by its English words, so they stay where they are used. Some words mean two
// things that other languages tell apart. Then what is meant comes before a bar, which is not
// shown: 'person|Pay %s'. The words in the other languages are in texts/, see DemoUTest.

/** Language: what each of them calls itself, and how it writes amounts and short months. */
export const LANGUAGES = {
  en: { name: 'English', currencyLast: false, months: 'Jan Feb Mar Apr May Jun Jul Aug Sep Oct Nov Dec' },
  de: {
    name: 'Deutsch', currencyLast: true, months: 'Jan. Feb. März Apr. Mai Juni Juli Aug. Sept. Okt. Nov. Dez.',
  },
  bg: { name: 'Български', currencyLast: true, months: 'яну фев март апр май юни юли авг сеп окт ное дек' },
};

/** Where store.js puts the language that whoever is signed in has chosen in the profile. */
export const CHOSEN_KEY = 'smart-wallet-demo-language';

function kept(key) {
  try {
    return sessionStorage.getItem(key);
  } catch {
    return null; // The storage can be blocked. The language of the browser still works.
  }
}

/** ReaderLocale: the chosen one, or else the first one of the browser that is here. */
export function preferredLanguage() {
  return [kept(CHOSEN_KEY) ?? '', ...navigator.languages].map((one) => one.slice(0, 2))
    .find((code) => code in LANGUAGES) ?? 'en';
}

/** The other pages of a visit find the texts in the storage, so none of them has to wait for the network. */
async function load(code) {
  const address = `texts/${code}.json?v=2.33.0`;
  try {
    const texts = kept(address) ?? await (await fetch(address)).text();
    const translations = new Map(Object.entries(JSON.parse(texts)));
    sessionStorage.setItem(address, texts);
    return translations;
  } catch {
    return new Map(); // Offline: better in English than not at all.
  }
}

/** The one this page is written in. */
export const language = preferredLanguage();
document.documentElement.lang = language;

const translations = language === 'en' ? new Map() : await load(language);

/**
 * Texts.of
 *
 * @param values one for each %s or %d in the text. A percent sign is written twice if there are any
 */
export function t(text, ...values) {
  const words = translations.get(text) ?? text.slice(text.indexOf('|') + 1);
  let next = 0;
  return values.length === 0 ? words : words.replace(/%(?:(\d)\$)?[sd]|%%/g,
    (gap, place) => (gap === '%%' ? '%' : values[place ? place - 1 : next++]));
}

/** Texts.count: the first text for one, the second for any other number, which is the first of the values in it. */
export function count(number, one, several, ...values) {
  return t(number === 1 ? one : several, number, ...values);
}

/** A label in the middle of a sentence: "Groceries" is "groceries" there, but "Lebensmittel" in German. */
export function inSentence(label) {
  return t(label.toLowerCase());
}

/** RejectedException: what is wrong, for whoever is told now, and the reason for whoever reads it later. */
export function refusal(reason, ...values) {
  return { reason, error: t(reason, ...values) };
}

/** Texts.reason: why a payment has failed. Some reasons have a gap for who or what is on the other side. */
export function reasonOf({ failureReason, counterparty }) {
  return failureReason && t(failureReason, counterparty ?? '…');
}

/** Text.of: something that is written now and read later, by somebody whose language is known only then. */
export function said(text, ...values) {
  return { text, values };
}

/** Text.reason */
export function whyFailed({ failureReason, counterparty }) {
  return said(failureReason, counterparty ?? '…');
}

const ESCAPES = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };

export function escaped(value) {
  return String(value).replace(/[&<>"']/g, (character) => ESCAPES[character]);
}

/** What people read of a tag. */
const READ_ATTRIBUTES = /\b(aria-label|placeholder|title|alt|data-text)="([^"\0]+)"/g;

/** Line breaks are only there to keep the lines of the template short. */
function inOneLine(text) {
  return text.trim().replace(/\s+/g, ' ');
}

/** TextsDialect: translates what a template always says, between its tags and in them. \0 stands for a value. */
export function translateTemplate(markup) {
  return markup.replace(/<[^>]*>|[^<\0]+/g, (piece) => {
    if (piece.startsWith('<')) {
      return piece.replace(READ_ATTRIBUTES, (_, name, text) => `${name}="${escaped(t(inOneLine(text)))}"`);
    }
    const text = inOneLine(piece);
    return translations.has(text) ? piece.replace(piece.trim(), () => escaped(t(text))) : piece;
  });
}
