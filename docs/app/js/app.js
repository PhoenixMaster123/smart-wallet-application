// Behaviour the pages share, bound to data attributes so a template needs no
// script of its own:
//
//   data-open="id"     opens the <dialog> with that id
//   data-close         closes the dialog it is in
//   data-fill="id"     puts the button's value into the field with that id
//   data-add="id"      adds the button's value to the list in that field, or removes it
//   data-theme-toggle  switches between the light and the dark theme
//   data-amounts       "hidden" keeps all amounts off the screen from now on, "shown" ends that
//   data-install       puts the application among the apps of the device. Hidden until the
//                      browser says that it can do that
//   data-copy="text"   copies the text, and says so with a tick and in the status after it
//   data-share="link"  sends the link with whatever the device has for that. Without anything
//                      like it the button is hidden
//   data-print         opens the browser's window for printing, which can also save a PDF
//   data-swap="a b"    exchanges the values of the fields with these two ids
//   data-reveal        shows what was typed into the password field before it, or hides it
//   data-open-now      on a dialog: open it as soon as the page loads, which is
//                      how a form that came back with errors is shown again
//   data-live="a b"    on a form: asks the server for the page again whenever a field
//                      changes, and shows its new version of the elements with these ids
//   data-days="id"     on the slider of a chart: shows the day it stands at. The rows of
//                      the table body with that id are the days, the latest one first
//   data-prices="id"   on a choice of wallets: another one puts its data-price into the field
//                      with that id, as long as nobody has typed anything else into it
//
// A link can lead to a dialog as well: /wallets?open=open-wallet

function label(button) {
  const dark = document.documentElement.dataset.theme === 'dark';
  const [toDark, toLight] = button.querySelectorAll('span');
  toDark.hidden = dark;
  toLight.hidden = !dark;
}

function names(field) {
  return field.value.split(/[,;\s]+/).filter(Boolean);
}

// What Chrome and Edge give a page that can be installed. It can be used once.
let offer;

function offerToInstall(event) {
  offer = event;
  document.querySelectorAll('[data-install]').forEach((button) => { button.hidden = !event; });
}

window.addEventListener('beforeinstallprompt', (event) => {
  // Not with a banner over the page as well
  event.preventDefault();
  offerToInstall(event);
});
window.addEventListener('appinstalled', () => offerToInstall(null));

// A dialog closes with a click beside it. That has to begin there as well: text can be
// selected past the edge of a dialog.
let pressedBeside = false;

/** The dialog is the target of clicks on its backdrop, but also of those between its parts. */
function isBeside(event) {
  if (!event.target.matches('dialog')) {
    return false;
  }
  const { left, right, top, bottom } = event.target.getBoundingClientRect();
  return event.clientX < left || event.clientX > right || event.clientY < top || event.clientY > bottom;
}

let copiedUntil;

