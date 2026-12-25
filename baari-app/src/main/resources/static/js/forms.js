/* For every form that loads a new page:
   - a double click sends it once, so nobody adds the same doctor twice;
   - its button turns while the answer is on its way (app.css), which matters on a slow line;
   - a form with data-confirm asks first, for actions that can't be taken back. */
(function () {
  'use strict';
  const GIVE_UP_MS = 20000; // the page is still here: the sending was stopped, so allow another try

  document.addEventListener('submit', function (event) {
    const form = event.target;
    if (event.defaultPrevented) { return; }
    const question = form.dataset.confirm;
    if (form.dataset.sent || (question && !window.confirm(question))) {
      event.preventDefault();
      return;
    }
    form.dataset.sent = 'yes';
    setTimeout(function () { delete form.dataset.sent; }, GIVE_UP_MS);
  });

  // the browser's Back button may show this very page again
  window.addEventListener('pageshow', function () {
    document.querySelectorAll('form[data-sent]').forEach(function (form) { delete form.dataset.sent; });
  });
})();
