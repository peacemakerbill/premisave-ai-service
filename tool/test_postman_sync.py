#!/usr/bin/env python3
"""Tests of the endpoint scanner and the Postman sync. Run:  python3 -m unittest discover -s tool"""
import os, sys, tempfile, unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.argv = [sys.argv[0]]          # the tools read their arguments when they are imported
import scan_services as ss        # noqa: E402
import postman_sync as ps         # noqa: E402

CONTROLLER = '''package demo;

@RestController
@RequestMapping("/api/v1/demo")
public class DemoController {

    @PutMapping("/developers/{developerId}/status")
    public ResponseEntity<String> status(
            @RequestAttribute(name = "developer", required = false) Developer admin, @PathVariable String developerId,
            @Valid @RequestBody StatusRequest req) {
        return null;
    }

    @GetMapping("/payment-methods")
    public ResponseEntity<String> methods(@RequestParam(required = false) String country) {
        return null;
    }

    @PostMapping({"/a", "/b"})
    public ResponseEntity<String> both() {
        return null;
    }

    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/things/{id}")
    public void remove(@PathVariable String id) {
    }
}
'''
DTO = '''package demo;
public record StatusRequest(@NotBlank String status, String reason) { }
'''


def fake_repo():
    root = tempfile.mkdtemp()
    src = os.path.join(root, 'demo', 'src/main/java/demo')
    os.makedirs(src)
    open(os.path.join(src, 'DemoController.java'), 'w').write(CONTROLLER)
    open(os.path.join(src, 'StatusRequest.java'), 'w').write(DTO)
    return root


class ScannerTest(unittest.TestCase):
    def setUp(self):
        ss.ROOT = fake_repo()
        doc = ss.scan('demo', 'demo', 'Demo.', 'premisave')
        self.by = {(e['method'], e['path']): e for e in doc['endpoints']}

    def test_a_path_variable_on_the_annotation_line_does_not_hide_the_body(self):
        e = self.by[('PUT', '/api/v1/demo/developers/{developerId}/status')]
        self.assertEqual('StatusRequest', e['body']['type'])
        self.assertEqual(['status', 'reason'], [f['name'] for f in e['body']['fields']])
        self.assertTrue(e['body']['fields'][0]['required'])

    def test_a_path_with_the_word_method_in_it_keeps_its_path(self):
        self.assertIn(('GET', '/api/v1/demo/payment-methods'), self.by)
        self.assertEqual('country', self.by[('GET', '/api/v1/demo/payment-methods')]['query'][0]['name'])

    def test_an_array_of_paths_gives_one_endpoint_each(self):
        self.assertIn(('POST', '/api/v1/demo/a'), self.by)
        self.assertIn(('POST', '/api/v1/demo/b'), self.by)

    def test_the_access_rule_is_read(self):
        self.assertEqual("hasRole('ADMIN')", self.by[('DELETE', '/api/v1/demo/things/{id}')]['access'])


class MatchingTest(unittest.TestCase):
    def test_a_leading_variable_is_expanded_to_the_path_it_holds(self):
        variables = {'base_env': '{{base_url_wallet}}/internal/commercial/v1/sandbox', 'base_url_wallet': 'http://localhost:8084'}
        self.assertEqual(['internal', 'commercial', 'v1', 'sandbox', 'payments', '{}'],
                         ps.request_path('{{base_env}}/payments/{{payment_id}}?x=1', variables))

    def test_a_variable_matches_any_segment_and_a_literal_wins(self):
        var = ps.endpoint_matches(['a', '{id}'], 'GET', ['a', 'search'], 'GET')
        lit = ps.endpoint_matches(['a', 'search'], 'GET', ['a', 'search'], 'GET')
        self.assertTrue(lit > var >= 0)
        self.assertEqual(-1, ps.endpoint_matches(['a', '{id}'], 'GET', ['a', 'b', 'c'], 'GET'))
        self.assertEqual(-1, ps.endpoint_matches(['a', '{id}'], 'GET', ['a', 'b'], 'POST'))

    def test_a_catch_all_takes_any_method_and_any_depth(self):
        self.assertGreaterEqual(ps.endpoint_matches(['v1', '**'], 'GET', ['v1', 'sandbox', 'payments'], 'POST'), 0)
        self.assertGreaterEqual(ps.endpoint_matches(['v1', '**'], 'GET', ['v1'], 'DELETE'), 0)


class NamesTest(unittest.TestCase):
    def name(self, method, path):
        maker = ps.Maker('t', {'types': {}, 'enums': {}, 'public': []}, [], 'base_url')
        return maker.name_of({'method': method, 'path': path})

    def test_names_read_like_the_hand_written_ones(self):
        self.assertEqual('List messages of call', self.name('GET', '/api/calls/{id}/messages'))
        self.assertEqual('Approve merchant application', self.name('POST', '/admin/merchant-applications/{id}/approve'))
        self.assertEqual('Get technician job', self.name('GET', '/api/v1/technician-jobs/{id}'))
        self.assertEqual('Create status', self.name('POST', '/api/status'))
        self.assertEqual('List notifications', self.name('GET', '/api/notifications'))
        self.assertEqual('Delete wallet address', self.name('DELETE', '/wallet/addresses/{id}'))


