// Loaded in the head and not deferred, so the page is never painted in the
// wrong theme first. Follows the system until a theme is chosen in the menu.
(() => {
  const system = window.matchMedia('(prefers-color-scheme: dark)');
  // The bar of a phone's browser. The page names its colour for both themes.
  const bar = document.querySelector('meta[name="theme-color"]');
  const light = bar.content;

  function stored() {
    try {
      return localStorage.getItem('theme');
    } catch {
      return null; // Storage can be blocked; the system setting still works.
    }
  }

  function show(theme) {
    document.documentElement.dataset.theme = theme;
    bar.content = theme === 'dark' ? bar.dataset.dark : light;
  }

  function apply() {
    show(stored() ?? (system.matches ? 'dark' : 'light'));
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
    show(next);
  };
})();
