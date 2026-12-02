(function () {
  const data = JSON.parse(document.getElementById('pk-catalog').textContent);
  NAV.splice(NAV.map((n) => n[0]).lastIndexOf('Tools') + 1, 0, ['Tools', 'kit-settings', 'Admin settings', 'shield'], ['Tools', 'kit-requests', 'Every request', 'list']);
  const tokens = () => Object.entries(S.sessions).filter(([, s]) => s && s.token).map(([k, s]) => ({ id: k, role: s.role || '', token: s.token,
    label: (s.role ? s.role + ' · ' : '') + k + (k === S.active ? ' (active)' : '') })).sort((a, b) => (b.id === S.active) - (a.id === S.active));
  const common = { storeKey: 'ac', title: 'the auth service', tokens, catalog: data.catalog, defaults: data.defaults,
    vars: () => Object.assign({}, S.vars, { base_url: baseUrl(), token: (session() || {}).token || '' }) };
  PAGES['kit-settings'] = () => { const r = h('div'); PremisaveKit.settings(r, Object.assign({}, common, { url: () => baseUrl() + '/admin/settings' })); return r; };
  PAGES['kit-requests'] = () => { const r = h('div'); PremisaveKit.explorer(r, common); return r; };
})();
