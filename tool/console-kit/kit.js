/* Premisave console kit. Two pages that every Premisave test console shares:
 *
 *   PremisaveKit.settings(root, cfg)   Admin settings: every setting of a service, its value, where it comes from, and the
 *                                      calls to save it or put it back to the .env value.
 *   PremisaveKit.explorer(root, cfg)   Every request: the requests of the service's Postman collection, listed, editable
 *                                      and sendable with the console's own sign in.
 *
 * Each console passes what only it knows (its addresses, its variables, its signed in accounts). Nothing here depends on the
 * console's own helpers, and the colours come from the console's theme variables, so the pages follow the chosen theme.
 *
 * This file is kept in tool/console-kit/ of the AI service repository and copied into every console by tool/console_sync.py.
 * Do not edit the copy inside a console: change the original and run the tool again.
 */
(function () {
  'use strict';
  if (window.PremisaveKit) return;
  const K = window.PremisaveKit = { version: 1 };

  const CSS = `
.pk{container-type:inline-size;--pk-line:var(--line,#d6d7cd);--pk-panel:var(--panel,#fff);--pk-panel2:var(--panel-2,#f4f4f0);--pk-field:var(--field,#fff);--pk-ink:var(--ink,#1c211e);--pk-ink2:var(--ink-2,#4b564f);--pk-ink3:var(--ink-3,#69736c);--pk-accent:var(--accent,#0b7a43);--pk-accent-ink:var(--accent-ink,#fff);--pk-soft:var(--accent-soft,#dbeadf);--pk-good:var(--good,#0b7a43);--pk-bad:var(--bad,#b3261e);--pk-warn:var(--warn,#8a5a00);--pk-code:var(--code-bg,#f0f0ea);color:var(--pk-ink);font-size:14px;line-height:1.45}
.pk *{box-sizing:border-box}
.pk h2{font-size:18px;margin:0 0 4px}.pk h3{font-size:15px;margin:0}.pk h4{font-size:12px;margin:12px 4px 4px;text-transform:uppercase;letter-spacing:.04em;color:var(--pk-ink3)}
.pk p{margin:0}.pk .sub{color:var(--pk-ink2);margin-bottom:12px;max-width:80ch}
.pk .muted{color:var(--pk-ink3)}.pk .tiny{font-size:12px}.pk .mono,.pk code{font-family:var(--mono,ui-monospace,SFMono-Regular,Menlo,Consolas,monospace);font-size:12.5px}
.pk .card{background:var(--pk-panel);border:1px solid var(--pk-line);border-radius:var(--r,8px);padding:12px;margin-bottom:12px}
.pk .row{display:flex;gap:8px;align-items:center;flex-wrap:wrap}.pk .col{display:flex;flex-direction:column;gap:8px}.pk .grow{flex:1 1 220px;min-width:0}
.pk input,.pk select,.pk textarea{width:100%;font:inherit;color:var(--pk-ink);background:var(--pk-field);border:1px solid var(--pk-line);border-radius:var(--r,6px);padding:7px 9px;min-width:0}
.pk textarea{font-family:var(--mono,ui-monospace,Menlo,Consolas,monospace);font-size:12.5px;min-height:70px;resize:vertical}
.pk input:focus,.pk select:focus,.pk textarea:focus{outline:2px solid var(--pk-accent);outline-offset:0}
.pk input[type=checkbox]{width:auto}
.pk button{font:inherit;cursor:pointer;border:1px solid var(--pk-line);background:var(--pk-panel2);color:var(--pk-ink);border-radius:var(--r,6px);padding:6px 12px;white-space:nowrap}
.pk button:hover{border-color:var(--pk-accent)}.pk button:disabled{opacity:.55;cursor:default}
.pk button.primary{background:var(--pk-accent);color:var(--pk-accent-ink);border-color:var(--pk-accent)}
.pk button.sm{padding:3px 9px;font-size:12.5px}
.pk .chip{display:inline-block;font-size:11.5px;padding:1px 8px;border-radius:99px;border:1px solid var(--pk-line);background:var(--pk-panel2);color:var(--pk-ink2);white-space:nowrap}
.pk .chip.ok{color:var(--pk-good);border-color:var(--pk-good)}.pk .chip.bad{color:var(--pk-bad);border-color:var(--pk-bad)}.pk .chip.warn{color:var(--pk-warn);border-color:var(--pk-warn)}.pk .chip.on{background:var(--pk-soft);color:var(--pk-ink)}
.pk .notice{border:1px solid var(--pk-line);border-left:4px solid var(--pk-accent);background:var(--pk-panel2);border-radius:var(--r,6px);padding:8px 10px;margin-bottom:12px}
.pk .notice.bad{border-left-color:var(--pk-bad)}.pk .notice.warn{border-left-color:var(--pk-warn)}
.pk .method{display:inline-block;min-width:46px;text-align:center;font-weight:700;font-size:11px;padding:1px 5px;border-radius:4px;background:var(--pk-panel2);border:1px solid var(--pk-line)}
.pk .m-GET{color:var(--pk-good)}.pk .m-POST{color:var(--pk-accent)}.pk .m-PUT,.pk .m-PATCH{color:var(--pk-warn)}.pk .m-DELETE{color:var(--pk-bad)}
.pk .set{display:grid;grid-template-columns:minmax(0,1.3fr) minmax(180px,1fr) auto;gap:10px;align-items:start;padding:10px 0;border-top:1px solid var(--pk-line)}
.pk .set:first-child{border-top:0}
.pk .set .lab b{display:block}.pk .set .acts{display:flex;gap:6px;flex-wrap:wrap;justify-content:flex-end}
.pk .tabs{display:flex;gap:6px;flex-wrap:wrap;margin-bottom:10px}.pk .tabs button.on{background:var(--pk-accent);color:var(--pk-accent-ink);border-color:var(--pk-accent)}
.pk .xp{display:grid;grid-template-columns:minmax(240px,330px) minmax(0,1fr);gap:12px;align-items:start}
.pk .xp .list{max-height:72vh;overflow:auto;padding:6px}
.pk .xp .item{display:flex;gap:8px;align-items:center;padding:5px 6px;border-radius:6px;cursor:pointer;font-size:13px}
.pk .xp .item:hover{background:var(--pk-panel2)}.pk .xp .item.on{background:var(--pk-soft)}.pk .xp .item span:last-child{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.pk pre{margin:0;background:var(--pk-code);border:1px solid var(--pk-line);border-radius:var(--r,6px);padding:10px;overflow:auto;max-height:420px;font-size:12.5px;white-space:pre-wrap;word-break:break-word}
.pk .stat{font-weight:700}.pk .s2{color:var(--pk-good)}.pk .s4{color:var(--pk-warn)}.pk .s5{color:var(--pk-bad)}
.pk .vars .row{flex-wrap:nowrap}.pk .vars code{min-width:150px}
.pk-toast{position:fixed;left:50%;bottom:22px;transform:translateX(-50%);z-index:99999;background:#1c211e;color:#fff;padding:9px 14px;border-radius:8px;font:14px/1.3 system-ui,sans-serif;box-shadow:0 6px 24px rgba(0,0,0,.3);max-width:90vw}
.pk-toast.bad{background:#b3261e}
@container (max-width:760px){.pk .xp{grid-template-columns:1fr}.pk .set{grid-template-columns:1fr}.pk .set .acts{justify-content:flex-start}}
`;

  function style() {
    if (document.getElementById('pk-style')) return;
    const s = document.createElement('style');
    s.id = 'pk-style';
    s.textContent = CSS;
    document.head.appendChild(s);
  }

  function h(tag, attrs, ...kids) {
    const el = document.createElement(tag);
    if (attrs) for (const [k, v] of Object.entries(attrs)) {
      if (v === undefined || v === null || v === false) continue;
      if (k === 'class') el.className = v;
      else if (k === 'style' && typeof v === 'object') Object.assign(el.style, v);
      else if (k.startsWith('on') && typeof v === 'function') el.addEventListener(k.slice(2), v);
      else if (k === 'value') el.value = v;
      else if (v === true) el.setAttribute(k, '');
      else el.setAttribute(k, v);
    }
    add(el, kids);
    return el;
  }
  function add(el, kids) {
    for (const c of kids) {
      if (c === null || c === undefined || c === false) continue;
      if (Array.isArray(c)) add(el, c);
      else el.append(c instanceof Node ? c : document.createTextNode(String(c)));
    }
  }
  function clear(el) { el.replaceChildren(); return el; }

  const store = {
    get(k, d) { try { const v = localStorage.getItem(k); return v == null ? d : JSON.parse(v); } catch (e) { return d; } },
    set(k, v) { try { localStorage.setItem(k, JSON.stringify(v)); } catch (e) { /* storage may be blocked */ } }
  };

  let toastTimer = null;
  function toast(msg, bad) {
    document.querySelectorAll('.pk-toast').forEach((n) => n.remove());
    const t = h('div', { class: 'pk-toast' + (bad ? ' bad' : ''), role: 'status' }, msg);
    document.body.appendChild(t);
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => t.remove(), bad ? 6000 : 2600);
  }

  const uid = () => (window.crypto && crypto.randomUUID) ? crypto.randomUUID() : 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => { const r = Math.random() * 16 | 0; return (c === 'x' ? r : (r & 3 | 8)).toString(16); });

  function unwrap(d) { return d && typeof d === 'object' && 'data' in d && ('success' in d || 'message' in d) ? d.data : d; }

  function tokenChoices(cfg) {
    let list = [];
    try { list = (cfg.tokens ? cfg.tokens() : []) || []; } catch (e) { list = []; }
    return list.filter((t) => t && t.token);
  }
  function tokenPicker(cfg, key, preferAdmin) {
    const pasted = h('input', { type: 'password', placeholder: 'Paste a token', autocomplete: 'off', value: store.get(key + '-pasted', '') });
    const sel = h('select');
    const draw = () => {
      const keep = sel.value;
      clear(sel);
      const list = tokenChoices(cfg);
      list.forEach((t) => sel.appendChild(h('option', { value: t.id }, t.label)));
      sel.appendChild(h('option', { value: '__pasted' }, 'A token I paste'));
      sel.appendChild(h('option', { value: '__none' }, 'No token'));
      const want = keep || (preferAdmin ? (list.find((t) => /admin/i.test(t.role || t.label)) || list[0] || {}).id : (list[0] || {}).id);
      sel.value = [...sel.options].some((o) => o.value === want) ? want : (list.length ? list[0].id : '__pasted');
      pasted.style.display = sel.value === '__pasted' ? '' : 'none';
    };
    sel.addEventListener('change', () => { pasted.style.display = sel.value === '__pasted' ? '' : 'none'; });
    pasted.addEventListener('input', () => store.set(key + '-pasted', pasted.value.trim()));
    draw();
    return {
      el: h('div', { class: 'col' }, sel, pasted),
      redraw: draw,
      set(id) { if ([...sel.options].some((o) => o.value === id)) { sel.value = id; pasted.style.display = id === '__pasted' ? '' : 'none'; } },
      choose(mode) {
        const list = tokenChoices(cfg);
        let id = (list[0] || {}).id || '__pasted';
        if (mode === 'none') id = '__none';
        else if (mode === 'admin') { const t = list.find((x) => /admin/i.test(x.role || x.label)); if (t) id = t.id; }
        sel.value = id;
        pasted.style.display = id === '__pasted' ? '' : 'none';
      },
      pick() {
        if (sel.value === '__none') return '';
        if (sel.value === '__pasted') return pasted.value.trim();
        const t = tokenChoices(cfg).find((x) => x.id === sel.value);
        return t ? t.token : '';
      },
      select: sel
    };
  }

  /* ============================== admin settings ============================== */

  K.settings = function (root, cfg) {
    style();
    const key = (cfg.storeKey || 'pk') + '-set';
    const wrap = h('div', { class: 'pk' });
    root.appendChild(wrap);
    const picker = tokenPicker(cfg, key, true);
    const groupsBox = h('div');
    const infoBox = h('div');
    const filter = h('input', { type: 'text', placeholder: 'Filter settings by name, key, .env name or group', spellcheck: 'false' });
    const state = { rows: [], group: '', info: null };
    const label = cfg.title || 'this service';

    const url = () => String(cfg.url()).replace(/\/+$/, '');
    async function call(method, path, body) {
      const tok = picker.pick();
      const headers = { Accept: 'application/json' };
      if (tok) headers.Authorization = 'Bearer ' + tok;
      const opts = { method, headers };
      if (body !== undefined) { headers['Content-Type'] = 'application/json'; opts.body = JSON.stringify(body); }
      let res;
      try { res = await fetch(url() + path, opts); } catch (e) {
        throw new Error('Could not reach ' + url() + '. Is the service running, and does it allow this page in CORS_ALLOWED_ORIGINS?');
      }
      let data = null;
      const text = await res.text();
      try { data = text ? JSON.parse(text) : null; } catch (e) { data = { message: text.slice(0, 200) }; }
      if (res.status === 401 || res.status === 403) throw new Error((data && data.message) || 'Sign in as an administrator first (the ' + res.status + ' answer means this token is not an admin token).');
      if (!res.ok) throw new Error((data && (data.message || data.error)) || 'The service answered ' + res.status);
      return data;
    }

    async function load() {
      clear(groupsBox).appendChild(h('p', { class: 'muted' }, 'Loading settings...'));
      try {
        const out = unwrap(await call('GET', ''));
        state.info = out && out.service ? out.service : null;
        state.rows = out && Array.isArray(out.settings) ? out.settings : [];
        drawInfo();
        draw();
      } catch (e) {
        clear(groupsBox).appendChild(h('div', { class: 'notice bad' }, e.message));
        clear(infoBox);
      }
    }

    function drawInfo() {
      clear(infoBox);
      const i = state.info;
      if (!i) return;
      const up = typeof i.uptimeSeconds === 'number' ? (i.uptimeSeconds >= 3600 ? Math.floor(i.uptimeSeconds / 3600) + ' h ' : '') + Math.floor((i.uptimeSeconds % 3600) / 60) + ' min' : '';
      const pending = Array.isArray(i.pendingRestart) ? i.pendingRestart : [];
      infoBox.appendChild(h('div', { class: 'row', style: { marginBottom: '10px' } },
        h('span', { class: 'chip on' }, i.service || label),
        up ? h('span', { class: 'chip' }, 'up ' + up) : null,
        i.profiles && i.profiles.length ? h('span', { class: 'chip' }, 'profile ' + i.profiles.join(', ')) : null,
        i.javaVersion ? h('span', { class: 'chip' }, 'Java ' + i.javaVersion) : null,
        h('span', { class: 'chip' }, (i.savedCount || 0) + ' saved of ' + (i.settingsCount || state.rows.length)),
        pending.length ? h('span', { class: 'chip warn', title: pending.join(', ') }, pending.length + ' waiting for a restart') : null));
    }

    function control(r) {
      const v = r.value == null ? '' : String(r.value);
      if (r.kind === 'switch') {
        const on = ['true', '1', 'yes', 'on'].includes(v.toLowerCase());
        return h('select', null, h('option', { value: 'true', selected: on }, 'On'), h('option', { value: 'false', selected: !on }, 'Off'));
      }
      if (r.kind === 'choice' && Array.isArray(r.choices) && r.choices.length) {
        const opts = r.choices.slice();
        if (v && !opts.includes(v)) opts.unshift(v);
        return h('select', null, opts.map((c) => h('option', { value: c, selected: c === v }, c)));
      }
      return h('input', { type: r.kind === 'number' ? 'number' : 'text', value: v, spellcheck: 'false', placeholder: r.envValue ? 'the .env value is ' + r.envValue : '' });
    }

    function row(r) {
      const input = control(r);
      const save = h('button', { class: 'sm primary', type: 'button' }, 'Save');
      const reset = h('button', { class: 'sm', type: 'button', title: 'Delete the saved value, so the .env value applies again' }, 'Use .env value');
      reset.disabled = !r.overridden;
      const chips = h('div', { class: 'row', style: { marginTop: '4px', gap: '4px' } },
        r.overridden ? h('span', { class: 'chip on', title: r.updatedBy ? 'by ' + r.updatedBy + (r.updatedAt ? ' at ' + r.updatedAt : '') : '' }, 'saved in the database') : h('span', { class: 'chip' }, 'from .env'),
        r.restart ? h('span', { class: 'chip warn' }, 'restart needed') : h('span', { class: 'chip ok' }, 'applies at once'),
        r.pendingRestart ? h('span', { class: 'chip bad' }, 'waiting for a restart') : null);
      const el = h('div', { class: 'set' },
        h('div', { class: 'lab' }, h('b', null, r.label || r.key), h('code', { class: 'muted' }, r.key + (r.envName ? '  ·  ' + r.envName : '')),
          r.description ? h('div', { class: 'muted tiny' }, r.description) : null, chips),
        h('div', null, input),
        h('div', { class: 'acts' }, save, reset));
      const done = (nr, msg) => {
        const i = state.rows.findIndex((x) => x.key === r.key);
        if (nr && typeof nr === 'object' && nr.key) { if (i >= 0) state.rows[i] = nr; toast(msg); draw(); } else { toast(msg); load(); }
      };
      save.addEventListener('click', async () => {
        save.disabled = true;
        try { const res = await call('PUT', '/' + encodeURIComponent(r.key), { value: input.value }); done(unwrap(res), (res && res.message) || 'Saved'); }
        catch (e) { toast(e.message, true); } finally { save.disabled = false; }
      });
      reset.addEventListener('click', async () => {
        reset.disabled = true;
        try { const res = await call('DELETE', '/' + encodeURIComponent(r.key)); done(unwrap(res), (res && res.message) || 'Reset'); }
        catch (e) { toast(e.message, true); reset.disabled = false; }
      });
      return el;
    }

    function draw() {
      clear(groupsBox);
      const q = filter.value.trim().toLowerCase();
      const all = state.rows;
      const names = [...new Set(all.map((r) => r.group || 'Other'))];
      const tabs = h('div', { class: 'tabs' }, h('button', { type: 'button', class: state.group === '' ? 'on' : '', onclick: () => { state.group = ''; draw(); } }, 'All (' + all.length + ')'),
        names.map((g) => h('button', { type: 'button', class: state.group === g ? 'on' : '', onclick: () => { state.group = g; draw(); } }, g + ' (' + all.filter((r) => (r.group || 'Other') === g).length + ')')));
      groupsBox.appendChild(tabs);
      let shown = 0;
      names.filter((g) => !state.group || state.group === g).forEach((g) => {
        const rows = all.filter((r) => (r.group || 'Other') === g && (!q || (r.label + ' ' + r.key + ' ' + (r.envName || '') + ' ' + (r.description || '') + ' ' + g).toLowerCase().includes(q)));
        if (!rows.length) return;
        shown += rows.length;
        groupsBox.appendChild(h('div', { class: 'card' }, h('h3', { style: { marginBottom: '4px' } }, g), rows.map(row)));
      });
      if (!shown) groupsBox.appendChild(h('div', { class: 'notice' }, all.length ? 'No setting matches the filter.' : 'The service sent no settings.'));
    }

    filter.addEventListener('input', draw);
    wrap.append(
      h('h2', null, 'Admin settings'),
      h('p', { class: 'sub' }, 'The settings of ' + label + '. A value saved here wins over .env; "Use .env value" deletes it. Switches and live settings apply at once, the rest are marked "restart needed". Passwords, secrets and keys are not listed on purpose: they stay in .env.'),
      h('div', { class: 'card' }, h('div', { class: 'row' },
        h('div', { class: 'grow', style: { minWidth: '240px' } }, h('div', { class: 'muted tiny' }, 'Sign in used (needs the ADMIN role)'), picker.el),
        h('div', { class: 'grow', style: { minWidth: '240px' } }, h('div', { class: 'muted tiny' }, 'Filter'), filter),
        h('button', { class: 'primary', type: 'button', onclick: () => { picker.redraw(); load(); } }, 'Load settings')),
        h('div', { class: 'muted tiny', style: { marginTop: '6px' } }, 'Address: ', h('code', null, url()))),
      infoBox, groupsBox);
    groupsBox.appendChild(h('p', { class: 'muted' }, 'Press "Load settings".'));
    if (tokenChoices(cfg).length) load();
  };

  /* ============================== every request ============================== */

  K.explorer = function (root, cfg) {
    style();
    const key = (cfg.storeKey || 'pk') + '-xp';
    const catalog = cfg.catalog || [];
    const wrap = h('div', { class: 'pk' });
    root.appendChild(wrap);
    const picker = tokenPicker(cfg, key, false);
    const search = h('input', { type: 'text', placeholder: 'Search by name, method or path', spellcheck: 'false' });
    const listEl = h('div', { class: 'card list' });
    const editor = h('div');
    let selected = -1;

    function context() {
      const ctx = Object.assign({}, cfg.defaults || {});
      try { Object.assign(ctx, cfg.vars ? cfg.vars() : {}); } catch (e) { /* the console may not be ready */ }
      Object.assign(ctx, store.get(key + '-vars', {}));
      return ctx;
    }
    function builtin(n) {
      if (n === '$guid' || n === '$randomUUID') return uid();
      if (n === '$timestamp') return String(Math.floor(Date.now() / 1000));
      if (n === '$isoTimestamp') return new Date().toISOString();
      if (n === '$randomInt') return String(Math.floor(Math.random() * 1000));
      return undefined;
    }
    function fill(str, ctx, missing) {
      let out = String(str == null ? '' : str);
      for (let pass = 0; pass < 4 && /\{\{/.test(out); pass++) {
        let changed = false;
        out = out.replace(/\{\{\s*([^}]+?)\s*\}\}/g, (m, n) => {
          const b = builtin(n);
          if (b !== undefined) { changed = true; return b; }
          const v = ctx[n];
          if (v !== undefined && v !== null && v !== '') { changed = true; return String(v); }
          return m;
        });
        if (!changed) break;
      }
      if (missing) (out.match(/\{\{\s*[^}$]+?\s*\}\}/g) || []).forEach((m) => missing.push(m.replace(/[{}\s]/g, '')));
      return out;
    }
    function names(text) { return [...new Set((String(text).match(/\{\{\s*[^}$]+?\s*\}\}/g) || []).map((m) => m.replace(/[{}\s]/g, '')))]; }

    function headersText(e) { return (e.h || []).map((x) => x[0] + ': ' + x[1]).join('\n'); }

    function drawList() {
      clear(listEl);
      const q = search.value.trim().toLowerCase();
      let folder = null, n = 0;
      catalog.forEach((e, i) => {
        if (q && !((e.n + ' ' + e.m + ' ' + e.u + ' ' + e.f).toLowerCase().includes(q))) return;
        n++;
        if (e.f !== folder) { folder = e.f; listEl.appendChild(h('h4', null, folder)); }
        listEl.appendChild(h('div', { class: 'item' + (i === selected ? ' on' : ''), onclick: () => { selected = i; drawList(); drawEditor(e); } },
          h('span', { class: 'method m-' + e.m }, e.m), h('span', { title: e.n }, e.n)));
      });
      if (!n) listEl.appendChild(h('p', { class: 'muted', style: { padding: '8px' } }, 'No request matches.'));
    }

    function curl(method, url, hd, body) {
      const parts = ["curl -X " + method + " '" + url.replace(/'/g, "'\\''") + "'"];
      Object.keys(hd).forEach((k) => parts.push("-H '" + (k + ': ' + hd[k]).replace(/'/g, "'\\''") + "'"));
      if (typeof body === 'string' && body) parts.push("--data-raw '" + body.replace(/'/g, "'\\''") + "'");
      return parts.join(' \\\n  ');
    }

    function drawEditor(e) {
      clear(editor);
      const method = h('select', null, ['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS'].map((m) => h('option', { value: m, selected: m === e.m }, m)));
      const url = h('input', { type: 'text', class: 'mono', value: e.u, spellcheck: 'false' });
      const headers = h('textarea', { spellcheck: 'false' }, headersText(e));
      picker.redraw();
      picker.choose(e.a === 'none' || e.a === 'noauth' ? 'none' : /admin/.test(e.a || '') ? 'admin' : '');
      let bodyEl = null; const formRows = [];
      if (e.b && e.b.m === 'raw') bodyEl = h('textarea', { spellcheck: 'false', style: { minHeight: '140px' } }, e.b.r || '');
      if (e.b && e.b.m === 'urlencoded') bodyEl = h('textarea', { spellcheck: 'false' }, (e.b.f || []).map((x) => x.k + '=' + x.v).join('\n'));
      if (e.b && e.b.m === 'form') {
        bodyEl = h('div', { class: 'col' });
        (e.b.f || []).forEach((r) => {
          const inp = r.t === 'file' ? h('input', { type: 'file', multiple: true }) : h('textarea', { spellcheck: 'false', style: { minHeight: (r.v || '').length > 60 ? '150px' : '40px' } }, r.v || '');
          formRows.push({ r, inp });
          bodyEl.appendChild(h('div', null, h('div', { class: 'muted tiny' }, r.k + (r.t === 'file' ? ' (file)' : '')), inp));
        });
      }
      const out = h('div');
      const usedBox = h('div', { class: 'vars' });
      const drawUsed = () => {
        clear(usedBox);
        const used = names(url.value + '\n' + headers.value + '\n' + (bodyEl && bodyEl.value !== undefined ? bodyEl.value : formRows.map((x) => x.inp.value || '').join('\n')));
        if (!used.length) return;
        const ctx = context();
        const custom = store.get(key + '-vars', {});
        const box = h('details', { class: 'card', open: used.some((n) => !ctx[n]) },
          h('summary', { style: { cursor: 'pointer', fontWeight: 700 } }, 'Variables in this request (' + used.length + ')'),
          h('p', { class: 'muted tiny', style: { margin: '6px 0' } }, 'Empty ones are not known yet. Type a value once and every request that uses the same name picks it up.'));
        used.forEach((n) => {
          const inp = h('input', { type: 'text', value: custom[n] !== undefined ? custom[n] : (ctx[n] === undefined ? '' : ctx[n]), placeholder: 'value of ' + n, spellcheck: 'false' });
          inp.addEventListener('change', () => { const c = store.get(key + '-vars', {}); if (inp.value === '') delete c[n]; else c[n] = inp.value; store.set(key + '-vars', c); });
          box.appendChild(h('div', { class: 'row', style: { marginBottom: '4px' } }, h('code', null, n), h('div', { class: 'grow' }, inp)));
        });
        usedBox.appendChild(box);
      };
      [url, headers].forEach((x) => x.addEventListener('change', drawUsed));
      if (bodyEl && bodyEl.addEventListener) bodyEl.addEventListener('change', drawUsed);

      const build = () => {
        const missing = [], ctx = context();
        const finalUrl = fill(url.value.trim(), ctx, missing);
        const hd = {};
        headers.value.split('\n').forEach((line) => { const i = line.indexOf(':'); if (i > 0) hd[line.slice(0, i).trim()] = fill(line.slice(i + 1).trim(), ctx, missing); });
        const tok = picker.pick();
        if (tok && !Object.keys(hd).some((k) => k.toLowerCase() === 'authorization')) hd.Authorization = 'Bearer ' + tok;
        const opts = { method: method.value, headers: hd };
        let bodyText = '';
        if (e.b && e.b.m === 'raw' && bodyEl.value.trim() && !/^(GET|HEAD)$/.test(method.value)) {
          bodyText = fill(bodyEl.value, ctx, missing); opts.body = bodyText;
          if (!Object.keys(hd).some((k) => k.toLowerCase() === 'content-type')) hd['Content-Type'] = 'application/json';
        } else if (e.b && e.b.m === 'urlencoded') {
          const p = new URLSearchParams();
          bodyEl.value.split('\n').forEach((line) => { const i = line.indexOf('='); if (i > 0) p.append(line.slice(0, i), fill(line.slice(i + 1), ctx, missing)); });
          bodyText = p.toString(); opts.body = bodyText; hd['Content-Type'] = 'application/x-www-form-urlencoded';
        } else if (e.b && e.b.m === 'form') {
          const fd = new FormData();
          formRows.forEach(({ r, inp }) => {
            if (r.t === 'file') [...inp.files].forEach((f) => fd.append(r.k, f, f.name));
            else { const val = fill(inp.value, ctx, missing); if (/^\s*[{[]/.test(val)) fd.append(r.k, new Blob([val], { type: 'application/json' })); else fd.append(r.k, val); }
          });
          opts.body = fd;
        }
        return { finalUrl, hd, opts, bodyText, missing };
      };

      const send = async (btn) => {
        const { finalUrl, hd, opts, missing } = build();
        if (missing.length) toast('Not filled in yet: ' + [...new Set(missing)].join(', '), true);
        btn.disabled = true;
        const t0 = performance.now();
        try {
          let res;
          try { res = await fetch(finalUrl, opts); } catch (err) {
            clear(out).appendChild(h('div', { class: 'notice bad' }, 'Could not reach ' + finalUrl.split('?')[0] + '. Is the service running, and does it allow this page in CORS_ALLOWED_ORIGINS?'));
            return;
          }
          const ms = Math.round(performance.now() - t0);
          const type = res.headers.get('content-type') || '';
          const blob = await res.blob();
          const asText = /json|text|xml|javascript|html|csv/.test(type) || blob.size === 0;
          let shown = '';
          if (asText) {
            shown = await blob.text();
            if (/json/.test(type)) { try { shown = JSON.stringify(JSON.parse(shown), null, 2); } catch (err) { /* keep text */ } }
          }
          const cls = res.status >= 500 ? 's5' : res.status >= 400 ? 's4' : 's2';
          const dl = !asText ? h('button', { class: 'sm', type: 'button', onclick: () => { const a = h('a', { href: URL.createObjectURL(blob), download: (e.n || 'download').replace(/\W+/g, '-') }); document.body.appendChild(a); a.click(); a.remove(); } }, 'Download ' + blob.size + ' bytes') : null;
          clear(out).append(
            h('div', { class: 'row', style: { margin: '10px 0 6px' } }, h('span', { class: 'stat ' + cls }, res.status + ' ' + (res.statusText || '')), h('span', { class: 'chip' }, ms + ' ms'),
              h('span', { class: 'chip' }, blob.size + ' bytes'), type ? h('span', { class: 'chip' }, type.split(';')[0]) : null, dl),
            asText ? h('pre', null, shown || '(empty body)') : h('p', { class: 'muted' }, 'The answer is a file (' + (type || 'binary') + ').'),
            h('details', null, h('summary', { class: 'muted tiny', style: { cursor: 'pointer' } }, 'Response headers'), h('pre', null, [...res.headers.entries()].map(([k, v]) => k + ': ' + v).join('\n'))));
        } finally { btn.disabled = false; }
      };

      const sendBtn = h('button', { class: 'primary', type: 'button' }, 'Send');
      sendBtn.addEventListener('click', () => send(sendBtn));
      const copy = h('button', { type: 'button', onclick: () => {
        const b = build();
        const text = curl(b.opts.method, b.finalUrl, b.hd, b.bodyText);
        (navigator.clipboard ? navigator.clipboard.writeText(text) : Promise.reject()).then(() => toast('cURL copied'), () => { clear(out).appendChild(h('pre', null, text)); });
      } }, 'Copy cURL');

      editor.append(h('div', { class: 'card' },
        h('div', { class: 'row', style: { justifyContent: 'space-between', marginBottom: '8px' } }, h('h3', null, e.n), h('span', { class: 'chip' }, e.f)),
        h('div', { class: 'row', style: { flexWrap: 'nowrap' } }, h('div', { style: { width: '112px' } }, method), h('div', { class: 'grow' }, url), sendBtn, copy),
        h('div', { class: 'row', style: { marginTop: '10px', alignItems: 'flex-start' } },
          h('div', { class: 'grow', style: { minWidth: '220px' } }, h('div', { class: 'muted tiny' }, 'Sign in used'), picker.el),
          h('div', { class: 'grow', style: { minWidth: '220px' } }, h('div', { class: 'muted tiny' }, 'Headers'), headers)),
        bodyEl ? h('div', { style: { marginTop: '10px' } }, h('div', { class: 'muted tiny' }, 'Body'), bodyEl) : null,
        out), usedBox);
      drawUsed();
    }

    search.addEventListener('input', drawList);
    const folders = new Set(catalog.map((e) => e.f)).size;
    wrap.append(
      h('h2', null, 'Every request'),
      h('p', { class: 'sub' }, catalog.length + ' requests in ' + folders + ' groups, taken from the Postman collection of ' + (cfg.title || 'this service') + '. Pick one, change anything and send it. {{variables}} come from this console, then from the values you type here.'),
      h('div', { class: 'xp' }, h('div', { class: 'col' }, search, listEl), h('div', null, editor)));
    drawList();
    editor.appendChild(h('div', { class: 'notice' }, 'Pick a request on the left.'));
  };
})();
