// PaymentLinks of the application: links with which people get paid.

import { CURRENCIES } from './rates.js?v=2.20.0';
import { amountProblem, toAmount } from './ui.js?v=2.20.0';

/** What stands in the address of this page, without what makes no sense in it. An amount needs a currency. */
export function linkHere() {
  const query = new URLSearchParams(window.location.search);
  const [to, asked, currency, note] = ['to', 'asked', 'currency', 'note'].map((name) => (query.get(name) ?? '').trim());
  const asksForAmount = !amountProblem(asked) && CURRENCIES.includes(currency);
  const oneLine = /^[^\p{Cc}\p{Zl}\p{Zp}]{1,140}$/u.test(note);

  return {
    to,
    asked: asksForAmount ? toAmount(asked) : null,
    currency: asksForAmount ? currency : null,
    note: oneLine ? note : null,
  };
}

/** The whole address, for others. */
export function addressOf({ to, asked, currency, note }) {
  const query = new URLSearchParams({
    to, ...(asked !== null && { asked: asked.toFixed(2), currency }), ...(note && { note }),
  });
  // Messengers take a dot at the end for the one of the sentence
  return `${new URL('pay.html', window.location.href)}?${query}`.replace(/\.$/, '%2E');
}
