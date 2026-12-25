/* "Copy Monday to Tuesday–Saturday": most doctors keep the same hours all week. The button is hidden
   without JavaScript, where it could not do anything. */
(function () {
  'use strict';
  const button = document.getElementById('copy-monday');
  if (!button) { return; }
  button.hidden = false;
  button.addEventListener('click', function () {
    ['start1', 'end1', 'start2', 'end2'].forEach(function (part) {
      const monday = document.getElementsByName('hours[0].' + part)[0].value;
      for (let day = 1; day <= 5; day++) {
        document.getElementsByName('hours[' + day + '].' + part)[0].value = monday;
      }
    });
  });
})();
