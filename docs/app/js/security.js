// app.security and app.twostep: the password, the second step of a login and the
// limit of attempts. The codes are real ones, so an authenticator app shows the
// same. Only the key is not a secret: every account of the demo has this one.

import { logOutElsewhere } from './devices.js?v=2.33.0';
import { accountNamed, nowIso, persist, rows, session, signIn } from './store.js?v=2.33.0';
import { t } from './texts.js?v=2.33.0';
import { html } from './ui.js?v=2.33.0';

export const KEY = 'SMARTWALLETDEMOKEYNOTASECRETHERE';

/** What is in images/two-step-key.svg. */
export const LINK = `otpauth://totp/Smart%20Wallet:demo?secret=${KEY}&issuer=Smart%20Wallet`;

const STEP = 30_000;
const RECOVERY_CODES = 8;
const ALLOWED = 5;
const PAUSE = 15 * 60_000;
const PENDING_LOGIN = 5 * 60_000;

/** LoginProblem: what the login page says, by the end of its address. */
export const PROBLEMS = {
  error: t('Wrong username or password. Check both and try again.'),
  wait: t('Too many wrong attempts. Wait 15 minutes, then try again.'),
  deactivated: t('This account is deactivated. Ask an administrator to activate it again.'),
  late: t('That took too long. Log in again.'),
  blocked: t('Your browser blocks the storage that this demo needs. Allow this site to save data, then load the page again.'),
};
const WRONG_CODE = t('That code did not work. Each one works once, so use the next one your app shows.');

/* ---------------------------------------------------------------- attempts */

/** LoginAttempts.begin: counted before anybody knows how it ends. False if it is one too many. */
function begin(user) {
  const before = user.attempts;
  const now = Date.now();
  user.attempts = !before || now >= before.latest + PAUSE
    ? { count: 1, latest: now }
    // Those that are refused do not make the pause longer
    : { count: before.count + 1, latest: before.count < ALLOWED ? now : before.latest };
  persist();
  return user.attempts.count <= ALLOWED;
}

function succeeded(user) {
  user.attempts = null;
  persist();
}

/* ---------------------------------------------------------------- password */

/** The demo lets people in with a few more passwords, until they choose one of their own. */
function isPassword(user, typed) {
  return typed === user.password
    || (!user.ownPassword && ['123123', 'password123', user.username.toLowerCase()].includes(typed));
}

/** PasswordRules: what fingers type by themselves, also backwards. */
const RUNS = ['01234567890123456789', 'abcdefghijklmnopqrstuvwxyz', 'qwertyuiop', 'qwertzuiop', 'asdfghjkl',
  '1qaz2wsx3edc4rfv', '1q2w3e4r5t6y7u8i9o0p', 'q1w2e3r4t5y6u7i8'];

/** What the most common passwords are made of, once digits and signs around it are taken away. */
const COMMON_WORDS = ['abc', 'abcd', 'abcde', 'abcdef', 'admin', 'asdf', 'asdfgh', 'baseball', 'changeme', 'computer',
  'dragon', 'football', 'geheim', 'hallo', 'hello', 'iloveyou', 'internet', 'letmein', 'login', 'master', 'money',
  'monkey', 'parola', 'pass', 'passwort', 'password', 'princess', 'qwer', 'qwert', 'qwerty', 'qwertz', 'secret',
  'shadow', 'smartwallet', 'starwars', 'sunshine', 'superman', 'test', 'trustno', 'user', 'wallet', 'welcome',
  'whatever', 'парола'];

function isEasyToGuess(password) {
  const backwards = [...password].reverse().join('');
  const signs = { '@': 'a', 4: 'a', 0: 'o', 1: 'l', 3: 'e', $: 's', 5: 's' };
  const word = password.replace(/^\P{L}+|\P{L}+$/gu, '').replace(/[@40135$]/g, (sign) => signs[sign]);
  return new Set(password).size < 4
    || RUNS.some((run) => run.includes(password) || run.includes(backwards))
    || COMMON_WORDS.includes(word);
}

