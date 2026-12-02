(function () {
  const data = JSON.parse(document.getElementById('pk-catalog').textContent);
  const at = SCREENS.findIndex((s) => s.id === 'explorer') + 1 || SCREENS.length;
  SCREENS.splice(at, 0,
    { id: 'kit-settings', label: 'Admin settings', icon: 'shield', group: 'Developer', fn: () => (root) => { PremisaveKit.settings(root, kitConfig({ url: () => String(S.cfg.listing).replace(/\/+$/, '') + '/admin/settings' })); } },
    { id: 'kit-requests', label: 'Every request', icon: 'list', group: 'Developer', fn: () => (root) => { PremisaveKit.explorer(root, kitConfig({})); } });
  function kitTokens() {
    return Object.entries(S.personas).filter(([, p]) => p && p.token).map(([id, p]) => {
      const meta = PERSONAS.find((x) => x.id === id) || { label: id };
      return { id, role: id === 'admin' ? 'ADMIN' : id, token: p.token, label: meta.label + ' · ' + (p.email || id) + (id === S.active ? ' (active)' : '') };
    }).sort((a, b) => (b.id === S.active) - (a.id === S.active));
  }
  function kitVars() {
    const v = Object.assign({}, store.get('pl-vars', {}), S.ctx, { base_url_listing: S.cfg.listing, base_url: S.cfg.auth, base_url_wallet: S.cfg.wallet,
      internal_api_key: S.cfg.apiKey || '', token: me().token || '', my_user_id: me().userId || '' });
    Object.entries(S.personas).forEach(([id, p]) => { if (p && p.token) v[id + '_token'] = p.token; });
    return v;
  }
  function kitConfig(extra) {
    return Object.assign({ storeKey: 'pl', title: 'the listing service', tokens: kitTokens, catalog: data.catalog, defaults: data.defaults, vars: kitVars }, extra);
  }
})();
