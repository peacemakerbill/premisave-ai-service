(function () {
  const data = JSON.parse(document.getElementById('pk-catalog').textContent);
  SCREENS.push({ id: 'kit-requests', label: 'Every request', icon: 'list', group: 'Developer', fn: () => (root) => {
    PremisaveKit.explorer(root, { storeKey: 'hk', title: 'the Hakikisha service', catalog: data.catalog, defaults: data.defaults,
      tokens: () => (S.session && S.session.accessToken ? [{ id: 'hakikisha', label: 'Hakikisha access token' + (S.session.username ? ' · ' + S.session.username : ''), token: S.session.accessToken }] : []),
      vars: () => ({ base_url_c2b_hakikisha: String(S.cfg.baseUrl || '').replace(/\/+$/, ''), hakikisha_access_token: S.session ? S.session.accessToken : '', hakikisha_shortcode: shortcode() }) });
  } });
})();