class SyncTest(unittest.TestCase):
    SCAN = {'types': {}, 'enums': {}, 'public': []}

    def ep(self, method, path, controller='ThingController', **more):
        return dict({'method': method, 'path': path, 'controller': controller}, **more)

    def request(self, method, url, name='curated'):
        return {'name': name, 'request': {'method': method, 'header': [], 'url': {'raw': url}}}

    def test_a_missing_request_is_added_next_to_the_requests_of_its_controller(self):
        items = [{'name': 'Things', 'item': [self.request('GET', '{{base_url}}/things')]}]
        eps = [self.ep('GET', '/things'), self.ep('POST', '/things', body={'type': 'Map<String, Object>'}), self.ep('GET', '/things/{id}')]
        maker = ps.Maker('t', self.SCAN, [], 'base_url')
        added, stale = ps.sync_items(items, eps, maker, {})
        self.assertEqual(2, len(added))
        self.assertEqual(3, len(items[0]['item']))
        self.assertEqual([], stale)
        post = next(r for _, r in added if r['request']['method'] == 'POST')
        self.assertEqual('{{base_url}}/things', post['request']['url']['raw'])
        self.assertEqual('{}', post['request']['body']['raw'])
        get = next(r for _, r in added if r['request']['method'] == 'GET')
        self.assertEqual('{{base_url}}/things/{{thing_id}}', get['request']['url']['raw'])

    def test_a_second_run_adds_nothing(self):
        items = [{'name': 'Things', 'item': [self.request('GET', '{{base_url}}/things')]}]
        eps = [self.ep('GET', '/things'), self.ep('DELETE', '/things/{id}'), self.ep('PUT', '/other/{id}/x', controller='OtherController')]
        maker = ps.Maker('t', self.SCAN, [], 'base_url')
        self.assertEqual(2, len(ps.sync_items(items, eps, maker, {})[0]))
        self.assertEqual(0, len(ps.sync_items(items, eps, maker, {})[0]))

    def test_a_request_without_an_endpoint_is_reported_and_one_for_another_service_is_ignored(self):
        items = [{'name': 'x', 'item': [self.request('GET', '{{base_url}}/gone'), self.request('POST', '{{base_url_other}}/auth/signin')]}]
        added, stale = ps.sync_items(items, [], ps.Maker('t', self.SCAN, [], 'base_url'), {})
        self.assertEqual(['curated'], [it['name'] for _, it in stale])
        self.assertEqual(2, len(items[0]['item']))

    def test_the_token_follows_the_role_the_endpoint_needs(self):
        maker = ps.Maker('t', self.SCAN, [], 'base_url')
        admin = maker.make(self.ep('GET', '/admin/x', access="hasRole('ADMIN')"))
        self.assertEqual('{{admin_token}}', admin['request']['auth']['bearer'][0]['value'])
        plain = maker.make(self.ep('GET', '/x', access='isAuthenticated()'))
        self.assertNotIn('auth', plain['request'])
        by_path = maker.make(self.ep('GET', '/api/v1/admin/y'))
        self.assertEqual('{{admin_token}}', by_path['request']['auth']['bearer'][0]['value'])
        internal = maker.make(self.ep('GET', '/internal/x'))
        self.assertEqual('noauth', internal['request']['auth']['type'])
        self.assertIn('X-API-Key', [h['key'] for h in internal['request']['header']])

    def test_the_body_example_uses_the_fields_of_the_request_class(self):
        types = {'Pay': ('record', 'public record Pay(@NotBlank String email, Double amount, String phoneNumber, Boolean paid) { }')}
        value = ps.sample_value('body', 'Pay', types, {})
        self.assertEqual({'email': 'user@example.com', 'amount': 100, 'phoneNumber': '254712345678', 'paid': False}, value)


class SpreadTest(unittest.TestCase):
    def test_every_repository_gets_the_collection_and_a_readme_row_once(self):
        root = tempfile.mkdtemp()
        for repo in ('premisave-listing-service', 'premisave_flutter_frontend'):
            os.makedirs(os.path.join(root, repo))
        os.makedirs(os.path.join(root, 'premisave-listing-service', 'postman'))
        with open(os.path.join(root, 'premisave-listing-service', 'postman', 'README.md'), 'w') as fh:
            fh.write('# Postman\n\n| File | What it is |\n|---|---|\n| `a.json` | A |\n\n## Use\n')
        ps.ROOT, ps.WRITE = root, True
        ps.CHANGED.clear()
        postman_dir = lambda k: os.path.join(root, 'premisave-listing-service', 'postman')
        for _ in range(2):
            ps.spread({'info': {'name': 'x'}, 'item': []}, 2, {'values': []}, postman_dir, ['auth', 'listing'])
        text = open(os.path.join(root, 'premisave-listing-service', 'postman', 'README.md')).read()
        self.assertEqual(1, text.count(ps.COMBINED_FILE))
        self.assertTrue(os.path.isfile(os.path.join(root, 'premisave_flutter_frontend', 'postman', ps.COMBINED_FILE)))
        self.assertTrue(os.path.isfile(os.path.join(root, 'premisave_flutter_frontend', 'postman', 'README.md')))
        ps.WRITE = False


if __name__ == '__main__':
    unittest.main()