/** A tick on this button and on no other, and the word for those who do not see it. */
function showCopied(copied) {
  document.querySelectorAll('[data-copy]').forEach((button) => {
    const symbol = button.querySelector('use');
    symbol.setAttribute('href', symbol.getAttribute('href').replace(/#.*/, button === copied ? '#check' : '#copy'));
    const word = button.nextElementSibling;
    word.textContent = button === copied ? word.dataset.text : '';
  });
}

function reveal(button, shown) {
  button.setAttribute('aria-pressed', shown);
  button.previousElementSibling.type = shown ? 'text' : 'password';
  const symbol = button.querySelector('use');
  symbol.setAttribute('href', symbol.getAttribute('href').replace(/#.*/, shown ? '#eye-off' : '#eye'));
}

/** Puts the mark of a chart on one of its days, and writes above it which one that is. */
function showDay(slider, day) {
  slider.value = day;
  const row = document.getElementById(slider.dataset.days).rows[slider.max - slider.value];
  const [date, rate] = [...row.cells].map((cell) => cell.textContent);
  slider.parentElement.style.setProperty('--x', row.dataset.x);
  slider.parentElement.style.setProperty('--y', row.dataset.y);
  slider.setAttribute('aria-valuetext', `${date}: ${rate}`);
  document.getElementById('rate-shown').textContent = rate;
  document.getElementById('rate-day').textContent = date;
}

/** Shows which of the buttons for a list are already in it. */
function mark(field) {
  document.querySelectorAll(`[data-add="${CSS.escape(field.id)}"]`).forEach((button) => {
    button.setAttribute('aria-pressed', names(field).includes(button.value));
  });
}

document.addEventListener('pointerdown', (event) => {
  pressedBeside = isBeside(event);
  // A finger that was lifted from a chart leaves its day there to be read, until something else is touched.
  document.querySelectorAll('[data-days]').forEach((slider) => {
    if (slider !== event.target) {
      showDay(slider, slider.max);
    }
  });
});

document.addEventListener('click', async (event) => {
  const opener = event.target.closest('[data-open]');
  if (opener) {
    const menu = opener.closest('details.menu');
    if (menu) {
      // Closing the dialog returns the focus, and the entry will be hidden by then.
      menu.querySelector('summary').focus();
      menu.open = false;
    }
    document.getElementById(opener.dataset.open)?.showModal();
    return;
  }

  const filler = event.target.closest('[data-fill]');
  if (filler) {
    const field = document.getElementById(filler.dataset.fill);
    field.value = filler.value;
    field.focus();
    return;
  }

  const adder = event.target.closest('[data-add]');
  if (adder) {
    const field = document.getElementById(adder.dataset.add);
    const listed = names(field);
    field.value = (listed.includes(adder.value)
      ? listed.filter((name) => name !== adder.value) : [...listed, adder.value]).join(', ');
    field.dispatchEvent(new Event('input', { bubbles: true }));
    return;
  }

  const swapper = event.target.closest('[data-swap]');
  if (swapper) {
    const [one, other] = swapper.dataset.swap.split(' ').map((id) => document.getElementById(id));
    [one.value, other.value] = [other.value, one.value];
    one.dispatchEvent(new Event('input', { bubbles: true }));
    return;
  }

  const revealer = event.target.closest('[data-reveal]');
  if (revealer) {
    reveal(revealer, revealer.getAttribute('aria-pressed') !== 'true');
    return;
  }

  if (event.target.closest('[data-close]') || (pressedBeside && isBeside(event))) {
    event.target.closest('dialog').close();
    return;
  }

  const theme = event.target.closest('[data-theme-toggle]');
  if (theme) {
    window.toggleTheme();
    document.querySelectorAll('[data-theme-toggle]').forEach(label);
    return;
  }

  const amounts = event.target.closest('[data-amounts]');
  if (amounts) {
    // Somebody with a keyboard goes on where they were when the page is there again
    if (event.detail === 0) {
      history.replaceState({ focus: amounts.closest('.top') ? '.top .menu > summary' : 'main [data-amounts]' }, '');
    }
    // The server writes the amounts, so none is on the page for a moment. The demo has no server.
    if (amounts.dataset.amounts) {
      document.cookie = `amounts=${amounts.dataset.amounts}; path=/; max-age=31536000; samesite=lax`;
      location.reload();
    }
    return;
  }

  const copy = event.target.closest('[data-copy]');
  if (copy) {
    try {
      await navigator.clipboard.writeText(copy.dataset.copy);
      showCopied(copy);
      clearTimeout(copiedUntil);
      copiedUntil = setTimeout(showCopied, 2000);
    } catch {
      // No clipboard access: the text is on the page and can be selected.
    }
  }

  const share = event.target.closest('[data-share]');
  if (share) {
    // It fails if somebody changes their mind
    navigator.share({ url: share.dataset.share }).catch(() => {});
  }

  if (event.target.closest('[data-install]')) {
    offer?.prompt();
    offerToInstall(null);
  }

  if (event.target.closest('[data-print]')) {
    window.print();
  }

  // The profile menu closes when anything outside it is clicked.
  document.querySelectorAll('details.menu[open]').forEach((menu) => {
    if (!menu.contains(event.target)) {
      menu.open = false;
    }
  });
});

document.addEventListener('input', (event) => {
  if (event.target.id) {
    mark(event.target);
  }
  if (event.target.matches('[data-days]')) {
    showDay(event.target, event.target.value);
  }
});

document.addEventListener('change', ({ target }) => {
  if (!target.matches('[data-prices]')) {
    return;
  }
  const amount = document.getElementById(target.dataset.prices);
  const prices = [...target.options].map((option) => option.dataset.price).filter(Boolean);
  if (prices.includes(amount.value)) {
    amount.value = target.selectedOptions[0].dataset.price;
  }
});

// The mouse or a finger on a chart shows the day under it, and the mouse leaves it as it was.
document.addEventListener('pointermove', (event) => {
  if (event.target.matches('[data-days]')) {
    const { left, width } = event.target.getBoundingClientRect();
    showDay(event.target, Math.round(((event.clientX - left) / width) * event.target.max));
  }
});

['pointerout', 'focusout'].forEach((kind) => document.addEventListener(kind, (event) => {
  if (event.target.matches('[data-days]') && event.pointerType !== 'touch') {
    showDay(event.target, event.target.max);
  }
}));

document.addEventListener('keydown', (event) => {
  if (event.key !== 'Escape') {
    return;
  }
  document.querySelectorAll('details.menu[open]').forEach((menu) => {
    menu.open = false;
    menu.querySelector('summary').focus();
  });
});

// A long menu opens where the choice is that applies.
document.addEventListener('toggle', ({ target: menu }) => {
  const choice = menu.open && menu.matches('.filters .menu') && menu.querySelector('.menu-panel [aria-current]');
  if (choice) {
    const panel = choice.parentElement;
    panel.scrollTop = choice.offsetTop - (panel.clientHeight - choice.offsetHeight) / 2;
  }
}, true);

// A menu closes when the focus goes on to something else.
document.addEventListener('focusout', (event) => {
  const menu = event.target.closest('details.menu[open]');
  if (menu && event.relatedTarget && !menu.contains(event.relatedTarget)) {
    menu.open = false;
  }
});

// A date that is only half typed would be sent as if there was none.
document.addEventListener('submit', (event) => {
  const unfinished = [...event.target.elements].find((field) => field.validity?.badInput);
  if (unfinished) {
    event.preventDefault();
    event.stopImmediatePropagation();
    unfinished.reportValidity();
  }
}, true);

// Browsers remember what was typed into fields that anybody can read.
document.addEventListener('submit', (event) => {
  event.target.querySelectorAll('[data-reveal][aria-pressed="true"]').forEach((button) => reveal(button, false));
}, true);

// Sending the same form twice would move the money twice.
document.addEventListener('submit', (event) => {
  const form = event.target;
  if (event.defaultPrevented || form.method === 'get') {
    return;
  }
  if (form.dataset.sent) {
    event.preventDefault();
    return;
  }
  form.dataset.sent = 'true';
});

// A page restored with the back button may submit again.
window.addEventListener('pageshow', () => {
  document.querySelectorAll('form[data-sent]').forEach((form) => delete form.dataset.sent);
});

/** Replaces a part of the page. What is open or in use there stays that way. */
function renew(part, fresh) {
  if (part.querySelector('dialog[open]')) {
    return;
  }
  const kind = document.activeElement.localName;
  const place = [...part.querySelectorAll(kind)].indexOf(document.activeElement);
  const open = part.querySelector('details')?.open;
  part.replaceChildren(...fresh.childNodes);
  if (open) {
    part.querySelector('details')?.setAttribute('open', '');
  }
  part.querySelectorAll(kind)[place]?.focus();
}

document.querySelectorAll('form[data-live]').forEach((form) => {
  const parts = form.dataset.live.split(' ').map((id) => document.getElementById(id));
  let waiting;
  let asking;

  async function refresh() {
    asking = new AbortController();
    const typed = new FormData(form);
    typed.delete('_csrf');
    try {
      const answer = await fetch(`${form.action}?${new URLSearchParams(typed)}`, { signal: asking.signal });
      const page = new DOMParser().parseFromString(await answer.text(), 'text/html');
      parts.filter((part) => page.getElementById(part.id))
        .forEach((part) => renew(part, page.getElementById(part.id)));
    } catch {
      // Overtaken by the next change, or offline: the server checks everything again anyway.
    }
  }

  form.addEventListener('input', () => {
    clearTimeout(waiting);
    asking?.abort();
    waiting = setTimeout(refresh, 200);
  });
});

// theme.js follows the system until somebody has chosen, and the entry in the menu follows it.
window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', () => {
  document.querySelectorAll('[data-theme-toggle]').forEach(label);
});
document.querySelectorAll('[data-theme-toggle]').forEach(label);
document.documentElement.classList.toggle('can-share', 'share' in navigator);
document.querySelectorAll('[data-add]').forEach((button) => mark(document.getElementById(button.dataset.add)));
document.querySelectorAll('dialog[data-open-now]').forEach((dialog) => dialog.showModal());

if (history.state?.focus) {
  document.querySelector(history.state.focus)?.focus();
  history.replaceState(null, '');
}

// The back button can bring a page from memory that still has the amounts.
window.addEventListener('pageshow', ({ persisted }) => {
  const shown = document.querySelector('[data-amounts="hidden"]');
  if (persisted && shown && /\bamounts=hidden\b/.test(document.cookie)) {
    location.reload();
  }
});

const asked = new URLSearchParams(location.search).get('open');
if (asked) {
  document.querySelector(`dialog[id="${CSS.escape(asked)}"]:not([open])`)?.showModal();
  // Coming back to the page later does not open it once more.
  history.replaceState(null, '', location.pathname);
}
// A form that came back with errors starts at the first field that has one.
document.querySelector('[aria-invalid="true"]')?.focus();
