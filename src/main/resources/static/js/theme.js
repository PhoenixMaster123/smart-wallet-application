// Loaded in the head and not deferred, so the page is never painted in the
// wrong theme first. Follows the system until a theme is chosen in the menu.
(() => {
  const system = window.matchMedia('(prefers-color-scheme: dark)');

  function stored() {
    try {
      return localStorage.getItem('theme');
    } catch {
      return null; // Storage can be blocked; the system setting still works.
    }
  }

  function apply() {
    const theme = stored() ?? (system.matches ? 'dark' : 'light');
    document.documentElement.dataset.theme = theme;
    return theme;
  }

  apply();
  system.addEventListener('change', apply);

  window.toggleTheme = () => {
    const next = document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark';
    try {
      localStorage.setItem('theme', next);
    } catch {
      // Not remembered, but still applied to this page.
    }
    document.documentElement.dataset.theme = next;
    return next;
  };
})();
