/* Asks before a form with data-confirm is sent, for actions that can't be taken back. */
document.addEventListener('submit', function (event) {
  'use strict';
  const question = event.target.dataset.confirm;
  if (question && !window.confirm(question)) { event.preventDefault(); }
});
