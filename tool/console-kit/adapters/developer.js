(function () {
  const data = JSON.parse(document.getElementById('pk-catalog').textContent);
  NAV.splice(NAV.map((n) => n[0]).lastIndexOf('Tools') + 1, 0, ['Tools', 'kit-settings', 'Portal switch', 'shield'], ['Tools', 'kit-requests', 'Every request', 'list']);
  const tokens = () => Object.entries(S.sessions).filter(([, s]) => s && s.token).map(([k, s]) => ({ id: k, role: s.role || '', token: s.token,
    label: k + (k === S.active ? ' (active)' : '') })).sort((a, b) => (b.id === S.active) - (a.id === S.active));
  const base = () => String(S.cfg.dev || '').replace(/\/+$/, '');
  const common = { storeKey: 'dc', title: 'the developer service', tokens, catalog: data.catalog, defaults: data.defaults,
    vars: () => Object.assign({}, S.vars, { base_url_dev: base(), access_token: (session() || {}).token || '' }) };
  // The portal switch is for Premisave administrators, so it wants a Premisave admin token: paste one from the auth service.
  PAGES['kit-settings'] = () => { const r = h('div'); PremisaveKit.settings(r, Object.assign({}, common, { title: 'the developer service (the portal switch, for Premisave administrators)', url: () => base() + '/platform/v1/settings' })); return r; };
  PAGES['kit-requests'] = () => { const r = h('div'); PremisaveKit.explorer(r, common); return r; };
})();
