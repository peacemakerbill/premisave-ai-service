(function () {
  const data = JSON.parse(document.getElementById('pk-catalog').textContent);
  NAV.splice(NAV.map((n) => n[0]).lastIndexOf('Tools') + 1, 0, ['Tools', 'kit-settings', 'Admin settings', 'shield'], ['Tools', 'kit-requests', 'Every request', 'list']);
  const tokens = () => Object.entries(S.sessions).filter(([, s]) => s && s.token).map(([k, s]) => ({ id: k, role: s.role || '', token: s.token,
    label: (s.role ? s.role + ' · ' : '') + k + (k === S.active ? ' (active)' : '') })).sort((a, b) => (b.id === S.active) - (a.id === S.active));
  const base = () => String(S.cfg.wallet || '').replace(/\/+$/, '');
  const common = { storeKey: 'wc', title: 'the wallet service', tokens, catalog: data.catalog, defaults: data.defaults,
    vars: () => Object.assign({}, S.vars, { base_url_wallet: base(), base_url: S.cfg.auth, internal_api_key: S.cfg.apiKey || '', token: (session() || {}).token || '' }) };
  PAGES['kit-settings'] = () => { const r = h('div'); PremisaveKit.settings(r, Object.assign({}, common, { url: () => base() + '/admin/settings' })); return r; };
  PAGES['kit-requests'] = () => { const r = h('div'); PremisaveKit.explorer(r, common); return r; };
})();
