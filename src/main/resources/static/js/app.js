// Behaviour the pages share, bound to data attributes so a template needs no
// script of its own:
//
//   data-open="id"     opens the <dialog> with that id
//   data-close         closes the dialog it is in
//   data-fill="id"     puts the button's value into the field with that id
//   data-theme-toggle  switches between the light and the dark theme
//   data-copy="text"   copies the text and says so
//   data-open-now      on a dialog: open it as soon as the page loads, which is
//                      how a form that came back with errors is shown again

function label(button) {
  const dark = document.documentElement.dataset.theme === 'dark';
  button.querySelector('span').textContent = dark ? 'Use light theme' : 'Use dark theme';
}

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

  // A click on the backdrop lands on the dialog element itself.
  if (event.target.closest('[data-close]') || event.target.matches('dialog')) {
    event.target.closest('dialog').close();
    return;
  }

  const theme = event.target.closest('[data-theme-toggle]');
  if (theme) {
    window.toggleTheme();
    document.querySelectorAll('[data-theme-toggle]').forEach(label);
    return;
  }

  const copy = event.target.closest('[data-copy]');
  if (copy) {
    try {
      await navigator.clipboard.writeText(copy.dataset.copy);
      const status = copy.querySelector('[role="status"]');
      if (status) {
        status.textContent = 'Copied';
        setTimeout(() => { status.textContent = ''; }, 2000);
      }
    } catch {
      // No clipboard access: the text is on the page and can be selected.
    }
  }

  // The profile menu closes when anything outside it is clicked.
  document.querySelectorAll('details.menu[open]').forEach((menu) => {
    if (!menu.contains(event.target)) {
      menu.open = false;
    }
  });
});

document.addEventListener('keydown', (event) => {
  if (event.key !== 'Escape') {
    return;
  }
  document.querySelectorAll('details.menu[open]').forEach((menu) => {
    menu.open = false;
    menu.querySelector('summary').focus();
  });
});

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

document.querySelectorAll('[data-theme-toggle]').forEach(label);
document.querySelectorAll('dialog[data-open-now]').forEach((dialog) => dialog.showModal());
// A form that came back with errors starts at the first field that has one.
document.querySelector('[aria-invalid="true"]')?.focus();