/** What is wrong with a password that somebody wants to have, or null if it is a good one. */
export function newPasswordProblem(password) {
  const length = [...password].length;
  if (password.trim() === '') {
    return t('Choose a password');
  }
  if (length < 8) {
    return t('Use at least %d characters', 8);
  }
  if (length > 64) {
    return t('Use at most %d characters', 64);
  }
  if (new TextEncoder().encode(password).length > 72) {
    return t('This is too long. Emoji and letters like ж or é take more room than others.');
  }
  return isEasyToGuess(password.toLowerCase()) ? t('This is easy to guess. Choose another one.') : null;
}

/** UserService.requireWithoutName: whoever tries to get in begins with the name on the account. */
export function nameProblem(password, username) {
  return password.toLowerCase().includes(username.toLowerCase())
    ? t('Leave out your username. It is the first that others try.') : null;
}

/** For somebody who had it filled in for them and has never seen it. */
export function passwordHint(user) {
  return user.password === 'password123' ? t('This account of the demo has the password password123.') : null;
}

/** UserService.requirePassword: what is wrong with it, or null. */
function passwordProblem(user, typed) {
  if (!begin(user)) {
    return PROBLEMS.wait;
  }
  if (!isPassword(user, typed)) {
    return t('This is not your password.');
  }
  succeeded(user);
  return null;
}

/** UserService.changePassword and the checks of PasswordRequest: { field: message }, or null if it is done. */
export function changePassword(user, { currentPassword, newPassword, repeatedPassword }) {
  const errors = {};
  if (currentPassword === '') {
    errors.currentPassword = t('Enter your current password');
  }
  const tooSimple = newPasswordProblem(newPassword);
  if (tooSimple) {
    errors.newPassword = tooSimple;
  }
  if (Object.keys(errors).length > 0) {
    return errors;
  }
  if (newPassword !== repeatedPassword) {
    return { repeatedPassword: t('This is not the same as the new password.') };
  }
  if (newPassword === currentPassword) {
    return { newPassword: t('This is the current one. Choose another password.') };
  }
  const problem = passwordProblem(user, currentPassword);
  if (problem) {
    return { currentPassword: problem };
  }
  const named = nameProblem(newPassword, user.username);
  if (named) {
    return { newPassword: named };
  }
  Object.assign(user, { password: newPassword, ownPassword: true, updatedOn: nowIso() });
  logOutElsewhere(user);
  return null;
}

/** ConfirmRequest: the password, once more, before something that is not for everybody. */
export function confirm(user, password) {
  const problem = password === '' ? t('Enter your password') : passwordProblem(user, password);
  return problem && { password: problem };
}

/* ------------------------------------------------------------------- codes */

function stepNow() {
  return Math.floor(Date.now() / STEP);
}

