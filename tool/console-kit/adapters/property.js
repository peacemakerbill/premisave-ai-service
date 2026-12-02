(function () {
  const data = JSON.parse(document.getElementById('pk-catalog').textContent);
  const dev = NAV.find((g) => g[0] === 'Developer');
  const extra = [{ id: 'kit-settings', label: 'Admin settings', icon: 'gear' }, { id: 'kit-requests', label: 'Every request', icon: 'list' }];
  if (dev) { dev[1].push(...extra); } else { NAV.push(['Developer', extra]); }
  ALL_SCREENS.push(...extra);
  function kitTokens() {
    const act = activeSession();
    return state.sessions.filter((s) => s && s.token).map((s) => ({ id: s.id, role: (s.roles || []).join(','), token: s.token,
      label: ((s.roles || []).join(', ') || 'user') + ' · ' + s.email + (act && act.id === s.id ? ' (active)' : '') }))
      .sort((a, b) => (act && b.id === act.id) - (act && a.id === act.id));
  }
  function kitVars() {
    const act = activeSession();
    return Object.assign({}, state.ctx, { base_url_property: state.cfg.property, base_url: state.cfg.auth, base_url_wallet: state.cfg.wallet, token: act ? act.token : '', my_user_id: act ? act.userId : '' });
  }
  function kitConfig(extra) {
    return Object.assign({ storeKey: 'pc', title: 'the property management service', tokens: kitTokens, catalog: data.catalog, defaults: data.defaults, vars: kitVars }, extra);
  }
  window.kitPage = function (kind) {
    const root = h('div');
    if (kind === 'settings') PremisaveKit.settings(root, kitConfig({ url: () => String(state.cfg.property).replace(/\/+$/, '') + '/api/v1/admin/settings' }));
    else PremisaveKit.explorer(root, kitConfig({}));
    return root;
  };
})();
