/* Dark mode: a page follows the phone or computer until somebody presses the switch; that choice is
   then remembered on this device only. A few lines in <head> (layout.html) apply it before the first
   paint, so the page never flashes white; this file runs the switch. */
(function () {
  'use strict';
  const KEY = 'baari-theme';
  const root = document.documentElement;
  const device = window.matchMedia ? window.matchMedia('(prefers-color-scheme: dark)') : null;

  function stored() {
    try { return localStorage.getItem(KEY); } catch (e) { return null; } // storage may be switched off
  }

  function show(theme) {
    root.setAttribute('data-theme', theme);
    document.querySelectorAll('.theme').forEach(function (button) {
      button.hidden = false; // hidden in the HTML: without a script it could do nothing
      button.setAttribute('aria-pressed', theme === 'dark');
    });
  }

  function deviceTheme() { return device && device.matches ? 'dark' : 'light'; }

  document.addEventListener('click', function (event) {
    if (!event.target.closest('.theme')) { return; }
    const next = root.getAttribute('data-theme') === 'dark' ? 'light' : 'dark';
    try {
      // the same as the device: forget the choice, and follow the device again
      if (next === deviceTheme()) { localStorage.removeItem(KEY); } else { localStorage.setItem(KEY, next); }
    } catch (e) { /* it holds for this page only */ }
    show(next);
  });

  // many phones turn dark in the evening, while the page is open
  if (device && device.addEventListener) {
    device.addEventListener('change', function () { if (!stored()) { show(deviceTheme()); } });
  }
  show(stored() || deviceTheme());
})();
