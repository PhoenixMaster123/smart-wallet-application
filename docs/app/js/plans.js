// PlanRenewalService and PlanRenewalJob of the application: what happens to a
// plan when the time is over that was paid for. It is paid again from the main
// wallet, or it ends, and its owner is told some days before. The application
// looks every hour. There is nobody to do that here, so every page does it when
// it opens.

import { activeSubscriptionOf, chargePrice, mainWalletOf, openPlan, persist, PLANS, rows } from './store.js?v=2.33.0';
import { tell } from './notifications.js?v=2.33.0';
import { dayOf, daysAfter, periodAfter } from './dates.js?v=2.33.0';
import { priceIn } from './rates.js?v=2.33.0';
import { said, whyFailed } from './texts.js?v=2.33.0';

/** At least so many days before, so there is time to do something about it. */
const NOTICE_DAYS = 3;

const FREE_PLAN = PLANS[0].name;

const ownerOf = ({ ownerId }) => rows('users').find(({ id }) => id === ownerId);
const planIn = ({ type }) => PLANS.find((plan) => plan.type === type);
const lastDayOf = ({ expiryOn }) => expiryOn.slice(0, 10);

/** NextPayment: what it takes to keep a plan, as things are now. */
export function nextPayment(subscription) {
  const wallet = mainWalletOf(subscription.ownerId);
  const amount = priceIn(subscription.price, wallet.currency);
  return {
    price: subscription.price, wallet, amount, frozen: wallet.status !== 'ACTIVE', covered: wallet.balance >= amount,
  };
}

function describe({ price, wallet, frozen, covered }) {
  const sentence = frozen ? '%s will be taken from %s. It is still frozen.'
    : covered ? '%s will be taken from %s.' : '%s will be taken from %s. There is not enough in it yet.';
  return said(sentence, { amount: price, currency: 'EUR' }, wallet.nickname);
}

/** If this comes late, the last day waits for it. */
function announce(subscription, day) {
  const { name, price } = planIn(subscription);
  const renews = subscription.renewalAllowed;
  subscription.expiryOn = `${day}T00:00:00`;
  subscription.announcedFor = day;
  // What they are told is what they will pay
  subscription.price = price[subscription.period];

  tell(subscription.ownerId, 'PLAN_DUE', `${subscription.id}-${day}`, {
    title: said(renews ? 'Your %s plan renews on %s' : 'Your %s plan ends on %s', name, { day }),
    detail: renews ? describe(nextPayment(subscription))
      : said('You have the %s plan from then on. Turn on the renewal to keep %s.', FREE_PLAN, name),
    link: 'subscriptions.html',
  });
}

function renew(subscription, today) {
  const { type, period } = subscription;
  const owner = ownerOf(subscription);
  const payment = chargePrice(owner, mainWalletOf(owner.id).id, subscription.price,
    { description: `Renewal of ${period} ${type}`, category: 'SUBSCRIPTION' });

  if (payment.status === 'FAILED') {
    end(subscription, 'TERMINATED', today, payment);
    return;
  }
  const until = periodAfter(period, today);
  subscription.expiryOn = `${until}T00:00:00`;
  // So that its owner is told that it was made
  payment.renewed = { type, until };
}

function end(subscription, status, today, failed) {
  subscription.status = status;
  subscription.expiryOn = `${today}T00:00:00`;
  openPlan(ownerOf(subscription), 'DEFAULT', 'MONTHLY');

  tell(subscription.ownerId, failed ? 'PLAN_UNPAID' : 'PLAN_ENDED', subscription.id, {
    title: said('Your %s plan has ended', planIn(subscription).name),
    detail: failed ? said('%s could not be paid: %s. You have the %s plan now.', { amount: failed.amount, currency: failed.currency }, whyFailed(failed), FREE_PLAN)
      : said('You have the %s plan now.', FREE_PLAN),
    link: 'subscriptions.html',
  });
}

/** Tells the owners about the last day of their plans and, once that has come, renews or ends them. */
export function runRenewals(today = dayOf(new Date())) {
  const earliest = daysAfter(today, NOTICE_DAYS);
  const due = rows('subscriptions').filter((subscription) =>
    subscription.status === 'ACTIVE' && subscription.price > 0 && lastDayOf(subscription) <= earliest);

  for (const subscription of due) {
    const day = lastDayOf(subscription);
    if (!ownerOf(subscription).active) {
      // They could do nothing about it, so they are told once they are back
      subscription.announcedFor = null;
    } else if (subscription.announcedFor !== day) {
      announce(subscription, earliest);
    } else if (day <= today) {
      if (subscription.renewalAllowed) {
        renew(subscription, today);
      } else {
        end(subscription, 'COMPLETED', today, null);
      }
    }
    persist();
  }
}

/** Whether the plan is paid again on its last day or ends then. Until that day nothing changes. */
export function setRenewal(user, renewal) {
  const subscription = activeSubscriptionOf(user.id);
  subscription.renewalAllowed = renewal;
  persist();
  return { name: planIn(subscription).name, lastDay: lastDayOf(subscription) };
}
