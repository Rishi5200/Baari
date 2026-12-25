/* Keeps the numbers on the staff home page fresh: fetches the same page again every 20 s while
   somebody is looking at it, and swaps in the part with the queues. */
(function () {
  'use strict';
  const REFRESH_MS = 20000;

  async function refresh() {
    if (document.hidden) { return; }
    try {
      const response = await fetch(window.location.pathname, { cache: 'no-store' });
      // logged out meanwhile: the answer is the login page, so go there
      if (response.redirected) { window.location.reload(); return; }
      if (!response.ok) { return; }
      const page = new DOMParser().parseFromString(await response.text(), 'text/html');
      const next = page.getElementById('today');
      const shown = document.getElementById('today');
      // unchanged: leave it alone, so a keyboard user does not lose their place
      if (next && next.innerHTML !== shown.innerHTML) {
        next.classList.add('still');
        shown.replaceWith(next);
      }
    } catch (e) { /* offline for a moment: the next round tries again */ }
  }

  setInterval(refresh, REFRESH_MS);
  document.addEventListener('visibilitychange', refresh);
})();
