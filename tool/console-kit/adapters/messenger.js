/* Appearance, Admin settings and Every request, from the shared console module (tool/console-kit/kit.js). */
const LOOKS = [
  ['daylight', 'Daylight', 'Light paper with a fine grid'], ['midnight', 'Midnight', 'Near black with a dot matrix'], ['forest', 'Forest', 'Deep green with contour lines'],
  ['savanna', 'Savanna', 'Warm sand with diagonal hatch'], ['blueprint', 'Blueprint', 'Drafting blue with a plan grid'], ['graphite', 'Graphite', 'Cool grey with ruled lines'],
  ['lagoon', 'Lagoon', 'Pale aqua with ripple rings'], ['orchid', 'Orchid', 'Deep violet with a lattice'], ['ember', 'Ember', 'Warm charcoal with orange'],
  ['terminal', 'Terminal', 'Black glass with green phosphor'], ['sakura', 'Sakura', 'Blush paper with plum ink'], ['contrast', 'High contrast', 'Black and white with yellow']
];
const LOOK_FONTS = [
  ['plex', 'IBM Plex', 'Condensed headings, engineered and compact'], ['inter', 'Inter', 'Neutral and crisp'], ['grotesk', 'Grotesk', 'Space Grotesk headings over DM Sans'],
  ['editorial', 'Editorial', 'Fraunces headings over Source Sans'], ['serif', 'Serif', 'Source Serif throughout'], ['legible', 'Legible', 'Large and open, easy on the eyes'],
  ['mono', 'Mono', 'Monospaced throughout'], ['system', 'System', 'Your device font']
];
function lookGet(k) { try { return localStorage.getItem(k); } catch (e) { return null; } }
function lookSet(k, v) { try { if (v) localStorage.setItem(k, v); else localStorage.removeItem(k); } catch (e) { /* storage may be blocked */ } }
function applyLook(id) {
  const d = document.documentElement;
  if (id) d.setAttribute('data-look', id); else d.removeAttribute('data-look');
  lookSet('pm-look', id || '');
}
function applyLookFont(id) {
  const d = document.documentElement;
  if (id) d.setAttribute('data-look-font', id); else d.removeAttribute('data-look-font');
  lookSet('pm-look-font', id || '');
}
function lookSwatch(id) {
  const d = document.documentElement, was = d.getAttribute('data-look');
  d.setAttribute('data-look', id);
  const cs = getComputedStyle(d);
  const c = ['--look-bg', '--look-panel', '--look-accent'].map((k) => cs.getPropertyValue(k).trim());
  if (was) d.setAttribute('data-look', was); else d.removeAttribute('data-look');
  return c;
}
function openAppearance() {
  const d = document.documentElement;
  const cur = () => d.getAttribute('data-look') || '';
  const curFont = () => d.getAttribute('data-look-font') || '';
  const themes = h('div', { class: 'look-grid' });
  const fonts = h('div', { class: 'look-fonts' });
  const draw = () => {
    themes.replaceChildren(
      h('button', { class: 'look-card' + (cur() === '' ? ' on' : ''), type: 'button', onclick: () => { applyLook(''); draw(); } },
        h('div', { class: 'sw' }, h('i', { style: 'background:#f4f4f5' }), h('i', { style: 'background:#fff' }), h('i', { style: 'background:#3390ec' })), h('b', null, 'Classic'), h('span', null, 'Light or night, with the moon button')),
      ...LOOKS.map(([id, name, note]) => h('button', { class: 'look-card' + (cur() === id ? ' on' : ''), type: 'button', onclick: () => { applyLook(id); draw(); } },
        h('div', { class: 'sw' }, lookSwatch(id).map((c) => h('i', { style: 'background:' + c }))), h('b', null, name), h('span', null, note))));
    fonts.replaceChildren(
      h('button', { class: 'look-card' + (curFont() === '' ? ' on' : ''), type: 'button', onclick: () => { applyLookFont(''); draw(); } }, h('b', null, 'Classic'), h('span', null, 'Roboto or your device font')),
      ...LOOK_FONTS.map(([id, name, note]) => h('button', { class: 'look-card' + (curFont() === id ? ' on' : ''), type: 'button', onclick: () => { applyLookFont(id); draw(); } },
        h('b', { 'data-look-font': id, style: 'font-family:' + (id === 'mono' ? 'ui-monospace,Menlo,Consolas,monospace' : id === 'serif' || id === 'editorial' ? 'Georgia,serif' : 'inherit') }, name), h('span', null, note))));
  };
  draw();
  openModal('Appearance', [h('label', { class: 'field-l' }, 'Theme'), themes, h('label', { class: 'field-l', style: 'margin-top:16px' }, 'Font'), fonts,
    h('p', { class: 'note' }, 'Saved in this browser. The same twelve themes and eight fonts as the other Premisave consoles.')], null, true);
}
function kitMessengerConfig(extra) {
  const data = JSON.parse(document.getElementById('pk-catalog').textContent);
  return Object.assign({ storeKey: 'pm', title: 'the messenger service', catalog: data.catalog, defaults: data.defaults,
    tokens: () => (S.token ? [{ id: 'me', role: (S.me && (S.me.role || (S.me.roles || [])[0])) || '', token: S.token, label: userName(S.me || {}) + ' (signed in)' }] : []),
    vars: () => ({ base_url_m_service: String(S.cfg.api || '').replace(/\/+$/, ''), base_url: String(S.cfg.auth || '').replace(/\/+$/, ''), token: S.token || '', my_user_id: (S.me || {}).id || '' }) }, extra);
}
function kitHost() {
  const root = h('div');
  root.style.cssText = '--ink:var(--text);--ink-2:var(--text-2);--ink-3:var(--text-2);--field:var(--input-bg);--accent-soft:var(--panel-2);--good:var(--tick);--bad:var(--danger);--warn:var(--warn-ink);--code-bg:var(--panel-2);--mono:ui-monospace,Menlo,Consolas,monospace;--r:8px';
  return root;
}
function widen(m) { const d = m && m.querySelector('.modal'); if (d) d.style.cssText += 'width:min(1100px,96vw);max-width:none'; return m; }
function openAdminSettings() {
  const root = kitHost();
  PremisaveKit.settings(root, kitMessengerConfig({ url: () => String(S.cfg.api).replace(/\/+$/, '') + '/api/admin/settings' }));
  widen(openModal('Admin settings', root, null, true));
}
function openEveryRequest() {
  const root = kitHost();
  PremisaveKit.explorer(root, kitMessengerConfig({}));
  widen(openModal('Every request', root, null, true));
}
