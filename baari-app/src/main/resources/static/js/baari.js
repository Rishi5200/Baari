/* Shared helpers for the live pages (token, console, TV). Plain JavaScript, no framework, and only
   features that a phone from 2017 has. */
(function () {
  'use strict';
  const ANSWER_MS = 15000;      // give up on a request after this long
  const FIRST_MS = 8000;        // a stream that works says something at once
  const SILENT_MS = 75000;      // and then at least once a minute (SseHub)
  const LOOK_MS = 5000;
  const ASK_AGAIN_MS = 15000;

  /**
   * fetch() with a time limit: on a bad line a request can hang for minutes. Resolves to
   * { ok, status, data }, where data is the parsed JSON or null; rejects if no answer came.
   */
  function request(url, options) {
    const abort = window.AbortController ? new AbortController() : null;
    const settings = Object.assign({ cache: 'no-store' }, abort ? { signal: abort.signal } : null, options);
    return new Promise(function (resolve, reject) {
      const timer = setTimeout(function () {
        reject(new Error('no answer'));
        if (abort) { abort.abort(); }
      }, ANSWER_MS);
      fetch(url, settings).then(function (response) {
        return response.text().then(function (text) {
          let data = null;
          try { data = text ? JSON.parse(text) : null; } catch (e) { /* an error page of the proxy */ }
          resolve({ ok: response.ok, status: response.status, data: data });
        });
      }).catch(reject).then(function () { clearTimeout(timer); });
    });
  }

  /**
   * Opens a Server-Sent Events stream and calls onSnapshot(object) for every "snapshot" event.
   * Snapshots are complete state, so after a dropped connection the next snapshot makes the page
   * correct again; there is nothing to merge. EventSource reconnects by itself while the server is
   * unreachable; if the server answered with an error (the connection is CLOSED for good) we try
   * again after a few seconds. onState('live' | 'offline') drives the "reconnecting" banner.
   *
   * Some networks never deliver a stream, and some let it die without telling the browser. So when
   * the stream is broken or silent for too long, the page asks for the same snapshot with a plain
   * request (…/stream → …/snapshot) about every 15 s, until the stream speaks again (ADR 0028).
   */
  function stream(url, onSnapshot, onState) {
    const plainUrl = url.replace('/stream', '/snapshot');
    let source = null;
    let retry = null;
    let heard = Date.now();     // when the stream last said something (or was opened)
    let spoke = false;          // whether it ever did since it was opened
    let broken = !window.EventSource;
    let asked = 0;              // when the last plain request was sent

    function open() {
      clearTimeout(retry);
      if (!window.EventSource) { return; }
      if (source) { source.close(); }
      heard = Date.now();
      spoke = false;
      const opened = new EventSource(url);
      source = opened;
      opened.addEventListener('snapshot', function (event) {
        heard = Date.now();
        spoke = true;
        broken = false;
        onState('live');
        onSnapshot(JSON.parse(event.data));
      });
      opened.onerror = function () {
        if (opened !== source) { return; }
        broken = true;
        look(); // the banner shows only if the plain request fails too
        if (opened.readyState === EventSource.CLOSED) { retry = setTimeout(open, 5000); }
      };
    }

    function ask() {
      asked = Date.now();
      request(plainUrl).then(function (answer) {
        if (!answer.ok || !answer.data) { throw new Error('refused'); }
        if (spoke && heard > asked) { return; } // the stream was faster, and is newer
        onState('live');
        onSnapshot(answer.data);
        if (spoke) { open(); } // the server is there but the stream went silent: a dead connection
      }).catch(function () { onState('offline'); });
    }

    function look() {
      const now = Date.now();
      const silent = now - heard > (spoke ? SILENT_MS : FIRST_MS);
      if (!document.hidden && (broken || silent) && now - asked > ASK_AGAIN_MS) { ask(); }
    }

    // The phone woke up or the network came back: don't wait for the browser's own back-off.
    window.addEventListener('online', open);
    document.addEventListener('visibilitychange', function () {
      if (document.hidden) { return; }
      if (!source || source.readyState !== EventSource.OPEN) { open(); }
      look();
    });
    open();
    look();
    setInterval(look, LOOK_MS);
  }

  /** Builds an element. Text always goes in through textContent, never innerHTML: names are user input. */
  function el(tag, className, text) {
    const node = document.createElement(tag);
    if (className) { node.className = className; }
    if (text !== undefined && text !== null) { node.textContent = text; }
    return node;
  }

  /** Changes a text, with a small movement (app.css) if it really is a different one. */
  function show(node, text) {
    if (node.textContent === String(text)) { return; }
    node.textContent = text;
    node.classList.remove('changed');
    void node.offsetWidth; // makes the browser notice the removal, so that the animation starts again
    node.classList.add('changed');
  }

  window.Baari = { request: request, stream: stream, el: el, show: show };
})();
