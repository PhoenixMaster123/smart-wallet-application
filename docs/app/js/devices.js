// app.security.Sessions: where somebody is logged in. The demo knows the browser
// that it runs in. The others are in its sample data.

import { persist, session } from './store.js?v=2.33.1';
import { told } from './format.js?v=2.33.1';
import { said, t } from './texts.js?v=2.33.1';

/** Browser: nearly every one claims to be some of the others as well, so the first one that fits counts. */
const NAMES = [
  ['Edg', 'Edge'], ['OPR/', 'Opera'], ['SamsungBrowser/', 'Samsung Internet'], ['Firefox/', 'Firefox'],
  ['FxiOS/', 'Firefox'], ['Chrome/', 'Chrome'], ['CriOS/', 'Chrome'], ['Safari/', 'Safari'],
];
const SYSTEMS = [
  ['iPhone', 'iPhone'], ['iPad', 'iPad'], ['Android', 'Android'], ['Windows', 'Windows'], ['CrOS', 'ChromeOS'],
  ['Macintosh', 'Mac'], ['Linux', 'Linux'],
];

const find = (words, text) => words.find(([word]) => text.includes(word))?.[1];

function thisBrowser() {
  const { userAgent } = navigator;
  return { name: find(NAMES, userAgent), system: find(SYSTEMS, userAgent), phone: userAgent.includes('Mobile') };
}

/** Browser.getLabel: "Chrome on Windows", for whoever reads it. */
export function labelOf({ name, system }) {
  const browser = name ?? said('Unknown browser');
  return system ? said('browser|%s on %s', browser, system) : browser;
}

/** Here first, then the others by when they were last used. */
export function devicesOf(user) {
  const others = [...(user.devices ?? [])].sort((a, b) => b.lastUsed.localeCompare(a.lastUsed));
  return [{ ...thisBrowser(), since: session().since, here: true }, ...others]
    .map((device) => ({ ...device, browser: told(labelOf(device)) }));
}

/** Returns what the page says about it. */
export function logOutOf(user, deviceId) {
  const device = user.devices?.find(({ id }) => id === deviceId);
  if (!device) {
    return t('That browser is not logged in any more.');
  }
  user.devices = user.devices.filter((other) => other !== device);
  persist();
  return t('You are logged out in %s.', told(labelOf(device)));
}

export function logOutElsewhere(user) {
  user.devices = [];
  persist();
}
