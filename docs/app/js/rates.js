// ExchangeRates of the application in JavaScript. Amounts are converted as whole
// cents and with whole numbers as rates, so no part of a cent gets lost on the way.

import { language } from './texts.js?v=2.33.0';

/** The day the rates are from. */
export const RATES_DATE = '2026-12-24T00:00:00';

/** What 100,000 euros buy: exchange.rates in application.properties. */
const RATES = {
  EUR: 100000n, USD: 106950n, GBP: 83718n, CHF: 92490n, PLN: 442430n, SEK: 1123800n, RON: 534890n,
};

const NAMES = new Intl.DisplayNames(language, { type: 'currency' });

export const CURRENCIES = Object.keys(RATES);

/** "US Dollar (USD)", as the browser calls it in this language. */
export function currencyName(currency) {
  const name = NAMES.of(currency);
  return `${name.charAt(0).toUpperCase()}${name.slice(1)} (${currency})`;
}

/** What one unit of the first currency buys of the second. */
export function rateOf(from, to) {
  return Number(RATES[to]) / Number(RATES[from]);
}

/** With five digits that count, as the pages show it. */
export function shorten(rate) {
  return Number(rate.toPrecision(5));
}

/** What one unit of a currency buys of each of the others. */
export function ratesOf(from) {
  return CURRENCIES.filter((currency) => currency !== from).map((currency) => ({ currency, rate: rateOf(from, currency) }));
}

function exchange(amount, from, to, roundUp) {
  const product = BigInt(Math.round(amount * 100)) * RATES[to];
  return Number((product + roundUp(RATES[from])) / RATES[from]) / 100;
}

/**
 * What arrives when an amount changes its currency. Anything less than a cent is
 * lost, so going back and forth never makes more money than there was.
 */
export function convert(amount, from, to) {
  return exchange(amount, from, to, () => 0n);
}

/** The same at another rate than the one of today. It has at most six decimals. */
function convertAt(rate, amount) {
  return Number((BigInt(Math.round(amount * 100)) * BigInt(Math.round(rate * 1e6))) / 1000000n) / 100;
}

/** What has to be paid in one currency so that an amount arrives in full in another one. */
export function price(arriving, arrivesIn, paidIn) {
  return exchange(arriving, arrivesIn, paidIn, (divisor) => divisor - 1n);
}

/** What has to be paid in a currency for something that has a price in euros. */
export function priceIn(euros, currency) {
  return price(euros, 'EUR', currency);
}

/** What an amount is worth in euros, for totals. */
export function inEuro(amount, currency) {
  return exchange(amount, currency, 'EUR', (divisor) => divisor / 2n);
}

/** ExchangeService.quote. The fee is in thousandths of the amount. Without a rate it is the one of today. */
export function quote(feePerMille, amount, from, to, rate = null) {
  const cents = Math.round(amount * 100);
  const fee = from === to ? 0 : Math.round((cents * feePerMille) / 1000);
  const left = (cents - fee) / 100;
  return {
    amount, from, to, fee: fee / 100, rate: rate ?? rateOf(from, to), converted: from !== to,
    received: rate === null ? convert(left, from, to) : convertAt(rate, left),
  };
}
