/* The staff queue console. Draws the board from the staff stream and sends every button press to
   the staff REST API; all rules (who may do what, which transition is legal) are on the server. */
(function () {
  'use strict';
  const root = document.getElementById('console');
  const T = window.BAARI_T;
  const api = root.dataset.api;
  const queueId = root.dataset.queueId;
  const csrfToken = document.querySelector('meta[name=csrf-token]').content;
  const csrfHeader = document.querySelector('meta[name=csrf-header]').content;
  const byId = function (id) { return document.getElementById(id); };
  const el = Baari.el;

  let board = null;
  // Predicted start per waiting token id. Only the stream carries it; the plain board fetch after a
  // button press does not, so the last value stays until the next stream snapshot.
  let estimates = {};
  let openMenu = null; // id of the token whose "more" menu is open; the board is redrawn under it
  let toastTimer = null;
  let callBusy = false; // a call-next is on its way, or was pressed a moment ago
  const CALL_PAUSE_MS = 1500;
  let sending = 0; // requests on their way; app.css shows a line at the top while there are any
  const shownIn = {}; // the token ids each list showed last, to point out the new ones

  // --- talking to the server ---

  function toast(message) {
    const box = byId('toast');
    box.textContent = message;
    box.hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { box.hidden = true; }, 6000);
  }

  /** POSTs JSON with the CSRF token. Resolves to the parsed body; rejects with the ProblemDetail. */
  async function post(path, body, extraHeaders) {
    const headers = Object.assign({ 'Content-Type': 'application/json' }, extraHeaders);
    headers[csrfHeader] = csrfToken;
    root.classList.toggle('sending', ++sending > 0);
    try {
      const answer = await Baari.request(api + path, {
        method: 'POST',
        headers: headers,
        body: body === undefined ? undefined : JSON.stringify(body)
      });
      if (!answer.ok) { throw answer.data || { detail: T.error }; }
      return answer.data;
    } finally {
      root.classList.toggle('sending', --sending > 0);
    }
  }

  /** Runs an action; shows the server's message if it is refused; refreshes the board either way. */
  async function act(path, body) {
    try {
      return await post(path, body) || true;
    } catch (problem) {
      toast(problem.detail || T.error);
      return false;
    } finally {
      refresh();
    }
  }

  async function refresh() {
    try {
      const answer = await Baari.request(api + '/queues/' + queueId + '/board');
      if (answer.ok && answer.data) { render(answer.data); }
    } catch (e) { /* the stream banner already says we are offline */ }
  }

  function uuid() {
    if (window.crypto && crypto.randomUUID) { return crypto.randomUUID(); }
    return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, function (c) {
      const r = Math.random() * 16 | 0;
      return (c === 'x' ? r : (r & 0x3 | 0x8)).toString(16);
    });
  }

  // --- drawing ---

  function button(label, className, handler) {
    const b = el('button', className, label);
    b.type = 'button';
    b.addEventListener('click', handler);
    return b;
  }

  function doctorId() {
    const select = byId('doctor');
    return select && select.value ? { doctorId: select.value } : undefined;
  }

  async function noShow(token) {
    try {
      await post('/tokens/' + token.id + '/no-show', {});
    } catch (problem) {
      if (problem.type && problem.type.endsWith('grace-not-elapsed') && window.confirm(T.noShowConfirm)) {
        await act('/tokens/' + token.id + '/no-show', { force: true });
        return;
      }
      toast(problem.detail || T.error);
    }
    refresh();
  }

  function cancel(token) {
    if (window.confirm(T.cancelConfirm)) { act('/tokens/' + token.id + '/cancel'); }
  }

  function prioritySelect(token) {
    const select = el('select', 'priority');
    ['NORMAL', 'PRIORITY', 'EMERGENCY'].forEach(function (p) {
      const option = el('option', null, T.priority[p]);
      option.value = p;
      option.selected = p === token.priority;
      select.appendChild(option);
    });
    select.addEventListener('blur', function () { if (board) { render(board); } });
    select.addEventListener('change', function () {
      select.blur();
      act('/tokens/' + token.id + '/priority', { priority: select.value });
    });
    return select;
  }

  /** The rarely needed actions of a token, behind a "⋯" button so that the row stays calm. */
  function moreMenu(token, withPriority) {
    const menu = el('details', 'menu more');
    const summary = el('summary', null, '⋯');
    summary.setAttribute('aria-label', T.more + ': ' + token.displayCode);
    menu.appendChild(summary);
    const panel = el('div', 'menu-panel');
    if (withPriority) {
      const label = el('label', null, T.changePriority);
      label.appendChild(prioritySelect(token));
      panel.appendChild(label);
    }
    panel.appendChild(button(T.cancel, '', function () { cancel(token); }));
    menu.appendChild(panel);
    menu.open = openMenu === token.id;
    summary.addEventListener('click', function () { openMenu = menu.open ? null : token.id; closeMenus(menu); });
    return menu;
  }

  function closeMenus(except) {
    document.querySelectorAll('.more[open]').forEach(function (m) { if (m !== except) { m.open = false; } });
  }

  function row(token, actions) {
    const li = el('li', 'token ' + token.priority.toLowerCase());
    li.appendChild(el('strong', 'code', token.displayCode));

    const person = el('span', 'person');
    person.appendChild(el('span', 'name', token.patientName));
    if (token.priority !== 'NORMAL') { person.appendChild(el('span', 'badge', T.priority[token.priority])); }
    const details = [T.visit[token.visitType] || ''];
    if (token.phoneLast4) { details.push('···' + token.phoneLast4); }
    const estimate = token.status === 'WAITING' && estimates[token.id];
    if (estimate) {
      const time = new Date(estimate.expectedStartAt)
        .toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
      const minutes = Math.round(estimate.waitSeconds / 60);
      details.push(minutes < 1 ? T.expectedSoon : T.expected.replace('{0}', time).replace('{1}', minutes));
    }
    person.appendChild(el('span', 'meta', details.filter(Boolean).join(' · ')));
    li.appendChild(person);

    const box = el('span', 'actions');
    actions.forEach(function (a) { box.appendChild(a); });
    li.appendChild(box);
    return li;
  }

  /** What the person at the desk should do next. A called patient comes first: they are at the door. */
  function nextStep(status) {
    if (status === 'NOT_OPENED') { return T.step.open; }
    if (status === 'CLOSED') { return T.step.closed; }
    const codes = function (tokens) { return tokens.map(function (t) { return t.displayCode; }).join(', '); };
    if (board.called.length) { return T.step.called.replace('{0}', codes(board.called)); }
    if (board.inConsultation.length) { return T.step.consult.replace('{0}', codes(board.inConsultation)); }
    if (board.waiting.length) { return T.step.call.replace('{0}', board.waiting[0].displayCode); }
    return T.step.nobody;
  }

  function fill(listId, tokens, actionsFor) {
    const list = byId(listId);
    // somebody is choosing a priority in this list right now: redrawing would shut the choice in
    // their face. Leaving the select redraws the list with the latest board.
    if (document.activeElement && document.activeElement.matches('select.priority') && list.contains(document.activeElement)) { return; }
    const before = shownIn[listId];
    shownIn[listId] = tokens.map(function (t) { return t.id; });
    list.textContent = '';
    if (!tokens.length) {
      list.appendChild(el('li', 'none', T.empty));
      return;
    }
    tokens.forEach(function (t) {
      const li = row(t, actionsFor(t));
      if (before && before.indexOf(t.id) === -1) { li.classList.add('fresh'); }
      list.appendChild(li);
    });
  }

  function render(next) {
    board = next;
    if (next.estimates) { estimates = next.estimates; }
    const status = board.day ? board.day.status : 'NOT_OPENED';
    byId('day-status').textContent = T.dayStatus[status];
    byId('day-status').className = 'pill ' + status.toLowerCase();
    byId('day-open').hidden = status !== 'NOT_OPENED';
    byId('day-pause').hidden = status !== 'OPEN';
    byId('day-resume').hidden = status !== 'PAUSED';
    byId('day-close').hidden = status !== 'OPEN' && status !== 'PAUSED';
    showCallButton();
    byId('step').textContent = nextStep(status);
    // while somebody is at the door or inside, the green button is theirs; calling on stays possible
    byId('call-next').classList.toggle('secondary', board.called.length + board.inConsultation.length > 0);
    byId('call-next-code').textContent = board.waiting.length ? board.waiting[0].displayCode : '';
    byId('count-waiting').textContent = board.waiting.length;
    byId('count-finished').textContent = board.finished.length;
    byId('noshow').hidden = !board.noShow.length;
    byId('walkin').querySelector('button').disabled = status === 'NOT_OPENED' || status === 'CLOSED';

    fill('list-called', board.called, function (t) {
      return [
        button(T.start, '', function () { act('/tokens/' + t.id + '/start'); }),
        button(T.noShow, 'secondary', function () { noShow(t); }),
        moreMenu(t, false)
      ];
    });
    fill('list-consult', board.inConsultation, function (t) {
      return [button(T.complete, '', function () { act('/tokens/' + t.id + '/complete'); })];
    });
    fill('list-waiting', board.waiting, function (t) {
      return [
        button(T.callThis, 'secondary', function () { act('/tokens/' + t.id + '/call', doctorId()); }),
        moreMenu(t, true)
      ];
    });
    fill('list-noshow', board.noShow, function (t) {
      return [button(T.recall, 'secondary', function () { act('/tokens/' + t.id + '/recall'); })];
    });
    // The newest ones first; a long day would otherwise push everything else off the screen.
    fill('list-finished', board.finished.slice().reverse().slice(0, 15), function (t) {
      return [el('span', 'muted', T.finished[t.status] || t.status)];
    });
  }

  // --- buttons ---

  ['open', 'pause', 'resume', 'close'].forEach(function (name) {
    byId('day-' + name).addEventListener('click', function () {
      if (name === 'close' && !window.confirm(T.closeConfirm)) { return; }
      act('/queues/' + queueId + '/days/today/' + name);
    });
  });

  function showCallButton() {
    const running = board && board.day && board.day.status !== 'CLOSED';
    byId('call-next').disabled = callBusy || !running;
  }

  /**
   * One press calls one patient. The button rests for a moment after each press, so a double click
   * is one press. All tries of a press carry the same key, so when the answer to the first one got
   * lost the server returns the patient it already called instead of calling another.
   */
  async function callNext() {
    if (callBusy) { return; }
    callBusy = true;
    showCallButton();
    const key = { 'Idempotency-Key': uuid() };
    try {
      for (let tries = 1; ; tries++) {
        try {
          await post('/queues/' + queueId + '/call-next', doctorId(), key);
          break;
        } catch (problem) {
          const answered = problem.status !== undefined; // a ProblemDetail: the server said no
          if (answered || tries === 3) {
            toast((answered && problem.detail) || T.error);
            break;
          }
          await new Promise(function (resolve) { setTimeout(resolve, tries * 1000); });
        }
      }
    } finally {
      refresh();
      setTimeout(function () { callBusy = false; showCallButton(); }, CALL_PAUSE_MS);
    }
  }
  byId('call-next').addEventListener('click', callNext);

  // The number to tell the patient, and a slip with a code to follow it on a phone.
  function showGiven(issued, name) {
    const given = byId('given');
    given.querySelector('span').textContent = T.given.replace('{0}', issued.displayCode).replace('{1}', name);
    given.querySelector('a').href = '/t/' + encodeURIComponent(issued.publicCode) + '/slip';
    given.hidden = false;
  }

  byId('walkin').addEventListener('submit', async function (event) {
    event.preventDefault();
    const form = event.target;
    const phone = form.phone.value.trim();
    // The key makes a double click harmless: the server returns the same token for the same key.
    form.dataset.key = form.dataset.key || uuid();
    const name = form.name.value.trim();
    const issued = await act('/queues/' + queueId + '/tokens', {
      name: name,
      phone: phone || null,
      visitType: form.visitType.value,
      priority: form.priority.value,
      idempotencyKey: form.dataset.key
    });
    if (issued) {
      showGiven(issued, name);
      form.reset();
      delete form.dataset.key;
      form.name.focus();
    }
  });

  // a click anywhere else, or Escape, closes an open "more" menu
  document.addEventListener('click', function (event) {
    if (!event.target.closest('.more')) { openMenu = null; closeMenus(null); }
  });

  document.addEventListener('keydown', function (event) {
    const target = event.target;
    if (event.key === 'Escape') { openMenu = null; closeMenus(null); }
    // repeat: the key is being held down, which must not press the button again and again
    if (event.repeat || event.ctrlKey || event.metaKey || event.altKey) { return; }
    if (target instanceof Element && target.matches('input, select, textarea')) { return; }
    if (event.key === 'n' || event.key === 'N') {
      event.preventDefault();
      if (!byId('call-next').disabled) { callNext(); }
    } else if ((event.key === 'c' || event.key === 'C') && board && board.inConsultation.length) {
      event.preventDefault();
      act('/tokens/' + board.inConsultation[0].id + '/complete');
    }
  });

  Baari.stream(root.dataset.stream, render, function (state) {
    byId('conn').hidden = state === 'live';
  });
})();
