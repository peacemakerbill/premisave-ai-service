/* Premisave AI console. Plain ES2020, no libraries. The page signs in with a Premisave token and talks to /api/ai. */
(function () {
  'use strict';

  var $ = function (id) { return document.getElementById(id); };

  function h(tag, props, kids) {
    var el = document.createElement(tag);
    props = props || {};
    Object.keys(props).forEach(function (k) {
      var v = props[k];
      if (v === undefined || v === null || v === false) return;
      if (k === 'class') el.className = v;
      else if (k === 'text') el.textContent = v;
      else if (k === 'html') el.innerHTML = v;
      else if (k.indexOf('on') === 0 && typeof v === 'function') el.addEventListener(k.slice(2), v);
      else el.setAttribute(k, v === true ? '' : v);
    });
    (kids || []).forEach(function (c) {
      if (c === null || c === undefined || c === false) return;
      el.appendChild(typeof c === 'string' ? document.createTextNode(c) : c);
    });
    return el;
  }

  function clip(s, n) { s = String(s == null ? '' : s); return s.length > n ? s.slice(0, n - 1) + '…' : s; }
  function pretty(v) {
    if (v === null || v === undefined) return '';
    if (typeof v === 'string') return v;
    try { return JSON.stringify(v, null, 2); } catch (e) { return String(v); }
  }
  function fmtTime(iso) {
    if (!iso) return '';
    var d = new Date(iso);
    if (isNaN(d)) return '';
    var t = d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
    return d.toDateString() === new Date().toDateString() ? t : d.toLocaleDateString([], { day: 'numeric', month: 'short' }) + ' ' + t;
  }

  function fmtBytes(n) {
    n = Number(n) || 0;
    if (n < 1024) return n + ' B';
    if (n < 1048576) return Math.round(n / 1024) + ' KB';
    return (n / 1048576).toFixed(1) + ' MB';
  }
  var FILE_NAMES = { pdf: 'PDF document', docx: 'Word document', xlsx: 'Excel workbook', csv: 'CSV file', png: 'Chart image', svg: 'Chart image (SVG)', markdown: 'Markdown file', text: 'Text file', json: 'JSON file', html: 'HTML file' };

  /* ---------- storage and theme ---------- */
  function sget(kind, k) { try { return window[kind].getItem(k); } catch (e) { return null; } }
  function sset(kind, k, v) { try { window[kind].setItem(k, v); } catch (e) { /* private mode */ } }
  function sdel(kind, k) { try { window[kind].removeItem(k); } catch (e) { /* private mode */ } }

  function applyTheme(t) {
    if (t === 'light' || t === 'dark') document.documentElement.setAttribute('data-theme', t);
    else document.documentElement.removeAttribute('data-theme');
  }
  function effectiveTheme() {
    var t = document.documentElement.getAttribute('data-theme');
    if (t) return t;
    return window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
  }

  /* ---------- state ---------- */
  var S = {
    token: '', dev: '', status: null,
    convs: [], archived: false, query: '',
    cur: null, byId: {}, since: null,
    files: [], mentions: [], sending: false, editing: null,
    open: {}, pollGen: 0, pollTimer: null,
    prefs: { enterToSend: true, stepsOpen: false, defaultFile: 'auto', emailReceipts: 'follow', instructions: '' },
    popup: { kind: null, items: [], index: 0, start: 0 }
  };
  var tz = '';
  try { tz = Intl.DateTimeFormat().resolvedOptions().timeZone || ''; } catch (e) { tz = ''; }

  /* ---------- toasts, modals ---------- */
  function toast(msg, bad) {
    var t = h('div', { class: 'toast' + (bad ? ' bad' : ''), text: msg });
    $('toasts').appendChild(t);
    setTimeout(function () { t.remove(); }, bad ? 6000 : 2600);
  }
  function fail(e) { toast(e && e.message ? e.message : String(e), true); }

  function modal(opts) {
    var overlay = h('div', { class: 'overlay' });
    var box = h('div', { class: 'modal' + (opts.big ? ' big' : ''), role: 'dialog', 'aria-modal': 'true', 'aria-label': opts.title || 'Dialog' });
    var body = h('div', { class: 'modal-body' });
    var foot = h('div', { class: 'modal-foot' });
    var prevFocus = document.activeElement;
    function close() {
      document.removeEventListener('keydown', onKey, true);
      overlay.remove();
      if (prevFocus && prevFocus.focus) { try { prevFocus.focus(); } catch (e) { /* gone */ } }
      if (opts.onClose) opts.onClose();
    }
    function onKey(e) {
      if (e.key === 'Escape' && overlay === $('modal-root').lastElementChild) { e.stopPropagation(); close(); }
    }
    box.appendChild(h('div', { class: 'modal-head' }, [
      h('h3', { text: opts.title || '' }),
      h('button', { class: 'ghost', 'aria-label': 'Close', text: 'Close', onclick: close })
    ]));
    if (opts.tabs) box.appendChild(opts.tabs);
    box.appendChild(body);
    if (opts.footer !== false) box.appendChild(foot);
    overlay.appendChild(box);
    overlay.addEventListener('mousedown', function (e) { if (e.target === overlay) close(); });
    document.addEventListener('keydown', onKey, true);
    $('modal-root').appendChild(overlay);
    var first = box.querySelector('input,textarea,select');
    if (first && opts.focus !== false) first.focus(); else box.querySelector('button').focus();
    return { el: box, body: body, foot: foot, close: close };
  }

  function confirmBox(title, text, okLabel, danger) {
    return new Promise(function (resolve) {
      var done = false;
      var m = modal({ title: title, onClose: function () { if (!done) resolve(false); } });
      m.body.appendChild(h('p', { text: text }));
      m.foot.appendChild(h('button', { class: 'ghost', text: 'Cancel', onclick: function () { m.close(); } }));
      m.foot.appendChild(h('button', { class: danger ? 'danger' : 'primary', text: okLabel || 'OK', onclick: function () { done = true; m.close(); resolve(true); } }));
    });
  }

  function ask(title, label, value) {
    return new Promise(function (resolve) {
      var done = false;
      var input = h('input', { type: 'text', value: value || '', maxlength: '120', 'aria-label': label });
      var m = modal({ title: title, onClose: function () { if (!done) resolve(null); } });
      m.body.appendChild(h('label', { text: label }, [input]));
      function ok() { done = true; m.close(); resolve(input.value.trim()); }
      input.addEventListener('keydown', function (e) { if (e.key === 'Enter') { e.preventDefault(); ok(); } });
      m.foot.appendChild(h('button', { class: 'ghost', text: 'Cancel', onclick: function () { m.close(); } }));
      m.foot.appendChild(h('button', { class: 'primary', text: 'Save', onclick: ok }));
    });
  }

  function menuAt(anchor, items) {
    document.querySelectorAll('.menu-pop').forEach(function (n) { n.remove(); });
    var r = anchor.getBoundingClientRect();
    var pop = h('div', { class: 'menu-pop', role: 'menu' });
    items.forEach(function (it) {
      pop.appendChild(h('button', { class: it.bad ? 'bad' : '', role: 'menuitem', text: it.label, onclick: function () { pop.remove(); it.run(); } }));
    });
    document.body.appendChild(pop);
    pop.style.top = Math.min(r.bottom + 4, window.innerHeight - pop.offsetHeight - 8) + 'px';
    pop.style.left = Math.max(8, Math.min(r.right - pop.offsetWidth, window.innerWidth - pop.offsetWidth - 8)) + 'px';
    setTimeout(function () {
      document.addEventListener('click', function off() { pop.remove(); document.removeEventListener('click', off); });
    }, 0);
  }

  /* ---------- talking to the service ---------- */
  function authHeaders() {
    var hd = { 'Accept': 'application/json' };
    if (tz) hd['X-Timezone'] = tz;
    if (S.token) hd['Authorization'] = 'Bearer ' + S.token;
    if (S.dev) hd['X-Developer-Token'] = S.dev;
    return hd;
  }

  function api(method, path, body) {
    var headers = authHeaders();
    var init = { method: method, headers: headers };
    if (typeof FormData !== 'undefined' && body instanceof FormData) {
      init.body = body;
    } else if (body !== undefined) {
      headers['Content-Type'] = 'application/json';
      init.body = JSON.stringify(body);
    }
    return fetch(path, init).then(function (res) {
      return res.text().then(function (t) {
        var j = null;
        try { j = t ? JSON.parse(t) : null; } catch (e) { j = null; }
        if (res.status === 401 && S.token) {
          signOut('Your session ended. Sign in again.');
          throw new Error('Signed out');
        }
        if (!res.ok || (j && j.success === false)) {
          throw new Error((j && j.message) || ('The request failed (' + res.status + ').'));
        }
        return j ? j.data : null;
      });
    }, function () {
      throw new Error('Cannot reach the AI service. Check your connection.');
    });
  }

  function download(path, filename) {
    return fetch(path, { headers: authHeaders() }).then(function (res) {
      if (!res.ok) throw new Error('The download failed (' + res.status + ').');
      return res.blob();
    }).then(function (blob) {
      var url = URL.createObjectURL(blob);
      var a = h('a', { href: url, download: filename || 'download' });
      document.body.appendChild(a);
      a.click();
      a.remove();
      setTimeout(function () { URL.revokeObjectURL(url); }, 5000);
    });
  }

  /* ---------- sign in ---------- */
  var mode = 'account';

  function showSignin(message) {
    $('app').hidden = true;
    $('signin').hidden = false;
    var err = $('signin-error');
    err.hidden = !message;
    err.textContent = message || '';
  }

  function setMode(m) {
    mode = m;
    document.querySelectorAll('.tab').forEach(function (t) {
      var on = t.getAttribute('data-mode') === m;
      t.classList.toggle('on', on);
      t.setAttribute('aria-selected', on ? 'true' : 'false');
    });
    $('signin-credentials').hidden = m === 'token';
    $('signin-token').hidden = m !== 'token';
    $('signin-dev').hidden = m === 'developer';
    $('si-email').required = m !== 'token';
    $('si-password').required = m !== 'token';
  }

  function findToken(o, depth) {
    if (!o || typeof o !== 'object' || depth > 4) return '';
    var keys = Object.keys(o);
    for (var i = 0; i < keys.length; i++) {
      var v = o[keys[i]];
      if (/^(token|accesstoken|access_token|jwt|idtoken|authtoken)$/i.test(keys[i]) && typeof v === 'string' && v.split('.').length === 3) return v;
    }
    for (var j = 0; j < keys.length; j++) {
      var r = findToken(o[keys[j]], depth + 1);
      if (r) return r;
    }
    return '';
  }

  function persist(keep) {
    var data = JSON.stringify({ token: S.token, dev: S.dev });
    sdel('localStorage', 'pai.session');
    sdel('sessionStorage', 'pai.session');
    sset(keep ? 'localStorage' : 'sessionStorage', 'pai.session', data);
  }

  function submitSignin(e) {
    e.preventDefault();
    var err = $('signin-error');
    err.hidden = true;
    var go = $('signin-go');
    go.disabled = true;
    go.textContent = 'Signing in…';
    var done = function () { go.disabled = false; go.textContent = 'Sign in'; };
    var keep = $('si-keep').checked;

    function enter(token, dev) {
      S.token = token;
      S.dev = dev;
      return loadStatus().then(function () {
        persist(keep);
        $('si-password').value = '';
        showApp();
      });
    }

    var chain;
    if (mode === 'token') {
      var t = $('si-token').value.trim().replace(/^Bearer\s+/i, '');
      if (!t) { err.textContent = 'Paste a token first.'; err.hidden = false; done(); return; }
      chain = enter(t, $('si-devtoken').value.trim().replace(/^Bearer\s+/i, ''));
    } else {
      var email = $('si-email').value.trim();
      var body = mode === 'developer' ? { email: email, username: email, password: $('si-password').value } : { email: email, password: $('si-password').value };
      chain = fetch('/api/ai/auth/' + (mode === 'developer' ? 'developer-signin' : 'signin'), {
        method: 'POST', headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' }, body: JSON.stringify(body)
      }).then(function (res) {
        return res.text().then(function (txt) {
          var j = null;
          try { j = JSON.parse(txt); } catch (x) { j = null; }
          var token = findToken(j, 0);
          if (!res.ok || !token) {
            throw new Error((j && j.message) || (res.ok ? 'Signed in, but no token came back. Paste a token instead.' : 'Sign in failed (' + res.status + ').'));
          }
          return enter(token, mode === 'account' ? $('si-devtoken').value.trim().replace(/^Bearer\s+/i, '') : '');
        });
      });
    }
    chain.then(done, function (x) {
      S.token = ''; S.dev = '';
      err.textContent = x && x.message ? x.message : 'Sign in failed.';
      err.hidden = false;
      done();
    });
  }

  function signOut(message) {
    stopPolling();
    S.token = ''; S.dev = ''; S.status = null; S.cur = null; S.byId = {}; S.convs = []; S.open = {};
    S.prefs = { enterToSend: true, stepsOpen: false, defaultFile: 'auto', emailReceipts: 'follow', instructions: '' };
    sdel('localStorage', 'pai.session');
    sdel('sessionStorage', 'pai.session');
    $('thread').textContent = '';
    document.querySelectorAll('.overlay').forEach(function (n) { n.remove(); });
    showSignin(message || '');
  }

  /* ---------- status and shell ---------- */
  function loadStatus() {
    return api('GET', '/api/ai/status').then(function (s) { S.status = s; return s; });
  }

  var STARTERS = [
    { t: 'My wallet', x: 'What is my wallet balance? Show my last five transactions.' },
    { t: 'Make a PDF report', x: 'Make a PDF report of my listings with their status.' },
    { t: 'Send an email', x: 'Write a short email to  asking for an update, and send it after I approve.' },
    { t: 'Move money', x: 'Send KES 500 from my wallet to ' },
    { t: 'What can you reach?', x: 'List the services you can reach and what each one covers.' },
    { t: 'Find something', x: 'Find my unpaid rent and tell me who owes what.' }
  ];

  function showApp() {
    $('signin').hidden = true;
    $('app').hidden = false;
    var me = S.status.me || {};
    $('who').textContent = '';
    $('who').appendChild(h('b', { text: me.email || me.userId || 'Signed in' }));
    $('who').appendChild(document.createElement('br'));
    $('who').appendChild(document.createTextNode((me.kind === 'DEVELOPER' ? 'Developer account' : 'Premisave account') + (me.role ? ' · ' + me.role : '') + (me.developerConnected && me.kind !== 'DEVELOPER' ? ' · developer connected' : '')));
    $('btn-admin').hidden = !me.admin;
    // The service list, its addresses and its health are for administrators only.
    $('btn-catalog').hidden = !me.admin;
    var st = $('starters');
    st.textContent = '';
    STARTERS.forEach(function (s) {
      st.appendChild(h('button', { class: 'starter', onclick: function () { $('input').value = s.x; resizeInput(); $('input').focus(); } }, [h('b', { text: s.t }), clip(s.x, 70)]));
    });
    renderBadges();
    // The person's settings come first, so the first chat already follows them (for example, steps open).
    loadPrefs().then(function () {
      loadConvs();
      var m = /[#&]c=([\w-]+)/.exec(location.hash);
      if (m) openConv(m[1]); else newChat();
    });
  }

  function renderBadges() {
    var s = S.status;
    var rb = $('run-badge');
    if (S.cur && S.cur.running) { rb.hidden = false; rb.textContent = 'Working'; rb.className = 'badge run'; }
    else if (S.cur && S.cur.waitingApproval) { rb.hidden = false; rb.textContent = 'Waiting for you'; rb.className = 'badge run wait'; }
    else rb.hidden = true;

    var n = $('notice');
    var text = '', bad = false;
    if (s && !s.enabled) { text = 'Premisave AI is turned off by an administrator.'; bad = true; }
    else if (s && !s.ready) {
      text = s.me && s.me.admin ? 'No API key is set yet. Open Admin, choose Claude, DeepSeek or OpenAI, and add a key.' : 'Premisave AI is not set up yet. Ask an administrator to add an API key.';
      bad = true;
    } else if (S.cur && S.cur.runError && S.cur.runState === 'ERROR') { text = S.cur.runError; bad = true; }
    n.hidden = !text;
    n.textContent = text;
    n.classList.toggle('bad', bad);
  }

  /* ---------- conversation list ---------- */
  function loadConvs() {
    var q = '/api/ai/conversations?archived=' + S.archived + '&limit=80' + (S.query ? '&query=' + encodeURIComponent(S.query) : '');
    return api('GET', q).then(function (list) { S.convs = list || []; renderList(); }).catch(fail);
  }

  function upsertConv(c) {
    if (!c || S.archived !== !!c.archived) return;
    var found = false;
    S.convs = S.convs.map(function (x) { if (x.id === c.id) { found = true; return c; } return x; });
    if (!found && !S.query) S.convs.unshift(c);
    renderList();
  }

  function renderList() {
    var ul = $('chat-list');
    ul.textContent = '';
    var list = S.convs.slice().sort(function (a, b) {
      if (!!a.pinned !== !!b.pinned) return a.pinned ? -1 : 1;
      return String(b.updatedAt).localeCompare(String(a.updatedAt));
    });
    if (!list.length) {
      ul.appendChild(h('li', { class: 'list-empty', text: S.query ? 'No chats match.' : S.archived ? 'Nothing archived.' : 'No chats yet. Ask something.' }));
      return;
    }
    list.forEach(function (c) {
      var dot = c.running ? h('span', { class: 'dot', title: 'Working' }) : c.waitingApproval ? h('span', { class: 'dot wait', title: 'Waiting for you' }) : c.runState === 'ERROR' ? h('span', { class: 'dot err', title: 'Failed' }) : null;
      var item = h('button', { class: 'chat-item' + (S.cur && S.cur.id === c.id ? ' on' : ''), onclick: function () { openConv(c.id); } }, [
        h('span', { class: 't' }, [dot, (c.pinned ? 'Pinned · ' : '') + (c.title || 'New chat')]),
        h('span', { class: 'p', text: c.preview || fmtTime(c.updatedAt) })
      ]);
      var kebab = h('button', { class: 'kebab', 'aria-label': 'Chat options', text: '…', onclick: function (e) {
        e.stopPropagation();
        menuAt(kebab, [
          { label: c.pinned ? 'Unpin' : 'Pin', run: function () { patchConv(c.id, { pinned: !c.pinned }); } },
          { label: 'Rename', run: function () { renameConv(c); } },
          { label: c.archived ? 'Unarchive' : 'Archive', run: function () { patchConv(c.id, { archived: !c.archived }); } },
          { label: 'Delete', bad: true, run: function () { deleteConv(c); } }
        ]);
      } });
      ul.appendChild(h('li', { class: 'chat-row' }, [item, kebab]));
    });
  }

  function patchConv(id, body) {
    api('PATCH', '/api/ai/conversations/' + id, body).then(function (c) {
      if (S.cur && S.cur.id === id) { S.cur = c; renderAll(); }
      if (body.archived !== undefined && S.cur && S.cur.id === id) newChat();
      loadConvs();
    }).catch(fail);
  }
  function renameConv(c) {
    ask('Rename chat', 'Title', c.title).then(function (t) { if (t) patchConv(c.id, { title: t }); });
  }
  function deleteConv(c) {
    confirmBox('Delete this chat?', 'The chat and its messages are removed. Reports it wrote are kept.', 'Delete', true).then(function (yes) {
      if (!yes) return;
      api('DELETE', '/api/ai/conversations/' + c.id).then(function () {
        if (S.cur && S.cur.id === c.id) newChat();
        loadConvs();
      }).catch(fail);
    });
  }

  /* ---------- opening and creating chats ---------- */
  function setHash(id) {
    try { history.replaceState(null, '', id ? '#c=' + id : location.pathname + location.search); } catch (e) { /* ignore */ }
  }

  function closeSide() { $('sidebar').classList.remove('open'); $('scrim').hidden = true; }

  function newChat() {
    stopPolling();
    S.cur = null; S.byId = {}; S.since = null; S.editing = null;
    S.files = []; S.mentions = [];
    renderAttached();
    setHash(null);
    renderAll();
    renderList();
    closeSide();
    $('input').focus();
  }

  function openConv(id) {
    stopPolling();
    S.editing = null;
    return api('GET', '/api/ai/conversations/' + id + '/messages').then(function (d) {
      S.cur = d.conversation;
      S.byId = {};
      d.messages.forEach(function (m) { S.byId[m.id] = m; });
      S.since = d.serverTime;
      setHash(id);
      renderAll();
      renderList();
      scrollBottom(true);
      closeSide();
      continuePolling();
    }).catch(function (e) { fail(e); newChat(); });
  }

  /** Fetches everything again, which is how a deleted message disappears after an edit or a retry. */
  function reload() {
    if (!S.cur) return Promise.resolve();
    var id = S.cur.id;
    return api('GET', '/api/ai/conversations/' + id + '/messages').then(function (d) {
      if (!S.cur || S.cur.id !== id) return;
      S.cur = d.conversation;
      S.byId = {};
      d.messages.forEach(function (m) { S.byId[m.id] = m; });
      S.since = d.serverTime;
      renderAll();
      upsertConv(d.conversation);
    }).catch(fail);
  }

  /* ---------- following a run ---------- */
  function stopPolling() { S.pollGen++; if (S.pollTimer) { clearTimeout(S.pollTimer); S.pollTimer = null; } }

  function continuePolling() {
    if (!S.cur || !(S.cur.running || S.cur.waitingApproval)) return;
    var gen = ++S.pollGen;
    var id = S.cur.id;
    // Quick while the model is writing, so words appear almost as they are written. Slow while it waits for a yes.
    var wait = S.cur.running ? 500 : 4000;
    S.pollTimer = setTimeout(function () {
      if (gen !== S.pollGen) return;
      api('GET', '/api/ai/conversations/' + id + '/messages?since=' + encodeURIComponent(S.since || '')).then(function (d) {
        if (gen !== S.pollGen || !S.cur || S.cur.id !== id) return;
        S.since = d.serverTime;
        d.messages.forEach(function (m) { S.byId[m.id] = m; });
        S.cur = d.conversation;
        renderAll();
        upsertConv(d.conversation);
        if (S.cur.running || S.cur.waitingApproval) continuePolling();
        else { reload().then(loadConvs); }
      }, function () {
        if (gen === S.pollGen) { S.pollTimer = setTimeout(function () { S.pollGen = gen - 1; continuePolling(); }, 3000); }
      });
    }, wait);
  }

  function startPolling() { stopPolling(); continuePolling(); }

  function mergeMessages(list) { list.forEach(function (m) { S.byId[m.id] = m; }); }

  /* ---------- drawing the thread ---------- */
  var drawn = {};

  function scrollBottom(force) {
    var sc = $('scroller');
    if (force || sc.scrollHeight - sc.scrollTop - sc.clientHeight < 140) {
      sc.scrollTop = sc.scrollHeight;
    }
  }

  function renderAll() {
    $('chat-title').textContent = S.cur ? (S.cur.title || 'New chat') : 'New chat';
    renderBadges();
    renderThread();
    var running = !!(S.cur && S.cur.running);
    $('btn-send').hidden = running;
    $('btn-stop').hidden = !running;
    $('btn-send').disabled = S.sending;
    document.querySelectorAll('.chat-item').forEach(function () { /* list highlight is redrawn by renderList */ });
  }

  function orderedMessages() {
    return Object.keys(S.byId).map(function (k) { return S.byId[k]; })
      .filter(function (m) { return m.role === 'user' || m.role === 'assistant'; })
      .sort(function (a, b) { return (a.seq || 0) - (b.seq || 0); });
  }

  function renderThread() {
    var list = orderedMessages();
    var thread = $('thread');
    var sc = $('scroller');
    var stick = sc.scrollHeight - sc.scrollTop - sc.clientHeight < 140;
    $('empty').hidden = list.length > 0;
    var busy = !!(S.cur && S.cur.running);
    var lastUser = null, last = list.length ? list[list.length - 1] : null;
    list.forEach(function (m) { if (m.role === 'user') lastUser = m; });
    var keep = {};
    var nodes = [];
    var fold = foldSteps(list);
    list.forEach(function (m) {
      var ctx = { busy: busy, last: last && last.id === m.id, lastUser: lastUser && lastUser.id === m.id, editing: S.editing === m.id };
      var steps = fold[m.id];
      var sig = JSON.stringify([m.updatedAt, m.status, m.error, m.feedback, (m.content || '').length, m.editedAt,
        (m.toolCalls || []).map(function (t) { return [t.id, t.status, t.result, (t.details || []).length]; }),
        (steps || []).map(function (x) { return [x.c.id, x.c.status, x.c.result]; }), ctx]);
      var rec = drawn[m.id];
      if (!rec || rec.sig !== sig) rec = drawn[m.id] = { sig: sig, node: buildMessage(m, ctx, steps) };
      keep[m.id] = true;
      nodes.push(rec.node);
    });
    Object.keys(drawn).forEach(function (id) { if (!keep[id]) delete drawn[id]; });
    Array.prototype.slice.call(thread.children).forEach(function (n) { if (nodes.indexOf(n) < 0) n.remove(); });
    var cur = thread.firstChild;
    nodes.forEach(function (n) {
      if (cur === n) cur = cur.nextSibling; else thread.insertBefore(n, cur);
    });
    var w = $('working');
    if (!w) {
      w = h('div', { id: 'working', class: 'working' }, [h('span', { class: 'dots' }, [h('i'), h('i'), h('i')]), h('span', { text: 'Working…' })]);
      thread.parentNode.appendChild(w);
    }
    w.hidden = !busy;
    if (stick || busy) scrollBottom(true);
  }

  function mentionNodes(text, mentions) {
    var spots = [];
    (mentions || []).forEach(function (m) {
      var tag = '@' + m.label;
      var i = text.indexOf(tag);
      if (i >= 0) spots.push({ i: i, len: tag.length });
    });
    spots.sort(function (a, b) { return a.i - b.i; });
    var out = [], pos = 0;
    spots.forEach(function (s) {
      if (s.i < pos) return;
      if (s.i > pos) out.push(text.slice(pos, s.i));
      out.push(h('span', { class: 'mention', text: text.slice(s.i, s.i + s.len) }));
      pos = s.i + s.len;
    });
    if (pos < text.length) out.push(text.slice(pos));
    return out;
  }

  function act(label, fn, on) { return h('button', { class: 'act' + (on ? ' on' : ''), text: label, onclick: fn }); }

  function buildMessage(m, ctx, steps) {
    return m.role === 'user' ? buildUser(m, ctx) : buildAssistant(m, ctx, steps);
  }

  /* One model call makes one assistant message, so a single question can run through several of them. This gathers the
     finished steps of every run of assistant messages into the first message of the run, so the whole turn shows one group
     that opens and closes, as the steps do in Claude's own chat. Steps that wait for a yes stay with their own message. */
  function foldSteps(list) {
    var out = {}, run = null;
    list.forEach(function (m) {
      if (m.role !== 'assistant') { run = null; return; }
      var own = (m.toolCalls || []).filter(function (c) { return c.status !== 'PENDING_APPROVAL'; }).map(function (c) { return { c: c, m: m }; });
      if (!run) { run = own; out[m.id] = run; } else { Array.prototype.push.apply(run, own); out[m.id] = []; }
    });
    return out;
  }

  function buildUser(m, ctx) {
    var bubble;
    if (ctx.editing) {
      var ta = h('textarea', { rows: '3', 'aria-label': 'Edit your message' });
      ta.value = m.content || '';
      bubble = h('div', { class: 'bubble' }, [h('div', { class: 'edit-box' }, [ta, h('div', { class: 'row' }, [
        h('button', { text: 'Cancel', onclick: function () { S.editing = null; renderThread(); } }),
        h('button', { class: 'p', text: 'Save and ask again', onclick: function () {
          var t = ta.value.trim();
          if (!t) return;
          api('PUT', '/api/ai/conversations/' + S.cur.id + '/messages/' + m.id, { text: t }).then(function (c) {
            S.editing = null; S.cur = c; return reload();
          }).then(function () { startPolling(); }).catch(fail);
        } })
      ])])]);
      setTimeout(function () { ta.focus(); }, 0);
    } else {
      var inner = mentionNodes(m.content || '', m.mentions);
      (m.attachments || []).forEach(function (a) { inner.push(h('div', { class: 'fchip', text: (/^image\//.test(a.contentType) ? 'Picture · ' : 'File · ') + a.name })); });
      bubble = h('div', { class: 'bubble' }, inner);
    }
    var meta = h('div', { class: 'meta' }, [fmtTime(m.createdAt) + (m.editedAt ? ' · edited' : '')]);
    if (ctx.lastUser && !ctx.busy && !ctx.editing) meta.appendChild(act('Edit', function () { S.editing = m.id; renderThread(); }));
    var col = h('div', { class: 'bubble-col' }, [bubble, meta]);
    col.style.maxWidth = 'min(680px, 88%)';
    return h('div', { class: 'msg user', 'data-id': m.id }, [col]);
  }

  var STATUS_TEXT = { PENDING_APPROVAL: 'Needs approval', APPROVED: 'Approved', RUNNING: 'Running', DONE: 'Done', ERROR: 'Failed', DENIED: 'Declined' };
  var RISK_WORD = { MONEY: 'money', EMAIL: 'email', DELETE: 'delete', WRITE: 'change' };
  var RISK_NOTE = {
    MONEY: 'This moves money. Check the amount and who receives it.',
    EMAIL: 'This sends an email from the Premisave mail account.',
    DELETE: 'This deletes data and cannot be undone.',
    WRITE: 'This changes data.'
  };

  function decide(m, decisions) {
    return api('POST', '/api/ai/conversations/' + S.cur.id + '/messages/' + m.id + '/decisions', { decisions: decisions }).then(function (msg) {
      S.byId[msg.id] = msg;
      return reload();
    }).then(function () { startPolling(); }).catch(function (e) { fail(e); reload(); });
  }

  /* The steps of a turn in one row that opens and closes. Closed it says what happened in a line (and what is happening now
     while a step runs). Open it lists every step as its full card, with the whole description. */
  function stepsGroup(steps, key) {
    var calls = steps.map(function (x) { return x.c; });
    var running = calls.filter(function (c) { return c.status === 'RUNNING' || c.status === 'APPROVED'; });
    var failed = calls.filter(function (c) { return c.status === 'ERROR'; }).length;
    var declined = calls.filter(function (c) { return c.status === 'DENIED'; }).length;
    var busy = running.length > 0;
    var title = busy ? (running[running.length - 1].title || 'Working on it') + '…'
      : [calls.length === 1 ? '1 step' : calls.length + ' steps', failed ? failed + ' failed' : '', declined ? declined + ' declined' : ''].filter(Boolean).join(', ');
    var counts = {}, order = [];
    calls.forEach(function (c) {
      var t = c.title || 'Working on it';
      if (!counts[t]) { counts[t] = 0; order.push(t); }
      counts[t]++;
    });
    var outline = order.map(function (t) { return counts[t] > 1 ? t + ' (' + counts[t] + ' times)' : t; }).join(' · ');
    var d = h('details', { class: 'steps' + (failed ? ' failed' : '') + (busy ? ' busy' : ''), 'data-id': key });
    var openByDefault = !!S.prefs.stepsOpen;
    if (key in S.open ? S.open[key] : openByDefault) d.setAttribute('open', '');
    d.addEventListener('toggle', function () { if (key in S.open || d.open !== openByDefault) S.open[key] = d.open; });
    d.appendChild(h('summary', {}, [
      busy ? h('span', { class: 'spin' }) : h('span', { class: 'mark', text: failed ? '!' : '✓' }),
      h('span', { class: 'steps-text' }, [h('b', { text: title }), h('span', { class: 'steps-outline', text: outline })]),
      h('span', { class: 'chev', 'aria-hidden': 'true' })
    ]));
    var body = h('div', { class: 'steps-body' });
    steps.forEach(function (x) { body.appendChild(toolCard(x.c, x.m, true)); });
    d.appendChild(body);
    return d;
  }

  function toolCard(c, m, inGroup) {
    var pending = c.status === 'PENDING_APPROVAL';
    var risk = String(c.risk || '');
    var money = risk === 'MONEY';
    var d = h('details', { class: 'tool' + (pending ? ' pending' : '') + (money ? ' money' : ''), 'data-id': c.id });
    // Inside the group a card is open until the person closes it, so its description shows in full.
    if (pending || (inGroup ? S.open[c.id] !== false : S.open[c.id])) d.setAttribute('open', '');
    d.addEventListener('toggle', function () { S.open[c.id] = d.open; });
    var head = h('summary', {}, [
      c.status === 'RUNNING' ? h('span', { class: 'spin' }) : null,
      h('span', { class: 'what', text: c.title || 'Working on it' }),
      /^(WRITE|MONEY|DELETE|EMAIL)$/.test(risk) ? h('span', { class: 'pill ' + risk.toLowerCase(), text: RISK_WORD[risk] }) : null,
      h('span', { class: 'pill ' + String(c.status || '').toLowerCase(), text: STATUS_TEXT[c.status] || c.status })
    ]);
    d.appendChild(head);
    var body = h('div', { class: 'tool-body' });
    var facts = pending ? (c.details || []) : [];
    if (facts.length) {
      var list = h('div', { class: 'facts' });
      facts.forEach(function (f) { list.appendChild(h('div', { class: 'fact' }, [h('span', { class: 'k', text: f.label + ': ' }), h('span', { class: 'v', text: f.value })])); });
      body.appendChild(list);
    }
    if (!pending && c.result && c.status !== 'RUNNING') body.appendChild(h('div', { class: 'fine', text: c.result }));
    if (body.childNodes.length) d.appendChild(body);
    if (pending) {
      var row = h('div', { class: 'row' }, [
        h('button', { class: 'yes', text: money ? 'Approve and send money' : 'Approve', onclick: function () { decide(m, (function () { var o = {}; o[c.id] = true; return o; })()); } }),
        h('button', { class: 'no', text: 'Decline', onclick: function () { decide(m, (function () { var o = {}; o[c.id] = false; return o; })()); } })
      ]);
      d.appendChild(h('div', { class: 'approve' }, [
        RISK_NOTE[risk] ? h('div', { class: 'fine', text: RISK_NOTE[risk] }) : null,
        row
      ]));
    }
    return d;
  }

  function reportCard(c) {
    var o = c.report;
    if (!o || !o.id) return null;
    return h('div', { class: 'report-card' }, [
      h('div', { class: 'info' }, [h('b', { text: o.title || o.filename || 'Report' }), h('span', { text: (FILE_NAMES[o.format] || o.format || '') + (o.filename ? ' · ' + o.filename : '') + (o.size ? ' · ' + fmtBytes(o.size) : '') })]),
      h('button', { text: 'View', onclick: function () { openReport(o.id); } }),
      h('button', { class: 'p', text: 'Download', onclick: function () { download('/api/ai/reports/' + o.id + '/download', o.filename).catch(fail); } })
    ]);
  }

  function buildAssistant(m, ctx, steps) {
    var calls = m.toolCalls || [];
    var pend = calls.filter(function (c) { return c.status === 'PENDING_APPROVAL'; });
    if (!steps) steps = calls.filter(function (c) { return c.status !== 'PENDING_APPROVAL'; }).map(function (c) { return { c: c, m: m }; });
    // A message whose steps were folded into an earlier one of its turn has nothing left to show.
    if (!(m.content || '').trim() && !(m.error || m.status === 'error') && !pend.length && !steps.length && !calls.some(function (c) { return c.report; })) {
      return h('div', { class: 'msg gone', 'data-id': m.id });
    }
    var bubble = h('div', { class: 'bubble' });
    if ((m.content || '').trim()) bubble.appendChild(h('div', { class: 'md', html: window.Md.render(m.content) }));
    if (steps.length || pend.length) {
      var wrap = h('div', { class: 'tools' });
      if (steps.length) wrap.appendChild(stepsGroup(steps, 'g:' + m.id));
      pend.forEach(function (c) { wrap.appendChild(toolCard(c, m)); });
      if (pend.length > 1) {
        var all = function (yes) { var o = {}; pend.forEach(function (c) { o[c.id] = yes; }); decide(m, o); };
        wrap.appendChild(h('div', { class: 'all-bar' }, [pend.length + ' waiting',
          h('button', { class: 'ghost', text: 'Decline all', onclick: function () { all(false); } }),
          h('button', { class: 'primary', text: 'Approve all', onclick: function () { all(true); } })]));
      }
      bubble.appendChild(wrap);
    }
    calls.forEach(function (c) {
      if (c.report) {
        var rc = reportCard(c);
        if (rc) bubble.appendChild(h('div', { class: 'tools' }, [rc]));
      }
    });
    if (m.error || m.status === 'error') bubble.appendChild(h('div', { class: 'err-card', text: m.error || 'Something went wrong.' }));
    var meta = h('div', { class: 'meta' }, [fmtTime(m.createdAt)]);
    // An answer that is still being written is not copied or rated yet.
    var writing = m.status === 'running' && !calls.length;
    if ((m.content || '').trim() && !writing) meta.appendChild(act('Copy', function () {
      try { navigator.clipboard.writeText(m.content).then(function () { toast('Copied'); }, function () { toast('Copy failed', true); }); } catch (e) { toast('Copy failed', true); }
    }));
    // Only an answer in words is rated. A message that holds nothing but steps has nothing to rate.
    if ((m.content || '').trim() && !writing) {
      meta.appendChild(act('Helpful', function () { sendFeedback(m, m.feedback === 'UP' ? '' : 'UP'); }, m.feedback === 'UP'));
      meta.appendChild(act('Not helpful', function () { sendFeedback(m, m.feedback === 'DOWN' ? '' : 'DOWN'); }, m.feedback === 'DOWN'));
    }
    if (ctx.last && !ctx.busy) meta.appendChild(act('Ask again', regenerate));
    bubble.appendChild(meta);
    return h('div', { class: 'msg assistant', 'data-id': m.id }, [h('img', { class: 'avatar', src: 'icon.svg', alt: '' }), bubble]);
  }

  function sendFeedback(m, value) {
    api('PUT', '/api/ai/conversations/' + S.cur.id + '/messages/' + m.id + '/feedback', { value: value }).then(function (msg) {
      S.byId[msg.id] = msg; renderThread();
    }).catch(fail);
  }

  function regenerate() {
    if (!S.cur) return;
    api('POST', '/api/ai/conversations/' + S.cur.id + '/regenerate', {}).then(function (c) { S.cur = c; return reload(); }).then(startPolling).catch(fail);
  }

  function stopRun() {
    if (!S.cur) return;
    api('POST', '/api/ai/conversations/' + S.cur.id + '/stop', {}).then(function (c) { S.cur = c; renderAll(); startPolling(); toast('Stopping'); }).catch(fail);
  }

  /* ---------- composer ---------- */
  function resizeInput() {
    var i = $('input');
    i.style.height = 'auto';
    i.style.height = Math.min(i.scrollHeight, 200) + 'px';
  }

  function renderAttached() {
    var box = $('attached');
    box.textContent = '';
    S.files.forEach(function (f, idx) {
      box.appendChild(h('span', { class: 'fchip' }, [(f.image ? 'Picture · ' : 'File · ') + clip(f.name, 28),
        h('button', { 'aria-label': 'Remove ' + f.name, text: '×', onclick: function () { S.files.splice(idx, 1); renderAttached(); } })]));
    });
  }

  function upload(files) {
    Array.prototype.slice.call(files).forEach(function (file) {
      if (S.files.length >= 6) { toast('Up to 6 files in one message.', true); return; }
      var fd = new FormData();
      fd.append('file', file);
      toast('Uploading ' + clip(file.name, 30));
      api('POST', '/api/ai/attachments', fd).then(function (a) { S.files.push(a); renderAttached(); }).catch(fail);
    });
  }

  var COMMANDS = [
    { c: '/new', d: 'Start a new chat' },
    { c: '/stop', d: 'Stop the agent' },
    { c: '/retry', d: 'Ask the last question again' },
    { c: '/services', d: 'See the services I can reach' },
    { c: '/reports', d: 'Open the reports I wrote' },
    { c: '/help', d: 'What you can type here' }
  ];

  function handleSlash(text) {
    var m = /^\/(\w+)\s*$/.exec(text);
    if (!m) return false;
    var cmd = m[1].toLowerCase();
    var known = true;
    if (cmd === 'new') newChat();
    else if (cmd === 'stop') stopRun();
    else if (cmd === 'retry') regenerate();
    else if (cmd === 'services' && window.Console.openCatalog) { if (S.status && S.status.me && S.status.me.admin) window.Console.openCatalog(); else toast('Only administrators can open that.', true); }
    else if (cmd === 'reports') openReports();
    else if (cmd === 'help') openHelp();
    else if (cmd === 'admin' && S.status && S.status.me && S.status.me.admin) window.Console.openAdmin();
    else known = false;
    if (known) { $('input').value = ''; resizeInput(); hidePopup(); }
    return known;
  }

  function send() {
    if (S.sending) return;
    var input = $('input');
    var text = input.value.trim();
    if (handleSlash(text)) return;
    if (!text && !S.files.length) return;
    if (S.cur && S.cur.running) { toast('Still working. Press Stop first.', true); return; }
    S.sending = true;
    $('btn-send').disabled = true;
    var body = {
      conversationId: S.cur ? S.cur.id : null,
      text: text,
      attachmentIds: S.files.map(function (f) { return f.id; }),
      mentions: S.mentions.filter(function (m) { return text.indexOf('@' + m.label) >= 0; })
    };
    api('POST', '/api/ai/chat', body).then(function (d) {
      input.value = '';
      resizeInput();
      S.files = []; S.mentions = [];
      renderAttached();
      var fresh = !S.cur;
      S.cur = d.conversation;
      if (fresh) { S.byId = {}; S.since = null; }
      var from = new Date(Date.parse(d.message.createdAt) - 1500).toISOString();
      if (!S.since || S.since > from) S.since = from;
      mergeMessages([d.message]);
      setHash(S.cur.id);
      upsertConv(S.cur);
      renderAll();
      scrollBottom(true);
      startPolling();
    }).catch(fail).then(function () { S.sending = false; $('btn-send').disabled = false; input.focus(); });
  }

  /* ---------- the @ and / popup ---------- */
  function hidePopup() { S.popup.kind = null; $('popup').hidden = true; }

  function showPopup(kind, items, start) {
    S.popup = { kind: kind, items: items, index: 0, start: start };
    var p = $('popup');
    p.textContent = '';
    if (!items.length) { p.hidden = true; return; }
    items.forEach(function (it, i) {
      var ic = h('span', { class: 'ic' }, [it.picture ? h('img', { src: it.picture, alt: '', referrerpolicy: 'no-referrer' }) : (it.badge || '@')]);
      var opt = h('button', { class: 'opt' + (i === 0 ? ' on' : ''), role: 'option', 'data-i': String(i), onmousedown: function (e) { e.preventDefault(); choose(i); } }, [
        ic, h('span', {}, [h('span', { class: 'lab', text: it.label }), it.sub ? h('span', { class: 'sub', text: it.sub }) : null]),
        it.kind ? h('span', { class: 'kind', text: it.kind }) : null
      ]);
      p.appendChild(opt);
    });
    p.hidden = false;
  }

  function moveSelection(d) {
    var n = S.popup.items.length;
    if (!n) return;
    S.popup.index = (S.popup.index + d + n) % n;
    $('popup').querySelectorAll('.opt').forEach(function (o, i) {
      o.classList.toggle('on', i === S.popup.index);
      if (i === S.popup.index) o.scrollIntoView({ block: 'nearest' });
    });
  }

  function choose(i) {
    var it = S.popup.items[i];
    if (!it) return;
    var input = $('input');
    var caret = input.selectionStart;
    var before = input.value.slice(0, S.popup.start);
    var after = input.value.slice(caret);
    if (S.popup.kind === 'mention') {
      input.value = before + '@' + it.label + ' ' + after;
      var pos = (before + '@' + it.label + ' ').length;
      input.setSelectionRange(pos, pos);
      if (!S.mentions.some(function (m) { return m.kind === it.kind.toUpperCase() && m.id === it.id; })) {
        S.mentions.push({ kind: it.kind.toUpperCase(), id: it.id, label: it.label, email: it.email || null });
      }
    } else {
      input.value = it.label + ' ' + after;
      input.setSelectionRange(it.label.length + 1, it.label.length + 1);
    }
    hidePopup();
    resizeInput();
    input.focus();
  }

  var mentionTimer = null, mentionSeq = 0;
  function onInput() {
    resizeInput();
    var input = $('input');
    var upto = input.value.slice(0, input.selectionStart);
    var slash = /^\/(\w*)$/.exec(upto);
    if (slash) {
      var items = COMMANDS.filter(function (c) { return c.c.indexOf('/' + slash[1].toLowerCase()) === 0; }).map(function (c) { return { label: c.c, sub: c.d, badge: '/', kind: 'command' }; });
      showPopup('command', items, 0);
      return;
    }
    var m = /(^|\s)@([^\s@]{0,30})$/.exec(upto);
    if (!m) { hidePopup(); return; }
    var start = m.index + m[1].length;
    var q = m[2];
    clearTimeout(mentionTimer);
    mentionTimer = setTimeout(function () {
      var seq = ++mentionSeq;
      api('GET', '/api/ai/mentions?query=' + encodeURIComponent(q)).then(function (list) {
        if (seq !== mentionSeq || document.activeElement !== input) return;
        var items = (list || []).map(function (x) {
          var kind = String(x.kind || '').toLowerCase();
          return { id: x.id, label: x.label || x.email || x.id, sub: x.sub || x.email || '', email: x.email, picture: x.picture && /^https:/.test(x.picture) ? x.picture : null, kind: kind, badge: kind === 'service' ? 'S' : kind === 'report' ? 'R' : (x.label || '?').charAt(0).toUpperCase() };
        });
        showPopup('mention', items, start);
      }).catch(function () { hidePopup(); });
    }, 160);
  }

  function onKeydown(e) {
    var open = !$('popup').hidden && S.popup.kind;
    if (open) {
      if (e.key === 'ArrowDown') { e.preventDefault(); moveSelection(1); return; }
      if (e.key === 'ArrowUp') { e.preventDefault(); moveSelection(-1); return; }
      if (e.key === 'Enter' || e.key === 'Tab') {
        if (!e.shiftKey) { e.preventDefault(); choose(S.popup.index); return; }
      }
      if (e.key === 'Escape') { e.preventDefault(); hidePopup(); return; }
    }
    if (e.key !== 'Enter' || e.isComposing) return;
    // With "Enter sends" on, Enter sends and Shift+Enter starts a line. Off, Enter starts a line and Ctrl or Cmd with Enter sends.
    if (S.prefs.enterToSend ? !e.shiftKey : (e.ctrlKey || e.metaKey)) { e.preventDefault(); send(); }
  }

  /* ---------- the person's own settings, kept on the server ---------- */
  function applyPrefs() {
    var on = S.prefs.enterToSend;
    $('input').setAttribute('placeholder', on ? 'Message Premisave AI. @ to tag, / for commands' : 'Message Premisave AI. Ctrl+Enter to send');
    $('btn-send').setAttribute('title', on ? 'Send (Enter)' : 'Send (Ctrl+Enter)');
  }
  function setPrefs(p) {
    if (p && typeof p === 'object') Object.keys(S.prefs).forEach(function (k) { if (p[k] !== undefined && p[k] !== null) S.prefs[k] = p[k]; });
    applyPrefs();
    return p;
  }
  /** Never fails: a missing or slow settings call leaves the defaults. */
  function loadPrefs() {
    return api('GET', '/api/ai/preferences').then(function (p) { S.prefsInfo = p; setPrefs(p); }, function () { applyPrefs(); });
  }

  /* ---------- reports and help ---------- */
  function parseCsv(text) {
    var rows = [], row = [], cell = '', q = false;
    for (var i = 0; i < text.length; i++) {
      var ch = text[i];
      if (q) {
        if (ch === '"' && text[i + 1] === '"') { cell += '"'; i++; }
        else if (ch === '"') q = false;
        else cell += ch;
      } else if (ch === '"') q = true;
      else if (ch === ',') { row.push(cell); cell = ''; }
      else if (ch === '\n' || ch === '\r') {
        if (ch === '\r' && text[i + 1] === '\n') i++;
        row.push(cell); cell = '';
        if (row.length > 1 || row[0] !== '') rows.push(row);
        row = [];
      } else cell += ch;
    }
    row.push(cell);
    if (row.length > 1 || row[0] !== '') rows.push(row);
    return rows;
  }

  function openReport(id) {
    api('GET', '/api/ai/reports/' + id).then(function (r) {
      var m = modal({ title: r.title || 'Report', big: true });
      var view = h('div', { class: 'report-view' });
      var fmt = String(r.format || '').toLowerCase();
      var content = r.content || '';
      var note = null;
      if (fmt === 'png' && r.imageBase64) {
        view.appendChild(h('img', { class: 'report-img', alt: r.title || 'Chart', src: 'data:image/png;base64,' + r.imageBase64 }));
      } else if (fmt === 'svg') {
        view.appendChild(h('img', { class: 'report-img', alt: r.title || 'Chart', src: 'data:image/svg+xml;base64,' + btoa(unescape(encodeURIComponent(content))) }));
      } else if (fmt === 'markdown' || fmt === 'pdf' || fmt === 'docx' || fmt === 'xlsx') {
        if (fmt !== 'markdown') note = 'This is a preview of the text. Download the ' + (FILE_NAMES[fmt] || 'file').toLowerCase() + ' for the real file.';
        view.appendChild(h('div', { class: 'md', html: window.Md.render(content) }));
      } else if (fmt === 'csv') {
        var rows = parseCsv(content.replace(/^\uFEFF/, '')).slice(0, 500);
        var t = h('table', { class: 'grid' });
        rows.forEach(function (row, i) { t.appendChild(h('tr', {}, row.map(function (c) { return h(i === 0 ? 'th' : 'td', { text: c }); }))); });
        view.appendChild(h('div', { class: 'csv-wrap' }, [t]));
      } else {
        view.appendChild(h('pre', { class: 'raw', text: content }));
        if (fmt === 'html') note = 'This is the HTML source. Download it to open the page.';
      }
      if (note) view.insertBefore(h('p', { class: 'fine', text: note }), view.firstChild);
      m.body.appendChild(view);
      m.foot.appendChild(h('span', { class: 'sp', text: (r.filename || '') + (r.size ? ' · ' + fmtBytes(r.size) : '') }));
      m.foot.appendChild(h('button', { class: 'primary', text: 'Download', onclick: function () { download('/api/ai/reports/' + id + '/download', r.filename).catch(fail); } }));
    }).catch(fail);
  }

  function openReports() {
    api('GET', '/api/ai/reports?limit=100').then(function (list) {
      var m = modal({ title: 'Reports', big: true, focus: false });
      if (!list.length) { m.body.appendChild(h('p', { class: 'fine', text: 'No files yet. Ask Premisave AI to make one, for example "make a PDF report of my listings" or "put my rent roll in an Excel file".' })); return; }
      var t = h('table', { class: 'grid' }, [h('thead', {}, [h('tr', {}, ['Title', 'File', 'Size', 'Written', ''].map(function (x) { return h('th', { text: x }); }))])]);
      var tb = h('tbody');
      list.forEach(function (r) {
        var row = h('tr', {}, [
          h('td', { text: r.title }), h('td', { text: FILE_NAMES[r.format] || r.format }), h('td', { text: r.size ? fmtBytes(r.size) : '' }), h('td', { text: fmtTime(r.createdAt) }),
          h('td', {}, [
            h('button', { class: 'ghost', text: 'View', onclick: function () { openReport(r.id); } }),
            h('button', { class: 'ghost', text: 'Download', onclick: function () { download('/api/ai/reports/' + r.id + '/download', r.filename).catch(fail); } }),
            h('button', { class: 'ghost', text: 'Delete', onclick: function () {
              api('DELETE', '/api/ai/reports/' + r.id).then(function () { row.remove(); }).catch(fail);
            } })
          ])
        ]);
        tb.appendChild(row);
      });
      t.appendChild(tb);
      m.body.appendChild(t);
    }).catch(fail);
  }

  function openHelp() {
    var m = modal({ title: 'What you can type', focus: false });
    var ul = h('ul', { class: 'helplist' });
    COMMANDS.forEach(function (c) { ul.appendChild(h('li', {}, [h('code', { text: c.c }), h('span', { text: c.d })])); });
    ul.appendChild(h('li', {}, [h('code', { text: '@' }), h('span', { text: 'Tag a service, a person or a report so the agent knows what you mean' })]));
    ul.appendChild(h('li', {}, [h('code', { text: '+' }), h('span', { text: 'Attach a picture or a text file. You can also paste or drop one' })]));
    m.body.appendChild(ul);
    m.body.appendChild(h('p', { class: 'fine', text: 'Changes, money and emails always show an approval card first. You decide.' }));
  }

  /* ---------- wiring ---------- */
  function wire() {
    document.querySelectorAll('.tab').forEach(function (t) { t.addEventListener('click', function () { setMode(t.getAttribute('data-mode')); }); });
    $('signin-form').addEventListener('submit', submitSignin);
    $('btn-signout').addEventListener('click', function () { signOut(''); });
    $('btn-theme').addEventListener('click', function () {
      var next = effectiveTheme() === 'dark' ? 'light' : 'dark';
      applyTheme(next);
      sset('localStorage', 'pai.theme', next);
    });
    $('btn-menu').addEventListener('click', function () { $('sidebar').classList.add('open'); $('scrim').hidden = false; });
    $('scrim').addEventListener('click', closeSide);
    $('new-chat').addEventListener('click', newChat);
    $('btn-reports').addEventListener('click', openReports);
    $('btn-settings').addEventListener('click', function () { if (window.Console.openSettings) window.Console.openSettings(); });
    $('btn-catalog').addEventListener('click', function () { if (window.Console.openCatalog) window.Console.openCatalog(); });
    $('btn-admin').addEventListener('click', function () { if (window.Console.openAdmin) window.Console.openAdmin(); });
    var st = null;
    $('chat-search').addEventListener('input', function (e) {
      clearTimeout(st);
      st = setTimeout(function () { S.query = e.target.value.trim(); loadConvs(); }, 250);
    });
    $('tab-active').addEventListener('click', function () { S.archived = false; $('tab-active').classList.add('on'); $('tab-archived').classList.remove('on'); loadConvs(); });
    $('tab-archived').addEventListener('click', function () { S.archived = true; $('tab-archived').classList.add('on'); $('tab-active').classList.remove('on'); loadConvs(); });
    $('chat-title').addEventListener('click', function () { if (S.cur) renameConv(S.cur); });
    $('chat-title').addEventListener('keydown', function (e) { if (e.key === 'Enter' && S.cur) renameConv(S.cur); });
    var input = $('input');
    input.addEventListener('input', onInput);
    input.addEventListener('keydown', onKeydown);
    input.addEventListener('blur', function () { setTimeout(hidePopup, 120); });
    input.addEventListener('paste', function (e) {
      var files = e.clipboardData && e.clipboardData.files;
      if (files && files.length) { e.preventDefault(); upload(files); }
    });
    $('btn-send').addEventListener('click', send);
    $('btn-stop').addEventListener('click', stopRun);
    $('btn-attach').addEventListener('click', function () { $('file').click(); });
    $('file').addEventListener('change', function (e) { upload(e.target.files); e.target.value = ''; });
    var wrap = document.querySelector('.composer-wrap');
    wrap.addEventListener('dragover', function (e) { e.preventDefault(); });
    wrap.addEventListener('drop', function (e) {
      if (e.dataTransfer && e.dataTransfer.files && e.dataTransfer.files.length) { e.preventDefault(); upload(e.dataTransfer.files); }
    });
    document.addEventListener('visibilitychange', function () { if (!document.hidden && S.cur && (S.cur.running || S.cur.waitingApproval)) startPolling(); });
  }

  function boot() {
    var t = sget('localStorage', 'pai.theme');
    if (t) applyTheme(t);
    wire();
    setMode('account');
    var saved = sget('sessionStorage', 'pai.session') || sget('localStorage', 'pai.session');
    var s = null;
    try { s = saved ? JSON.parse(saved) : null; } catch (e) { s = null; }
    if (s && s.token) {
      S.token = s.token; S.dev = s.dev || '';
      loadStatus().then(showApp, function (e) { S.token = ''; S.dev = ''; showSignin(e && e.message !== 'Signed out' ? e.message : ''); });
    } else {
      showSignin('');
    }
  }

  window.Console = {
    S: S, $: $, h: h, api: api, modal: modal, toast: toast, fail: fail, confirmBox: confirmBox, ask: ask, clip: clip, pretty: pretty,
    fmtTime: fmtTime, download: download, loadStatus: loadStatus, renderBadges: renderBadges, openReport: openReport,
    fmtBytes: fmtBytes, setPrefs: setPrefs
  };

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', boot); else boot();
})();
