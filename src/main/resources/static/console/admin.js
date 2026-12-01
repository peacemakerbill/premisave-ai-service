/* The administrator drawer (provider, keys, behaviour, audit) and the service explorer. Loaded after app.js. */
(function () {
  'use strict';
  var C = window.Console;
  var h = C.h, api = C.api, S = C.S;

  var PROVIDERS = [
    { id: 'ANTHROPIC', slug: 'anthropic', label: 'Claude', by: 'Anthropic' },
    { id: 'DEEPSEEK', slug: 'deepseek', label: 'DeepSeek', by: 'DeepSeek' },
    { id: 'OPENAI', slug: 'openai', label: 'ChatGPT', by: 'OpenAI' }
  ];

  var SRC = { DATABASE: ['db', 'Saved here'], ENV: ['', '.env'], DEFAULT: ['', 'Default'] };

  function srcBadge(f) {
    var s = SRC[f.source] || ['', String(f.source || '')];
    return h('span', { class: 'src ' + s[0], text: s[1] });
  }

  function put(key, value) { return api('PUT', '/admin/ai/settings/' + key, { value: value }); }
  function reset(key) { return api('DELETE', '/admin/ai/settings/' + key); }
  function refreshStatus() { return C.loadStatus().then(C.renderBadges); }

  /** One setting as a labelled control with its own Save and Reset. [onChange] gets the new view of the setting. */
  function fieldRow(f, onChange) {
    var wrap = h('div', { class: 'field' });
    function draw(cur) {
      wrap.textContent = '';
      f = cur;
      wrap.appendChild(h('div', { class: 'lab' }, [f.label, srcBadge(f), f.envName ? h('span', { class: 'src', text: f.envName }) : null]));
      var control;
      var save;
      if (f.kind === 'switch') {
        control = h('input', { type: 'checkbox', 'aria-label': f.label });
        control.checked = String(f.value) === 'true';
        control.addEventListener('change', function () {
          put(f.key, control.checked ? 'true' : 'false').then(function (v) { draw(v); onChange && onChange(v); C.toast('Saved'); }).catch(function (e) { control.checked = !control.checked; C.fail(e); });
        });
        wrap.appendChild(h('label', { class: 'switch' }, [control, h('span', { text: control.checked ? 'On' : 'Off' })]));
      } else if (f.kind === 'choice') {
        control = h('select', { 'aria-label': f.label }, (f.choices || []).map(function (c) { return h('option', { value: c, text: c }); }));
        control.value = f.value;
        control.addEventListener('change', function () {
          put(f.key, control.value).then(function (v) { draw(v); onChange && onChange(v); C.toast('Saved'); }).catch(C.fail);
        });
        wrap.appendChild(control);
      } else {
        var secret = f.kind === 'secret';
        control = f.kind === 'long_text'
          ? h('textarea', { rows: '4', 'aria-label': f.label, spellcheck: 'false' })
          : h('input', { type: secret ? 'password' : 'text', 'aria-label': f.label, autocomplete: 'off', spellcheck: 'false', placeholder: secret ? (f.hasValue ? f.value + '  (type a new key to replace it)' : 'Paste the key') : '' });
        if (!secret) control.value = f.value || '';
        save = h('button', { text: 'Save', onclick: function () {
          var v = control.value.trim();
          var p = v === '' && f.kind !== 'text' && f.kind !== 'long_text' ? reset(f.key) : put(f.key, v);
          if (secret && !v) { C.toast('Type a key first.', true); return; }
          p.then(function (nv) { draw(nv); onChange && onChange(nv); C.toast('Saved'); }).catch(C.fail);
        } });
        wrap.appendChild(h('div', { class: 'row' }, [control, save]));
      }
      if (f.warning) wrap.appendChild(h('div', { class: 'result bad', text: f.warning }));
      var hint = [f.description];
      if (f.overridden) hint.push('Saved here, so it wins over .env.');
      wrap.appendChild(h('div', { class: 'hint' }, [hint.join(' '), ' ',
        f.overridden ? h('button', { class: 'ghost', text: 'Reset to .env', onclick: function () {
          reset(f.key).then(function (nv) { draw(nv); onChange && onChange(nv); C.toast('Back to .env'); }).catch(C.fail);
        } }) : null]));
    }
    draw(f);
    return wrap;
  }

  /* ---------- provider tab ---------- */
  function providerTab(box, settings, onChange) {
    var byKey = {};
    settings.forEach(function (s) { byKey[s.key] = s; });
    var editing = null;
    PROVIDERS.forEach(function (p) { if (S.status && S.status.provider === p.id) editing = p.id; });
    editing = editing || 'ANTHROPIC';

    function draw() {
      box.textContent = '';
      var active = byKey['ai.provider'].value;
      var cards = h('div', { class: 'cards3' });
      PROVIDERS.forEach(function (p) {
        var key = byKey['ai.' + p.slug + '.api-key'];
        var model = byKey['ai.' + p.slug + '.model'];
        cards.appendChild(h('div', { class: 'pcard' + (editing === p.id ? ' on' : '') + (active === p.id ? ' live' : ''), tabindex: '0', role: 'button', 'aria-pressed': editing === p.id ? 'true' : 'false',
          onclick: function () { editing = p.id; draw(); },
          onkeydown: function (e) { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); editing = p.id; draw(); } } }, [
          h('h4', {}, [h('span', { class: 'radio' }), p.label]),
          h('span', { class: 'fine', text: 'by ' + p.by }),
          h('span', { class: 'state ' + (key.hasValue ? 'ok' : 'no'), text: key.hasValue ? 'Key set' : 'No key' }),
          h('span', { class: 'fine mono', text: model.value || '' }),
          active === p.id ? h('span', { class: 'state ok', text: 'Answering now' }) : null
        ]));
      });
      box.appendChild(cards);

      var p = PROVIDERS.filter(function (x) { return x.id === editing; })[0];
      var keyDef = byKey['ai.' + p.slug + '.api-key'];
      var modelDef = byKey['ai.' + p.slug + '.model'];
      var urlDef = byKey['ai.' + p.slug + '.base-url'];

      if (active !== p.id) {
        box.appendChild(h('div', { class: 'field' }, [h('button', { class: 'primary', text: 'Use ' + p.label + ' for answers', onclick: function () {
          put('ai.provider', p.id).then(function (v) { byKey[v.key] = v; settings.forEach(function (s, i) { if (s.key === v.key) settings[i] = v; }); onChange(); draw(); C.toast(p.label + ' is now answering'); }).catch(C.fail);
        } })]));
      }

      function sync(nv) { byKey[nv.key] = nv; settings.forEach(function (s, i) { if (s.key === nv.key) settings[i] = nv; }); onChange(); }
      var keyRow = fieldRow(keyDef, function (nv) { sync(nv); draw(); });
      var modelRow = fieldRow(modelDef, sync);
      var urlRow = fieldRow(urlDef, sync);
      box.appendChild(keyRow);
      box.appendChild(modelRow);

      var result = h('div');
      var typedKey = function () { var i = keyRow.querySelector('input[type=password]'); return i ? i.value.trim() : ''; };
      var typedModel = function () { var i = modelRow.querySelector('input[type=text]'); return i ? i.value.trim() : ''; };
      var list = h('datalist', { id: 'models-list' });
      var mi = modelRow.querySelector('input[type=text]');
      if (mi) mi.setAttribute('list', 'models-list');
      box.appendChild(list);
      var actions = h('div', { class: 'field' }, [h('div', { class: 'row' }, [
        h('button', { text: 'Load models', onclick: function (e) {
          e.target.disabled = true;
          api('POST', '/admin/ai/models', { provider: p.id, apiKey: typedKey() || undefined }).then(function (d) {
            list.textContent = '';
            (d.models || []).forEach(function (m) { list.appendChild(h('option', { value: m })); });
            result.className = 'result ' + (d.error ? 'bad' : 'ok');
            result.textContent = d.error ? d.error : (d.models || []).length + ' models found. Click the model box to pick one.';
          }).catch(C.fail).then(function () { e.target.disabled = false; });
        } }),
        h('button', { text: 'Test connection', onclick: function (e) {
          e.target.disabled = true;
          result.className = 'result';
          result.textContent = 'Testing…';
          api('POST', '/admin/ai/test', { provider: p.id, apiKey: typedKey() || undefined, model: typedModel() || undefined }).then(function (d) {
            result.className = 'result ' + (d.ok ? 'ok' : 'bad');
            result.textContent = d.ok ? 'It works. ' + d.model + ' answered "' + (d.reply || '') + '" in ' + d.millis + ' ms.' : (d.error || 'It did not answer.');
          }).catch(C.fail).then(function () { e.target.disabled = false; });
        } })
      ]), result]);
      box.appendChild(actions);
      box.appendChild(urlRow);
      box.appendChild(fieldRow(byKey['ai.fallback'], sync));
      box.appendChild(h('p', { class: 'fine', text: 'Keys are saved encrypted. They are never shown again, only the last few characters. You can also set them in the .env file; a key saved here wins over .env until you reset it.' }));
    }
    draw();
  }

  /* ---------- the other settings tabs ---------- */
  function groupTab(box, settings, group, onChange) {
    box.textContent = '';
    settings.filter(function (s) { return s.group === group; }).forEach(function (s) { box.appendChild(fieldRow(s, onChange)); });
  }

  /* ---------- the test email ---------- */
  function mailTest(box) {
    var result = h('div', { class: 'result', role: 'status' });
    var to = h('input', { type: 'text', placeholder: 'Your own address, or another', 'aria-label': 'Send the test email to' });
    box.appendChild(h('div', { class: 'field' }, [
      h('label', { text: 'Test email' }),
      h('div', { class: 'fine', text: 'Sends the Premisave AI email template to an address, so a wrong mail login shows up here and not in the middle of a chat.' }),
      h('div', { class: 'row' }, [to, h('button', { text: 'Send test email', onclick: function (e) {
        e.target.disabled = true;
        result.className = 'result';
        result.textContent = 'Sending…';
        var body = to.value.trim() ? { to: to.value.trim() } : {};
        api('POST', '/admin/ai/email/test', body).then(function (d) {
          result.className = 'result ' + (d.ok ? 'ok' : 'bad');
          result.textContent = d.ok ? 'Sent to ' + d.to + '. Check the inbox (and spam).' : (d.error || 'It could not be sent.');
        }).catch(C.fail).then(function () { e.target.disabled = false; });
      } })]),
      result
    ]));
  }

  /* ---------- audit tab ---------- */
  function auditTab(box) {
    box.textContent = '';
    var who = h('input', { type: 'search', placeholder: 'Filter by user id (optional)', 'aria-label': 'User id' });
    var go = h('button', { class: 'primary', text: 'Show', onclick: load });
    var stats = h('div', { class: 'stats' });
    var table = h('div');
    box.appendChild(stats);
    box.appendChild(h('div', { class: 'toolbar' }, [who, go]));
    box.appendChild(table);
    api('GET', '/admin/ai/stats').then(function (s) {
      [['Chats', s.conversations], ['Messages', s.messages], ['Audit entries', s.auditEntries], ['Endpoints known', s.catalogEndpoints]].forEach(function (x) {
        stats.appendChild(h('div', { class: 'stat' }, [h('b', { text: String(x[1]) }), h('span', { text: x[0] })]));
      });
    }).catch(C.fail);
    function load() {
      table.textContent = 'Loading…';
      api('GET', '/admin/ai/audit?limit=150' + (who.value.trim() ? '&userId=' + encodeURIComponent(who.value.trim()) : '')).then(function (list) {
        table.textContent = '';
        if (!list.length) { table.appendChild(h('p', { class: 'fine', text: 'Nothing recorded yet.' })); return; }
        var t = h('table', { class: 'grid' }, [h('thead', {}, [h('tr', {}, ['When', 'Who', 'What', 'Risk', 'Result', 'Approved by'].map(function (x) { return h('th', { text: x }); }))])]);
        var tb = h('tbody');
        list.forEach(function (a) {
          tb.appendChild(h('tr', {}, [
            h('td', { text: C.fmtTime(a.createdAt) }),
            h('td', { class: 'mono', text: a.email || a.userId || '' }),
            h('td', {}, [h('span', { class: 'method ' + (a.method || ''), text: a.method || '' }), ' ', h('span', { class: 'mono', text: (a.service ? a.service : '') + (a.path ? ' ' + a.path : '') }), a.summary ? h('div', { class: 'fine', text: C.clip(a.summary, 140) }) : null]),
            h('td', { text: a.risk || '' }),
            h('td', {}, [h('span', { class: 'pill ' + (a.ok ? 'done' : 'error'), text: a.ok ? 'ok' : 'failed' }), a.status ? ' ' + a.status : '', a.error ? h('div', { class: 'fine', text: C.clip(a.error, 120) }) : null]),
            h('td', { text: a.approvedBy || '' })
          ]));
        });
        t.appendChild(tb);
        table.appendChild(t);
      }).catch(function (e) { table.textContent = ''; C.fail(e); });
    }
    who.addEventListener('keydown', function (e) { if (e.key === 'Enter') load(); });
    load();
  }

  /* ---------- the admin dialog ---------- */
  C.openAdmin = function () {
    api('GET', '/admin/ai/settings').then(function (settings) {
      var tabs = h('div', { class: 'subtabs', role: 'tablist' });
      var m = C.modal({ title: 'Premisave AI settings', big: true, tabs: tabs, footer: false, focus: false, onClose: function () { refreshStatus(); } });
      var names = ['Provider and keys', 'Behaviour', 'Tools and safety', 'Audit trail'];
      var buttons = [];
      function show(i) {
        buttons.forEach(function (b, k) { b.classList.toggle('on', k === i); b.setAttribute('aria-selected', k === i ? 'true' : 'false'); });
        m.body.textContent = '';
        var box = h('div');
        m.body.appendChild(box);
        if (i === 0) providerTab(box, settings, function () { /* status refreshes when the dialog closes */ });
        else if (i === 1) groupTab(box, settings, 'Behaviour', function () {});
        else if (i === 2) { groupTab(box, settings, 'Tools and safety', function () {}); mailTest(box); }
        else auditTab(box);
      }
      names.forEach(function (n, i) {
        var b = h('button', { class: 'subtab', role: 'tab', text: n, onclick: function () { show(i); } });
        buttons.push(b);
        tabs.appendChild(b);
      });
      show(0);
    }).catch(C.fail);
  };

  /* ---------- the service explorer, for everyone ---------- */
  C.openCatalog = function () {
    var st = S.status || { services: [] };
    var m = C.modal({ title: 'Services Premisave AI can reach', big: true, focus: false });
    var health = {};
    var grid = h('table', { class: 'grid' });
    function drawServices() {
      grid.textContent = '';
      grid.appendChild(h('thead', {}, [h('tr', {}, ['Service', 'What it covers', 'Endpoints', 'Status'].map(function (x) { return h('th', { text: x }); }))]));
      var tb = h('tbody');
      (st.services || []).forEach(function (s) {
        var hs = health[s.id];
        tb.appendChild(h('tr', {}, [
          h('td', { class: 'mono', text: s.id }),
          h('td', { text: C.clip(s.summary || '', 140) }),
          h('td', { text: String(s.endpoints) }),
          h('td', {}, [s.reachable ? (hs ? h('span', { class: 'pill ' + (hs.up ? 'done' : 'error'), text: hs.up ? 'up' : 'down' }) : h('span', { class: 'pill', text: 'not checked' })) : h('span', { class: 'pill', text: 'needs ' + (s.id === 'developer' ? 'developer token' : 'account token') })])
        ]));
      });
      grid.appendChild(tb);
    }
    drawServices();
    var checkBtn = h('button', { text: 'Check which are up', onclick: function () {
      checkBtn.disabled = true;
      checkBtn.textContent = 'Checking…';
      api('GET', '/api/ai/services/health').then(function (list) {
        list.forEach(function (x) { health[x.id] = x; });
        drawServices();
      }).catch(C.fail).then(function () { checkBtn.disabled = false; checkBtn.textContent = 'Check which are up'; });
    } });
    var tools = [checkBtn];
    if (st.me && st.me.admin) {
      tools.push(h('button', { text: 'Reload catalogue', onclick: function () {
        api('POST', '/admin/ai/catalog/reload', {}).then(function (d) { C.toast(d.endpoints + ' endpoints loaded'); return C.loadStatus(); }).then(function (s) { st = s; drawServices(); }).catch(C.fail);
      } }));
    }
    m.body.appendChild(h('div', { class: 'toolbar' }, tools));
    m.body.appendChild(grid);

    m.body.appendChild(h('h4', { text: 'Find an endpoint' }));
    var q = h('input', { type: 'search', placeholder: 'What do you want to do? For example send money', 'aria-label': 'Search endpoints' });
    var svc = h('select', { 'aria-label': 'Service' }, [h('option', { value: '', text: 'Any service' })].concat((st.services || []).map(function (s) { return h('option', { value: s.id, text: s.id }); })));
    var meth = h('select', { 'aria-label': 'Method' }, [h('option', { value: '', text: 'Any method' })].concat(['GET', 'POST', 'PUT', 'PATCH', 'DELETE'].map(function (x) { return h('option', { value: x, text: x }); })));
    var out = h('div');
    var timer = null;
    function search() {
      var qs = '/api/ai/catalog/search?query=' + encodeURIComponent(q.value.trim()) + '&service=' + encodeURIComponent(svc.value) + '&method=' + encodeURIComponent(meth.value) + '&limit=40';
      api('GET', qs).then(function (list) {
        out.textContent = '';
        if (!list.length) { out.appendChild(h('p', { class: 'fine', text: 'Nothing matched.' })); return; }
        var t = h('table', { class: 'grid' }, [h('thead', {}, [h('tr', {}, ['', 'Path', 'What it does'].map(function (x) { return h('th', { text: x }); }))])]);
        var tb = h('tbody');
        list.forEach(function (e) {
          tb.appendChild(h('tr', {}, [
            h('td', {}, [h('span', { class: 'method ' + e.method, text: e.method })]),
            h('td', { class: 'mono', text: e.service + ' ' + e.path }),
            h('td', { text: C.clip(e.summary || '', 120) })
          ]));
        });
        t.appendChild(tb);
        out.appendChild(t);
      }).catch(C.fail);
    }
    [q, svc, meth].forEach(function (el) { el.addEventListener(el === q ? 'input' : 'change', function () { clearTimeout(timer); timer = setTimeout(search, 220); }); });
    m.body.appendChild(h('div', { class: 'toolbar' }, [q, svc, meth]));
    m.body.appendChild(out);
    search();
  };
})();
