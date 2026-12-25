/* The waiting-room TV: shows display codes only (the server never sends names to this stream). */
(function () {
  'use strict';
  const root = document.getElementById('board');
  const T = window.BAARI_T;
  const byId = function (id) { return document.getElementById(id); };

  let first = true; // the first snapshot repeats what the page already shows

  /** Redraws a list; a code that was not in it before slides in, so that people look up. */
  function fill(list, items, build) {
    const before = list.textContent;
    list.textContent = '';
    if (!items.length) {
      list.appendChild(Baari.el('li', 'none', T.nobody));
      return;
    }
    items.forEach(function (item) {
      const li = build(item);
      if (!first && before.indexOf(item.code || item) === -1) { li.classList.add('fresh'); }
      list.appendChild(li);
    });
  }

  function render(board) {
    byId('queue-name').textContent = board.queueName;
    const notices = { null: T.notOpen, PAUSED: T.paused, CLOSED: T.closed };
    byId('notice').textContent = notices[board.status] || '';

    fill(byId('serving'), board.nowServing, function (s) {
      const li = Baari.el('li');
      li.appendChild(Baari.el('span', 'big-code', s.code));
      if (s.room) { li.appendChild(Baari.el('span', 'room', s.room)); }
      return li;
    });
    fill(byId('next'), board.next, function (code) { return Baari.el('li', null, code); });
    first = false;
    byId('waiting').textContent = board.waiting;

    byId('doctor-start').textContent = board.doctorStartsAt ? T.doctorStart.replace('{0}', board.doctorStartsAt) : '';
    byId('doctor-start').hidden = !board.doctorStartsAt;

    const wait = board.typicalWait;
    byId('wait-line').hidden = !wait;
    if (wait) {
      byId('typical-wait').textContent = wait.kind === 'RANGE'
        ? T.waitRange.replace('{0}', wait.fromMinutes).replace('{1}', wait.toMinutes)
        : (wait.kind === 'FEW_MINUTES' ? T.waitFew : T.waitOver);
    }
  }

  Baari.stream(root.dataset.stream, render, function (state) {
    byId('conn').hidden = state === 'live';
  });
})();

// Rotating QR (PLAN §9.3): a link is accepted for about two minutes, so fetch the next one every 20 s.
(function () {
  const join = document.getElementById('join');
  if (!join) {
    return;
  }
  const url = document.getElementById('join-url');
  const qr = document.getElementById('join-qr');
  let shownWindow = String(join.dataset.window);
  async function refresh() {
    try {
      const answer = await Baari.request(join.dataset.src);
      if (answer.ok) {
        const link = answer.data;
        url.textContent = join.dataset.base + link.path;
        // A new window means a new code: ask for the image again (the window in the URL defeats caches).
        if (String(link.window) !== shownWindow) {
          shownWindow = String(link.window);
          qr.src = join.dataset.qr + '&w=' + encodeURIComponent(shownWindow);
        }
      }
    } catch (e) {
      // offline for a moment: keep the current link and try again on the next tick
    }
  }
  setInterval(refresh, 20000);
})();
