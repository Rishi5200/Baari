/* The patient's token page: renders every snapshot the server pushes. */
(function () {
  'use strict';
  const root = document.getElementById('token');
  const T = window.BAARI_T;
  const byId = function (id) { return document.getElementById(id); };
  let lastStatus = root.dataset.status;

  function beep() {
    // Browsers only allow sound after the person has touched the page; fail silently otherwise.
    try {
      const context = new (window.AudioContext || window.webkitAudioContext)();
      const tone = context.createOscillator();
      tone.frequency.value = 880;
      tone.connect(context.destination);
      tone.start();
      tone.stop(context.currentTime + 0.4);
    } catch (e) { /* no sound */ }
  }

  function render(view) {
    byId('status').textContent = T.status[view.status] || view.status;
    byId('code').textContent = view.displayCode;

    let ahead = '';
    if (view.status === 'WAITING') {
      ahead = view.peopleAhead === 0 ? T.next : T.ahead.replace('{0}', view.peopleAhead);
    }
    byId('ahead').textContent = ahead;

    // The server sends the already rounded range; the words come from the message file.
    const eta = view.status === 'WAITING' ? view.eta : null;
    let etaText = '';
    if (eta) {
      etaText = eta.kind === 'RANGE'
        ? T.etaRange.replace('{0}', eta.fromMinutes).replace('{1}', eta.toMinutes)
        : (eta.kind === 'FEW_MINUTES' ? T.etaFew : T.etaOver);
    }
    byId('eta').textContent = etaText;
    byId('eta').hidden = !eta;
    byId('doctor-start').textContent = view.doctorStartsAt ? T.doctorStart.replace('{0}', view.doctorStartsAt) : '';
    byId('doctor-start').hidden = !view.doctorStartsAt;
    byId('serving').textContent = view.nowServing.length ? view.nowServing.join(', ') : T.nobody;
    byId('closed').hidden = view.queueStatus !== 'CLOSED';
    byId('paused').hidden = view.queueStatus !== 'PAUSED';
    const open = view.status === 'WAITING' || view.status === 'CALLED';
    byId('cancel-form').hidden = !open;
    if (byId('telegram')) { byId('telegram').hidden = !open; }

    const called = view.status === 'CALLED';
    byId('called').hidden = !called;
    byId('called-code').textContent = view.displayCode;
    byId('room').textContent = view.room ? T.room.replace('{0}', view.room) : T.noRoom;
    if (called && lastStatus !== 'CALLED') {
      if (navigator.vibrate) { navigator.vibrate([300, 150, 300, 150, 600]); }
      beep();
    }
    lastStatus = view.status;
    root.dataset.status = view.status;
  }

  byId('cancel-form').addEventListener('submit', function (event) {
    if (!window.confirm(T.cancelConfirm)) { event.preventDefault(); }
  });

  Baari.stream(root.dataset.stream, render, function (state) {
    byId('conn').hidden = state === 'live';
  });
})();