/** AuthenticatorKey.codeFor: RFC 6238 with the key above. */
async function codeFor(step) {
  const bits = [...KEY].map((sign) => 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'.indexOf(sign).toString(2).padStart(5, '0')).join('');
  const secret = Uint8Array.from(bits.match(/.{8}/g), (byte) => parseInt(byte, 2));
  const key = await crypto.subtle.importKey('raw', secret, { name: 'HMAC', hash: 'SHA-1' }, false, ['sign']);
  const counter = new DataView(new ArrayBuffer(8));
  counter.setBigUint64(0, BigInt(step));
  const hash = new DataView(await crypto.subtle.sign('HMAC', key, counter.buffer));
  const number = hash.getUint32(hash.getUint8(19) & 15) & 0x7fffffff;
  return String(number % 1_000_000).padStart(6, '0');
}

/** TwoStep.accepts: the current code, one before or one after it, and none twice. */
async function accepts(twoStep, code) {
  const current = stepNow();
  for (let step = Math.max(current - 1, twoStep.usedStep + 1); step <= current + 1; step++) {
    if (await codeFor(step) === code) {
      twoStep.usedStep = step;
      return true;
    }
  }
  return false;
}

/** For visitors without an authenticator app: a button that fills in the next code this person can use. */
export function showCode(user, field) {
  let shown;
  const show = async () => {
    const step = Math.max(stepNow(), (user.twoStep?.usedStep ?? 0) + 1);
    const code = step <= stepNow() + 1 ? await codeFor(step) : null;
    if (code === shown) {
      return;
    }
    shown = code;
    document.getElementById('from-the-app').innerHTML = code
      ? html`<button class="button button-soft button-small num" type="button" data-fill="${field}" value="${code}">${code.slice(0, 3)} ${code.slice(3)}</button>`
      : html`<span class="muted">The next code comes in a few seconds.</span>`;
  };
  show();
  setInterval(show, 1000);
}

/* ------------------------------------------------------------------- login */

/** The two steps of a login return where to go on, or which of the PROBLEMS there is. */
export function logIn(username, password) {
  const user = accountNamed(username);
  if (!user) {
    return { problem: 'error' };
  }
  if (!begin(user)) {
    return { problem: 'wait' };
  }
  if (!isPassword(user, password)) {
    return { problem: 'error' };
  }
  if (!user.active) {
    return { problem: 'deactivated' };
  }
  if (user.twoStep) {
    session().pending = { userId: user.id, since: Date.now() };
    persist();
    return { next: 'code.html' };
  }
  succeeded(user);
  return { next: signIn(user) };
}

/** Who has entered the right password but no code yet, or null. */
export function pendingUser() {
  return rows('users').find(({ id }) => id === session().pending?.userId) ?? null;
}

export async function enterCode(typed) {
  const user = pendingUser();
  if (!user || Date.now() >= session().pending.since + PENDING_LOGIN) {
    return { problem: 'late' };
  }
  if (!begin(user)) {
    return { problem: 'wait' };
  }
  const code = typed.replace(/\s/g, '');
  const recovery = user.twoStep.recoveryCodes.findIndex((one) => one.replace(' ', '') === code);
  if (recovery >= 0) {
    user.twoStep.recoveryCodes.splice(recovery, 1);
  } else if (!await accepts(user.twoStep, code)) {
    return { error: WRONG_CODE };
  }
  succeeded(user);
  return { next: signIn(user) };
}

/* ------------------------------------------------------------- second step */

/** Eight new ones, which the next page shows once. */
function giveRecoveryCodes(twoStep) {
  const digits = () => String(crypto.getRandomValues(new Uint32Array(1))[0] % 100_000).padStart(5, '0');
  twoStep.recoveryCodes = Array.from({ length: RECOVERY_CODES }, () => `${digits()} ${digits()}`);
  session().recoveryCodes = [...twoStep.recoveryCodes];
}

export function takeRecoveryCodes() {
  const codes = session().recoveryCodes;
  delete session().recoveryCodes;
  persist();
  return codes;
}

/** These return { field: message }, or null if it is done. */
export function beginSetUp(user, password) {
  const problem = confirm(user, password);
  if (!problem) {
    session().settingUp = true;
    persist();
  }
  return problem;
}

export function isSettingUp(user) {
  return Boolean(session().settingUp) && !user.twoStep;
}

export async function turnOn(user, typed) {
  if (typed === '') {
    return { code: t('Enter the code that your app shows') };
  }
  const twoStep = { usedStep: 0, createdOn: nowIso() };
  if (!await accepts(twoStep, typed.replace(/\s/g, ''))) {
    return { code: WRONG_CODE };
  }
  giveRecoveryCodes(twoStep);
  user.twoStep = twoStep;
  delete session().settingUp;
  persist();
  return null;
}

export function renewRecoveryCodes(user, password) {
  const problem = confirm(user, password);
  if (!problem) {
    giveRecoveryCodes(user.twoStep);
    persist();
  }
  return problem;
}

export function turnOff(user, password) {
  const problem = confirm(user, password);
  if (!problem) {
    delete user.twoStep;
    persist();
  }
  return problem;
}
