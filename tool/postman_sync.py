#!/usr/bin/env python3
"""Keeps the Postman collection of every Premisave repository in step with its controllers.

Usage:  python3 tool/postman_sync.py [ROOT] [--write] [--prune]

ROOT     the folder that holds the service repositories (default: the folder above this project)
--write  save the changes; without it the script only prints what it would do
--prune  also remove the requests whose endpoint no longer exists (they are only listed otherwise)

What it does, for each repository:

  * reads the controllers as text (the same reader as tool/scan_services.py), so no service has to run;
  * adds a request for every endpoint that has none, in the folder where the requests of the same controller already
    are (or under "More endpoints"). The request carries a sample body built from the request class, its query
    parameters, and the token the endpoint needs. Requests that already exist are never touched, so the
    hand written ones, with their scripts and tests, are kept as they are;
  * reports requests whose endpoint no longer exists. It never deletes them, you decide;
  * creates the collection or the local environment of a repository that has none, and adds the variables
    a collection uses to its environment (existing values are kept).

Files, in each repository's postman/ folder:

  Premisave_<Name>_Service.postman_collection.json      the collection of that service
  Premisave_<Name>_Local.postman_environment.json       its local environment (ports from application.yml)
  premisave-backend.postman_collection.json             (auth repository) every service in one collection
  premisave-local.postman_environment.json              (auth repository) the environment of that collection
  Premisave_Commercial_API.postman_collection.json      (wallet repository) the merchant and PSP API

The collection of every service, premisave-backend, also holds the commercial API (folder "Wallet Commercial API"). Its two files,
premisave-backend.postman_collection.json and premisave-local.postman_environment.json, are kept in the postman/ folder of every
repository (the services, the AI service and the Flutter app), so each repository carries the complete set.

Run it again after a service gains or loses endpoints. It is safe to run twice: the second run changes nothing.
"""
import copy, json, os, re, sys, uuid

HERE = os.path.dirname(os.path.abspath(__file__))
PROJECT = os.path.dirname(HERE)
sys.path.insert(0, HERE)
import scan_services as ss  # noqa: E402

ARGS = [a for a in sys.argv[1:] if not a.startswith('--')]
WRITE = '--write' in sys.argv
PRUNE = '--prune' in sys.argv
ROOT = ARGS[0] if ARGS else os.path.dirname(PROJECT)
ss.ROOT = ROOT
SCHEMA = 'https://schema.getpostman.com/json/collection/v2.1.0/collection.json'

# port from each service's application.yml, and the collection variable that holds its base url
SERVICES = {
    'auth': dict(name='Auth', port=8080, var='base_url', repo='premisave_auth_service', folder='Auth Service'),
    'messenger': dict(name='Messenger', port=8081, var='base_url_m_service', repo='premisave-messenger-service', folder='Messenger Service'),
    'listing': dict(name='Listing', port=8082, var='base_url_listing', repo='premisave-listing-service', folder='Listing Service'),
    'wallet': dict(name='Wallet', port=8084, var='base_url_wallet', repo='premisave-wallet-service', folder='Wallet Service'),
    'property': dict(name='Property', port=8085, var='base_url_property', repo='premisave-property-management-service', folder='Property Service'),
    'c2b': dict(name='C2B Hakikisha', port=8090, var='base_url_c2b_hakikisha', repo='premisave-c2b-hakikisha-service-m-pesa', folder='C2B Hakikisha Service'),
    'developer': dict(name='Developer', port=8091, var='base_url_dev', repo='premisave-developer-service', folder='Developer Service'),
    'ai': dict(name='AI', port=8092, var='base_url_ai', repo=None, folder='AI Service'),
}
SUMMARIES = {s[0]: s[2] for s in ss.SERVICES}
SUMMARIES['ai'] = 'The Premisave AI assistant: chats, reports, attachments and its administration.'

# controllers called by an outside party with a signature we cannot make, or by a provider: no request is made for them
SKIP_CONTROLLERS = {'MpesaCallbackController', 'MpesaC2bController', 'StripeWebhookController'}
ROLE_TOKENS = {'ADMIN': 'admin_token', 'FINANCE': 'finance_token', 'OPERATIONS': 'operations_token', 'SUPPORT': 'support_token',
               'HOME_OWNER': 'home_owner_token', 'CLIENT': 'client_token'}
SECRET_NAME = re.compile(r'(token|password|secret|signature|hmac|api_?key|otp)', re.I)
COMBINED_FILE = 'premisave-backend.postman_collection.json'
COMBINED_ENV = 'premisave-local.postman_environment.json'
COMMERCIAL_FOLDER = 'Wallet Commercial API'
EXTRA_REPOS = ['premisave_flutter_frontend']   # repositories without a service that carry the complete collection as well
REPORT = []


def say(msg):
    REPORT.append(msg)
    print(msg)


# ---------------------------------------------------------------- reading and writing

def read_json(path):
    if not os.path.isfile(path):
        return None
    with open(path, encoding='utf-8') as fh:
        raw = fh.read()
    doc = json.loads(raw)
    indent = '\t' if raw[:3] == '{\n\t' else 2
    return doc, indent


def write_json(path, doc, indent):
    text = json.dumps(doc, indent=indent, ensure_ascii=False)
    old = open(path, encoding='utf-8').read() if os.path.isfile(path) else None
    if old == text:
        return False
    if WRITE:
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, 'w', encoding='utf-8') as fh:
            fh.write(text)
    return True


# ---------------------------------------------------------------- url helpers

def flat(items, trail=()):
    for it in items:
        if 'item' in it:
            yield from flat(it['item'], trail + (it['name'],))
        else:
            yield trail, it


def raw_url(req):
    u = req.get('url')
    return u if isinstance(u, str) else (u or {}).get('raw', '')


def expand(raw, variables, depth=0):
    """Replace a leading {{variable}} by its value so {{base_env}} becomes /internal/commercial/v1/sandbox."""
    m = re.match(r'\{\{([^}]+)\}\}(.*)', raw, re.S)
    if m and m.group(1) in variables and depth < 6:
        return expand(str(variables[m.group(1)]) + m.group(2), variables, depth + 1)
    return raw


def request_path(raw, variables):
    raw = expand(raw or '', variables).split('?')[0]
    raw = re.sub(r'^https?://[^/]+', '', raw)
    raw = re.sub(r'^\{\{[^}]*\}\}', '', raw)
    out = []
    for s in raw.split('/'):
        if not s:
            continue
        if s.startswith(':') or re.fullmatch(r'\{\{[^}]*\}\}', s) or re.fullmatch(r'\{[^}]*\}', s):
            s = '{}'
        out.append(s)
    return out


def endpoint_matches(ep_segs, ep_method, req_segs, req_method):
    literal = 0
    for i, e in enumerate(ep_segs):
        if e == '**':
            return literal
        if i >= len(req_segs):
            return -1
        r = req_segs[i]
        if e.startswith('{'):
            continue
        if e != r:
            return -1
        literal += 1
    if len(req_segs) != len(ep_segs):
        return -1
    if ep_method != req_method:
        return -1
    return literal + 1


def collection_variables(doc):
    return {v['key']: v.get('value', '') for v in doc.get('variable', []) if isinstance(v, dict) and 'key' in v}


def snake(name):
    s = re.sub(r'(?<=[a-z0-9])([A-Z])', r'_\1', name).replace('-', '_').replace(' ', '_').lower()
    return re.sub(r'_+', '_', s)


def humanize(name):
    name = name.replace('C2B', 'C2b').replace('B2B', 'B2b').replace('B2C', 'B2c')
    s = re.sub(r'(?<=[a-z0-9])([A-Z])', r' \1', name)
    s = s.replace('_', ' ').replace('-', ' ').strip().lower()
    return s[:1].upper() + s[1:]


def singular(word):
    w = word
    if w.endswith('ies') and len(w) > 4:
        return w[:-3] + 'y'
    if w.endswith(('ss', 'us', 'is')):
        return w
    if w.endswith('ses') and len(w) > 4:
        return w[:-2]
    if w.endswith('s') and len(w) > 3:
        return w[:-1]
    return w


# ---------------------------------------------------------------- sample bodies

def sample_string(name):
    n = name.lower()
    rules = [
        (('email', 'to', 'cc', 'bcc', 'recipient'), 'user@example.com'), (('password', 'passcode'), '{{password}}'), (('phone', 'msisdn', 'mobile'), '254712345678'),
        (('currency',), 'KES'), (('otp',), '123456'), (('firstname',), 'Jane'), (('lastname',), 'Doe'),
        (('url', 'link', 'uri', 'callback', 'webhook'), 'https://example.com'), (('city',), 'Nairobi'), (('country',), 'Kenya'),
        (('address',), 'Argwings Kodhek Road'), (('date',), '2026-01-31'), (('time', 'at'), '2026-01-31T10:00:00'),
        (('title', 'subject'), 'Example title'), (('description', 'message', 'text', 'content', 'reason', 'note', 'comment', 'body'), 'Example text'),
        (('name',), 'Example name'),
    ]
    for keys, value in rules:
        if any(n == k or n.endswith(k) or (len(k) >= 5 and k in n) for k in keys if len(k) > 2) or n in keys:
            return value
    if n.endswith('id') and len(n) > 2 or n == 'id':
        return '{{' + snake(name) + '}}'
    return 'example'


def sample_value(name, typ, types, enums, depth=0):
    t = (typ or '').strip()
    base = re.sub(r'<.*', '', t)
    if base in ('string',):
        return sample_string(name)
    if base in ('integer',):
        return {'page': 0, 'size': 20, 'limit': 20}.get(name, 1)
    if base in ('number',):
        return 100 if re.search(r'amount|price|total|fee|balance|rate', name, re.I) else 1.0
    if base == 'boolean':
        return False
    if base == 'date':
        return '2026-01-31'
    if base == 'datetime':
        return '2026-01-31T10:00:00'
    if base in ('List', 'Set', 'Collection'):
        inner = re.sub(r'^[^<]*<|>$', '', t)
        return [sample_value(name, simple_inner(inner), types, enums, depth + 1)]
    if base in ('Map', 'JsonNode', 'Object'):
        return {}
    if base in enums:
        return enums[base]
    if base in types and depth < 2:
        fields = ss.fields_of(types, base)
        if fields:
            return {n: sample_value(n, ft, types, enums, depth + 1) for n, ft, _ in fields}
        return {}
    if t.endswith('[]'):
        return []
    return sample_string(name)


def simple_inner(t):
    return ss.simple(t)


def read_enums(repo):
    enums = {}
    for d, _, fs in os.walk(os.path.join(repo, 'src/main/java')):
        for f in fs:
            if f.endswith('.java'):
                src = open(os.path.join(d, f), encoding='utf-8', errors='ignore').read()
                for m in re.finditer(r'enum\s+(\w+)\s*(?:implements[^{]*)?\{\s*([A-Za-z_][A-Za-z0-9_]*)', src):
                    enums.setdefault(m.group(1), m.group(2))
    return enums


# ---------------------------------------------------------------- reading permitAll lists

def public_patterns(repo):
    """Ant patterns the security config lets through without a sign in: [(method or None, regex)]."""
    out = []
    for d, _, fs in os.walk(os.path.join(repo, 'src/main/java')):
        for f in fs:
            if 'Security' not in f or not f.endswith('.java'):
                continue
            src = open(os.path.join(d, f), encoding='utf-8', errors='ignore').read()
            for m in re.finditer(r'requestMatchers\(', src):
                i, depth, in_str = m.end(), 1, False
                while i < len(src) and depth:
                    ch = src[i]
                    if ch == '"':
                        in_str = not in_str
                    elif not in_str and ch == '(':
                        depth += 1
                    elif not in_str and ch == ')':
                        depth -= 1
                    i += 1
                args, rest = src[m.end():i - 1], src[i:i + 40]
                if not re.match(r'\s*\.permitAll\(\)', rest):
                    continue
                method = re.search(r'HttpMethod\.(\w+)', args)
                for p in re.findall(r'"([^"]+)"', args):
                    rx = re.escape(p).replace(r'\*\*', '.*').replace(r'\*', '[^/]*')
                    out.append((method.group(1) if method else None, re.compile('^' + rx + '$')))
    return out


# ---------------------------------------------------------------- scanning

def scan_service(key, cfg):
    repo = cfg['repo'] and os.path.join(ROOT, cfg['repo']) or PROJECT
    if not os.path.isdir(repo):
        return None
    doc = ss.scan(key, os.path.abspath(repo) if key == 'ai' else cfg['repo'], SUMMARIES.get(key, ''), 'premisave')
    if doc is None:
        return None
    eps = doc['endpoints']
    if key == 'developer':   # the admin controllers answer on two prefixes: the one for staff sign in and the one for the internal key
        extra = []
        for d, _, fs in os.walk(os.path.join(repo, 'src/main/java')):
            for f in fs:
                if f.endswith('Controller.java') and '"/internal/admin"' in open(os.path.join(d, f), encoding='utf-8', errors='ignore').read():
                    name = f[:-5]
                    for e in eps:
                        if e['controller'] == name and e['path'].startswith('/api/v1/admin'):
                            c = dict(e)
                            c['path'] = '/internal/admin' + e['path'][len('/api/v1/admin'):]
                            c['internal'] = True
                            extra.append(c)
        eps = eps + extra
    eps = [e for e in eps + proxy_endpoints(repo, eps) if e['controller'] not in SKIP_CONTROLLERS]
    public = public_patterns(repo)
    if key == 'ai':   # the agent checks the token itself, except on the sign in proxy
        public.append((None, re.compile(r'^/api/ai/auth/.*$')))
    return dict(repo=repo, endpoints=eps, types=ss.read_types(repo), enums=read_enums(repo), public=public)


def is_commercial(ep):
    return ep['controller'].startswith('Commercial') or ep['path'].startswith('/internal/commercial')


def proxy_endpoints(repo, known):
    """Catch all mappings such as /v1/** (they pass the call on). The scanner does not see them when the annotation spans lines."""
    out = []
    for d, _, fs in os.walk(os.path.join(repo, 'src/main/java')):
        for f in sorted(fs):
            if not f.endswith('Controller.java'):
                continue
            src = open(os.path.join(d, f), encoding='utf-8', errors='ignore').read()
            for m in re.finditer(r'@RequestMapping\(\s*(?:value\s*=\s*)?"([^"]*\*\*)"', src):
                if not any(e['path'] == m.group(1) for e in known):
                    out.append({'method': 'ANY', 'path': m.group(1), 'controller': f[:-5]})
    return out


def controller_label(name):
    n = re.sub(r'Controller$', '', name)
    return humanize(n)



# ---------------------------------------------------------------- building requests

# headers for an endpoint that has no sibling to copy them from, where the collection sends them by header
FALLBACK_HEADERS = {
    'developer': [('Authorization', 'Bearer {{access_token}}')],
    'developer-internal': [('X-API-Key', '{{admin_api_key}}')],
    'commercial': [('X-API-Key', '{{internal_api_key}}')],
}


class Maker:
    def __init__(self, kind, scan, known, base_var, bases=(), inherit=False, plain=False):
        self.kind, self.scan, self.known = kind, scan, sorted(known)
        self.base_var, self.bases, self.inherit, self.plain = base_var, list(bases), inherit, plain

    def var_for(self, name, controller, before=None):
        if name.lower() in ('id', 'key', 'code', 'name') and before:
            noun = singular(snake(before).split('_')[-1])
            name = noun + '_id' if noun == name.lower() else noun + '_' + name.lower()
        elif name.lower() == 'id':
            n = re.sub(r'^(Admin|Internal|Commercial|Wallet|Staff)(?=[A-Z])', '', re.sub(r'Controller$', '', controller))
            parts = snake(n).split('_')
            parts[-1] = singular(parts[-1])
            name = '_'.join(parts) + '_id'
        k = name.replace('_', '').lower()
        for have in self.known:
            if have.replace('_', '').lower() == k:
                return have
        return snake(name)

    def base_for(self, path):
        for prefix, var in self.bases:
            if path == prefix or path.startswith(prefix + '/'):
                return '{{' + var + '}}', path[len(prefix):]
        return '{{' + self.base_var + '}}', path

    def token_for(self, ep):
        for role in re.findall(r"'(?:ROLE_)?([A-Z_]+)'", ep.get('access') or ''):
            if role in ROLE_TOKENS:
                return ROLE_TOKENS[role]
        if not ep.get('access') and re.match(r'^/(api/(v\d+/)?)?admin(/|$)', ep['path']):   # the security config, not the controller, guards /admin
            return 'admin_token'
        return None

    def is_public(self, ep):
        ant = re.sub(r'\{[^}]*\}', 'x', ep['path'])
        return any((m is None or m == ep['method']) and rx.match(ant) for m, rx in self.scan['public'])

    def name_of(self, ep):
        segs = [x for x in ep['path'].split('/') if x]
        noise = ('api', 'v1', 'internal', 'ai', 'admin', 'commercial')
        lits = [x for x in segs if not x.startswith('{') and x not in noise] or [x for x in segs if not x.startswith('{')] or ['root']
        leaf, m = segs[-1] if segs else '', ep['method']
        plural = lambda w: w.endswith('s') and not w.endswith(('ss', 'us', 'is'))
        word = lambda w: humanize(w).lower()
        if leaf.startswith('{'):
            parent = word(singular(lits[-1]))
            if len(lits) >= 2 and not plural(lits[-2]) and lits[-2] != lits[-1]:
                parent = word(lits[-2]) + ' ' + parent
            return {'GET': 'Get', 'PUT': 'Update', 'PATCH': 'Update', 'DELETE': 'Delete', 'POST': 'Create'}.get(m, m.title()) + ' ' + parent
        if len(segs) >= 2 and segs[-2].startswith('{') and len(lits) >= 2:
            parent = word(singular(lits[-2]))
            if m == 'GET':
                return (f'List {word(leaf)} of {parent}' if plural(leaf) else f'Get {word(leaf)} of {parent}')
            if m in ('PUT', 'PATCH'):
                return f'Update {word(leaf)} of {parent}'
            if m == 'DELETE':
                return f'Delete {word(leaf)} of {parent}'
            return f'Add {word(singular(leaf))} to {parent}' if plural(leaf) else f'{word(leaf).capitalize()} {parent}'
        if m == 'GET':
            if plural(leaf):
                return f'List {word(leaf)}'
            return f'Get {word(lits[-2])} {word(leaf)}' if len(lits) >= 2 and lits[-2] != leaf else f'Get {word(leaf)}'
        if m == 'POST':
            if plural(leaf):
                return f'Create {word(singular(leaf))}'
            return f'{word(leaf).capitalize()} {word(lits[-2])}' if len(lits) >= 2 and lits[-2] != leaf else f'Create {word(leaf)}'
        verb = {'PUT': 'Update', 'PATCH': 'Update', 'DELETE': 'Delete'}.get(m, m.title())
        return f'{verb} {word(singular(leaf))}' if plural(leaf) else f'{verb} {word(leaf)}'

    def make(self, ep, template=None):
        controller = ep['controller']
        base, rel = self.base_for(ep['path'])
        path_segs, before = [], None
        for s in [s for s in rel.split('/') if s]:
            m = re.fullmatch(r'\{(\w+)\}', s)
            path_segs.append('{{' + self.var_for(m.group(1), controller, before) + '}}' if m else s)
            if not m and s not in ('api', 'v1', 'internal', 'ai', 'admin'):
                before = s
        query = []
        for q in ep.get('query', []):
            example = sample_value(q['name'], q['type'], self.scan['types'], self.scan['enums'])
            if isinstance(example, (dict, list)):
                example = ''
            if q.get('default') is not None:
                example = q['default']
            entry = {'key': q['name'], 'value': '' if example is None else str(example)}
            if not q.get('required', True):
                entry['disabled'] = True
            query.append(entry)
        raw = base + ('/' + '/'.join(path_segs) if path_segs else '')
        enabled = [f"{q['key']}={q['value']}" for q in query if not q.get('disabled')]
        if enabled:
            raw += '?' + '&'.join(enabled)
        url = {'raw': raw, 'host': [base], 'path': path_segs}
        if query:
            url['query'] = query
        accept = {'key': 'Accept', 'value': 'application/json', 'type': 'text'}
        ctype = {'key': 'Content-Type', 'value': 'application/json', 'type': 'text'}
        request = {'method': ep['method'], 'header': [accept], 'url': url}
        body, parts = ep.get('body'), ep.get('multipart')
        if parts:
            data = []
            for p in parts:
                if p['type'] == 'file':
                    data.append({'key': p['name'], 'type': 'file', 'src': []})
                    continue
                value = sample_value(p['name'], p['type'], self.scan['types'], self.scan['enums'])
                item = {'key': p['name'], 'type': 'text',
                        'value': json.dumps(value, indent=2) if isinstance(value, (dict, list)) else str(value)}
                if isinstance(value, (dict, list)):
                    item['contentType'] = 'application/json'
                if not p.get('required', True):
                    item['disabled'] = True
                data.append(item)
            request['body'] = {'mode': 'formdata', 'formdata': data}
        elif body and ep['method'] in ('POST', 'PUT', 'PATCH', 'DELETE'):
            value = sample_value('body', body['type'], self.scan['types'], self.scan['enums'])
            if isinstance(value, str) and body['type'] not in ('string', 'String'):
                value = {}
            request['header'].append(ctype)
            request['body'] = {'mode': 'raw', 'raw': json.dumps(value, indent=2), 'options': {'raw': {'language': 'json'}}}
        if self.inherit:
            if template:
                keep = [copy.deepcopy(h) for h in template['request'].get('header', []) if h['key'].lower() not in ('content-type', 'accept')]
                if template['request'].get('auth'):
                    request['auth'] = copy.deepcopy(template['request']['auth'])
            else:
                kind = 'developer-internal' if ep['path'].startswith('/internal/admin') else self.kind
                keep = [{'key': k, 'value': v, 'type': 'text'} for k, v in FALLBACK_HEADERS.get(kind, [])]
            request['header'] = [accept] + keep + [h for h in request['header'] if h['key'] == 'Content-Type']
        elif ep['path'].startswith('/internal'):
            request['auth'] = {'type': 'noauth'}
            request['header'].insert(1, {'key': 'X-API-Key', 'value': '{{internal_api_key}}', 'type': 'text'})
        elif self.is_public(ep):
            request['auth'] = {'type': 'noauth'}
        else:
            tok = self.token_for(ep)
            if tok:
                request['auth'] = {'type': 'bearer', 'bearer': [{'key': 'token', 'value': '{{' + tok + '}}', 'type': 'string'}]}
        desc = [f"`{ep['method']} {ep['path']}`"]
        if ep.get('summary'):
            desc.append(ep['summary'])
        if ep.get('access'):
            desc.append('Access: `' + ep['access'] + '`.')
        if query:
            desc.append('Query: ' + ', '.join(f"`{q['key']}`" + (' (optional)' if q.get('disabled') else '') for q in query) + '.')
        if body and body.get('fields'):
            desc.append('Body: ' + ', '.join(f"`{f['name']}`" + (' (required)' if f['required'] else '') for f in body['fields']) + '.')
        desc.append('Added by `tool/postman_sync.py` from the controller. Edit it freely: it is not changed again.')
        request['description'] = '\n\n'.join(desc)
        return {'name': self.name_of(ep), 'request': request, 'response': []}


# ---------------------------------------------------------------- syncing a list of items

def find_folder(items, trail):
    cur = items
    for name in trail:
        nxt = next((i for i in cur if i['name'] == name and 'item' in i), None)
        if nxt is None:
            nxt = {'name': name, 'item': []}
            cur.append(nxt)
        cur = nxt['item']
    return cur


def prune_items(items, doomed):
    items[:] = [i for i in items if id(i) not in doomed]
    for i in items:
        if 'item' in i:
            prune_items(i['item'], doomed)
    items[:] = [i for i in items if 'item' not in i or i['item']]


def foreign(raw, own):
    """A request to another service (the sign in requests of the auth service, say) is not ours to check."""
    m = re.match(r'\{\{(base[^}]*)\}\}', raw)
    return bool(m) and m.group(1) not in own


def sync_items(items, endpoints, maker, variables, scope=''):
    """Adds the missing requests to items (folders and requests). Returns (added, stale)."""
    own = {maker.base_var} | {v for _, v in maker.bases} | ({'base_sandbox', 'base_live', 'base_provisioning', 'base_env'} if maker.bases else set())
    reqs = [(trail, it, request_path(raw_url(it['request']), variables), it['request']['method'].upper()) for trail, it in flat(items)
            if not foreign(raw_url(it['request']), own)]
    if scope:   # only the requests under this path are checked (the commercial collection also holds a few wallet owner requests)
        reqs = [r for r in reqs if '/' + '/'.join(r[2]) == scope or ('/' + '/'.join(r[2])).startswith(scope + '/')]
    esegs = [[s for s in ep['path'].split('/') if s] for ep in endpoints]
    covered, votes, owner = set(), {}, {}
    for idx, (trail, it, segs, method) in enumerate(reqs):
        best, score = None, -1
        for j, ep in enumerate(endpoints):
            sc = endpoint_matches(esegs[j], method if '**' in esegs[j] else ep['method'], segs, method)
            if sc > score:
                best, score = j, sc
        if best is not None:
            covered.add(best)
            votes.setdefault((endpoints[best]['controller'], esegs[best][0] if esegs[best] else ''), []).append(tuple(trail))
            owner[idx] = best
    stale = [(trail, it) for idx, (trail, it, segs, method) in enumerate(reqs)
             if idx not in owner and not raw_url(it['request']).startswith('http') and not (segs and segs[0] == 'actuator')]
    added = []
    for j, ep in enumerate(endpoints):
        if j in covered or '**' in esegs[j]:
            continue
        first = esegs[j][0] if esegs[j] else ''
        same = votes.get((ep['controller'], first))   # the folder of the requests of this controller on the same prefix
        label = controller_label(ep['controller'])
        trail = max(sorted(set(same)), key=same.count) if same else ((label,) if maker.plain else ('More endpoints', label))
        mates = [it for idx, (t, it, s, m) in enumerate(reqs) if idx in owner and endpoints[owner[idx]]['controller'] == ep['controller']]
        sibling = next((it for idx, (t, it, s, m) in enumerate(reqs) if idx in owner and endpoints[owner[idx]]['controller'] == ep['controller']
                        and s and s[0] == first), mates[0] if mates else None)
        if sibling is None:
            sibling = next((it for t, it, s, m in reqs if tuple(t) == tuple(trail)), None)
        folder = find_folder(items, list(trail))
        req = maker.make(ep, template=sibling)
        if req['name'] in {i['name'] for i in folder}:
            req['name'] += ' (' + '/'.join(esegs[j][-2:]) + ')'
        folder.append(req)
        added.append((trail, req))
        votes.setdefault((ep['controller'], first), []).append(tuple(trail))
    return added, stale


# ---------------------------------------------------------------- environments

def referenced_variables(doc):
    out = []
    for m in re.finditer(r'\{\{([^}$]+)\}\}', json.dumps(doc)):
        n = m.group(1).strip()
        if n not in out and not n.startswith('{') and ' ' not in n:
            out.append(n)
    return out


def environment_defaults(env):
    return {v['key']: {'value': v.get('value', ''), 'type': v.get('type', 'default')} for v in (env['values'] if env else [])}


def sync_environment(path, name, doc, defaults, base_values, label, fixes=None):
    """Creates the environment, or adds the variables the collection uses. Values that exist are kept."""
    loaded = read_json(path)
    env, indent = loaded if loaded else ({'id': str(uuid.uuid4()), 'name': name, 'values': [], '_postman_variable_scope': 'environment',
                                          '_postman_exported_using': 'Postman'}, 2)
    have = {v['key']: v for v in env['values']}
    added, fixed = [], []
    for n, value in (fixes or {}).items():
        if n in have and have[n].get('value') == value[0]:
            have[n]['value'] = value[1]
            fixed.append(n)
    for n in list(base_values) + referenced_variables(doc):
        if n in have:
            continue
        value = base_values.get(n, defaults.get(n, {}).get('value', collection_variables(doc).get(n, '')))
        secret = bool(SECRET_NAME.search(n)) and not n.endswith('_email') and 'url' not in n
        env['values'].append({'key': n, 'value': '' if secret else value, 'type': 'secret' if secret else 'default', 'enabled': True})
        have[n] = env['values'][-1]
        added.append(n)
    if (added or fixed or not loaded) and write_json(path, env, indent):
        CHANGED.append(path)
        say(f"  {label}: environment {os.path.basename(path)}: {'created with' if not loaded else 'added'} {len(added)} variable(s)"
            + (f', corrected {len(fixed)} port default(s)' if fixed else ''))
    return env


# ---------------------------------------------------------------- the run

CHANGED = []
PORT_FIXES = {'base_url_m_service': ('http://localhost:8085', 'http://localhost:8081'),
              'base_url_property': ('http://localhost:8086', 'http://localhost:8085'),
              'base_url_c2b_hakikisha': ('http://localhost:8087', 'http://localhost:8090')}
DESCRIPTION_FIXES = [
    ('| Messenger Service | `base_url_m_service` | `http://localhost:8085` |', '| Messenger Service | `base_url_m_service` | `http://localhost:8081` |'),
    ('| Property Service | `base_url_property` | `http://localhost:8086` |', '| Property Service | `base_url_property` | `http://localhost:8085` |'),
    ('| C2B Hakikisha Service | `base_url_c2b_hakikisha` | `http://localhost:8087` |',
     '| C2B Hakikisha Service | `base_url_c2b_hakikisha` | `http://localhost:8090` |\n| Developer Service | `base_url_dev` | `http://localhost:8091` |\n| AI Service | `base_url_ai` | `http://localhost:8092` |'),
    ("Only the auth (8080) and wallet (8084) ports come from the services' own configuration. Change the others to match your setup.",
     "The defaults are the ports in each service's `application.yml`. Change them if yours differ."),
]


def readme_for(key, cfg, stems):
    name = cfg['name']
    files = '\n'.join(f'| `{f}` | {what} |' for f, what in stems)
    lines = [f'# Postman: {name} service', '',
             f"Requests for every endpoint of the {name} service, and the environment that goes with them.", '',
             '| File | What it is |', '|---|---|', files, '',
             '## Use', '',
             '1. In Postman choose Import and select the collection and its environment.',
             f"2. Select the **Premisave {name} Local** environment. `{cfg['var']}` is `http://localhost:{cfg['port']}`: change it if your port differs.",
             ]
    if key == 'developer':
        lines += ['3. Fill in `developer_email` and `developer_password`, run **Sign up** and **Sign in** (folder 00). The script saves `access_token`.']
    elif key == 'auth':
        lines += ['3. Run **Authentication > Sign up**, **Verify email** and **Sign in (email and password)**. The script saves `token`; every request uses it.',
                  '4. Admin and staff requests use `admin_token`, `finance_token`, `operations_token` or `support_token`. Run **Sign in by role** first.']
    else:
        lines += ['3. Fill in `email` and `password` and run **00 Sign in > Sign in (email and password)**. The script saves `token`; every request uses it.',
                  '   The accounts live in the auth service, so `base_url` must point at it (default `http://localhost:8080`).',
                  '4. Admin and staff requests use `admin_token`, `finance_token`, `operations_token` or `support_token`. Run **Sign in by role** first.']
    if key == 'wallet':
        lines += ['', 'The commercial API collection (merchants, payments, payouts, subscriptions) has its own **Premisave Commercial Sandbox** and **Premisave Commercial Live** environments.']
    lines += ['',
              'Ids that a request needs, such as `listing_id`, are collection variables: paste the id from an earlier answer once and every request that uses it picks it up.',
              'Secrets (passwords, tokens, keys) are marked secret in the environment. Do not share an environment file that has them filled in.',
              '',
              '## Keeping it up to date', '',
              'Run this in the AI service repository, with all the service repositories next to it:', '',
              '```', 'python3 tool/postman_sync.py            # shows what is missing', 'python3 tool/postman_sync.py --write    # adds a request for every endpoint that has none', '```', '',
              'Requests that exist are never changed. Add `--prune` to also remove requests whose endpoint no longer exists.']
    return '\n'.join(lines) + '\n'


def describe(key, cfg):
    text = [f"# Premisave {cfg['name']} Service", '', SUMMARIES[key], '', '## Quick start', '',
            f"1. Import this collection and **Premisave {cfg['name']} Local**, then select that environment.",
            f"2. The service answers on `{{{{{cfg['var']}}}}}` (default `http://localhost:{cfg['port']}`)."]
    if key == 'developer':
        text += ['3. Fill in `developer_email` and `developer_password`, run **00 Email and password > Sign up** and **Sign in**. The script saves `access_token`.']
    elif key != 'auth':
        text += ['3. Fill in `email` and `password`, then run **00 Sign in > Sign in (email and password)**. The script saves `token`, and every request uses it.',
                 '   The accounts live in the auth service, so `base_url` must point at it (default `http://localhost:8080`).',
                 '   Admin and staff requests use `admin_token`, `finance_token`, `operations_token` or `support_token`. Run **Sign in by role** first.']
    else:
        text += ['3. Run **Authentication > Sign up**, **Verify email** and **Sign in (email and password)**. The script saves `token`.']
    text += ['', 'Requests added by `tool/postman_sync.py` list the controller access rule in their description.',
             'Run `python3 tool/postman_sync.py` (in the AI service repository) to add the requests of new endpoints.']
    return '\n'.join(text)


def main():
    scans = {k: scan_service(k, cfg) for k, cfg in SERVICES.items()}
    for k in [k for k, s in scans.items() if s is None]:
        say(f'skip {k}: repository not found under {ROOT}')
    postman_dir = lambda k: os.path.join(PROJECT if k == 'ai' else os.path.join(ROOT, SERVICES[k]['repo']), 'postman')
    loaded = read_json(os.path.join(postman_dir('auth'), COMBINED_FILE))
    combined, cindent = loaded if loaded else (None, '\t')
    env_loaded = read_json(os.path.join(postman_dir('auth'), COMBINED_ENV))
    defaults = environment_defaults(env_loaded[0] if env_loaded else None)
    for k, cfg in SERVICES.items():
        defaults.setdefault(cfg['var'], {'value': f"http://localhost:{cfg['port']}", 'type': 'default'})
    known = set(defaults) | (set(collection_variables(combined)) if combined else set())
    sections = {i['name']: i for i in combined['item']} if combined else {}
    events = combined.get('event') if combined else None
    bearer = {'type': 'bearer', 'bearer': [{'key': 'token', 'value': '{{token}}', 'type': 'string'}]}
    sign_in = None
    if 'Auth Service' in sections:
        folder = next((f for f in sections['Auth Service']['item'] if f['name'] == 'Authentication'), None)
        if folder:
            keep = [i for i in folder['item'] if i['name'] in ('Sign in (email and password)', 'Sign in by role')]
            sign_in = {'name': '00 Sign in', 'description': 'The accounts live in the auth service. Sign in here once: the script saves the token every other request uses.',
                       'item': copy.deepcopy(keep)}

    def finish(path, doc, indent, label, added, stale, doomed):
        if PRUNE and doomed:
            prune_items(doc['item'], doomed)
        if write_json(path, doc, indent):
            CHANGED.append(path)
        for trail, req in added:
            say(f"  + {label}: {' / '.join(trail)} / {req['name']}   [{req['request']['method']} {req['request']['url']['raw'].split('?')[0]}]")
        for trail, it in stale:
            say(f"  {'- removed' if PRUNE else '?'} {label}: no endpoint for {' / '.join(trail)} / {it['name']}   [{it['request']['method']} {raw_url(it['request'])}]")

    def run_sync(key, items, doc_vars, plain, commercial=None, doc_for_vars=None):
        cfg = SERVICES[key]
        eps = scans[key]['endpoints']
        if key == 'wallet':
            eps = [e for e in eps if is_commercial(e) == bool(commercial)]
        kind = 'commercial' if commercial else key
        bases = [('/internal/commercial/v1/{env}', 'base_env'), ('/internal/commercial/v1', 'base_provisioning')] if commercial else []
        maker = Maker(kind, scans[key], known | set(doc_vars), cfg['var'], bases, inherit=(key == 'developer' or bool(commercial)), plain=plain)
        added, stale = sync_items(items, eps, maker, dict(doc_vars), '/internal/commercial' if commercial else '')
        return added, stale

    made = {}
    for key, cfg in SERVICES.items():
        if scans[key] is None:
            continue
        label = cfg['name']
        plans = [('', f"Premisave_{label.replace(' ', '_')}_Service", f"Premisave_{label.replace(' ', '_')}_Local", False)]
        if key == 'wallet':
            plans.append(('Commercial ', 'Premisave_Commercial_API', None, True))
        doc_stems = []
        for tag, stem, env_stem, commercial in plans:
            path = os.path.join(postman_dir(key), stem + '.postman_collection.json')
            loaded = read_json(path)
            if loaded:
                doc, indent = loaded
            else:
                indent = 2
                seeded = key in ('auth', 'listing', 'property', 'messenger', 'wallet', 'c2b') and cfg['folder'] in sections
                items = copy.deepcopy(sections[cfg['folder']]['item']) if seeded else []
                if sign_in and key not in ('auth', 'developer') and not commercial:
                    items.insert(0, copy.deepcopy(sign_in))
                doc = {'info': {'_postman_id': str(uuid.uuid4()), 'name': f'Premisave {tag}{label} Service' if not commercial else 'Premisave Commercial API',
                                'description': describe(key, cfg), 'schema': SCHEMA}, 'item': items}
                if key != 'developer':
                    doc['auth'] = copy.deepcopy(bearer)
                    if events:
                        doc['event'] = copy.deepcopy(events)
                doc['variable'] = []
                say(f'  {label}: new collection {stem}.postman_collection.json' + ('' if seeded else ' (built from the controllers)'))
            variables = collection_variables(doc)
            variables.setdefault(cfg['var'], f"http://localhost:{cfg['port']}")
            plain = key == 'ai'
            before = {r['name'] for _, r in flat(doc['item'])}
            added, stale = run_sync(key, doc['item'], variables, plain, commercial)
            if commercial and 'base_env' not in variables:
                pass
            have = {v['key'] for v in doc.get('variable', [])}
            for n in referenced_variables({'item': doc['item']}) + [cfg['var']]:
                if n not in have and not n.startswith('{'):
                    doc.setdefault('variable', []).append({'key': n, 'value': variables.get(n, defaults.get(n, {}).get('value', '')), 'type': 'string'})
                    have.add(n)
            doomed = {id(it) for _, it in stale} if PRUNE else set()
            finish(path, doc, indent, label + (' (commercial)' if commercial else ''), added, stale, doomed)
            made[(key, bool(commercial))] = doc
            doc_stems.append((stem + '.postman_collection.json', f"The requests of the {label} service" + (' for merchants and payment providers' if commercial else '')))
            if env_stem:
                doc_stems.append((env_stem + '.postman_environment.json', 'Its local environment'))
                base_values = {cfg['var']: f"http://localhost:{cfg['port']}"}
                if key != 'auth':
                    base_values['base_url'] = 'http://localhost:8080'
                sync_environment(os.path.join(postman_dir(key), env_stem + '.postman_environment.json'), f'Premisave {label} Local',
                                 doc, defaults, base_values, label)

        readme = os.path.join(postman_dir(key), 'README.md')
        if key == 'auth':
            doc_stems.append((COMBINED_FILE, 'Every service in one collection (with the Premisave Local environment below)'))
            doc_stems.append((COMBINED_ENV, 'The environment of that collection'))
        if not os.path.isfile(readme):
            if WRITE:
                os.makedirs(os.path.dirname(readme), exist_ok=True)
                with open(readme, 'w', encoding='utf-8') as fh:
                    fh.write(readme_for(key, cfg, doc_stems))
            CHANGED.append(readme)
            say(f'  {label}: new postman/README.md')

    # ---- the collection of every service, in the auth repository
    if combined is not None and scans['auth'] is not None:
        order = [k for k in ('auth', 'listing', 'property', 'messenger', 'wallet', 'c2b', 'developer', 'ai') if scans[k] is not None]
        have = {v['key'] for v in combined.get('variable', [])}
        commercial_doc = made.get(('wallet', True))
        if commercial_doc is not None and 'wallet' in order:
            section = sections.get(COMMERCIAL_FOLDER)
            if section is None:
                section = {'name': COMMERCIAL_FOLDER,
                           'description': 'The merchant and payment provider API of the wallet service (merchants, payments, payouts, subscriptions). '
                                          'It is called by the developer service, so these requests carry the internal api key and the app headers '
                                          'instead of the user token, and they are signed when signing_secret is set.',
                           'auth': {'type': 'noauth'}, 'event': copy.deepcopy(commercial_doc.get('event', [])),
                           'item': copy.deepcopy(commercial_doc['item'])}
                combined['item'].append(section)
                sections[COMMERCIAL_FOLDER] = section
                for v in commercial_doc.get('variable', []):
                    if v['key'] not in have:
                        combined.setdefault('variable', []).append(copy.deepcopy(v))
                        have.add(v['key'])
                say(f'  combined: new folder {COMMERCIAL_FOLDER}')
        cvars = collection_variables(combined)
        all_added, all_stale = [], []
        for key in order:
            cfg = SERVICES[key]
            section = sections.get(cfg['folder'])
            if section is None:
                section = {'name': cfg['folder'], 'item': copy.deepcopy([i for i in made[(key, False)]['item'] if i['name'] != '00 Sign in'])}
                combined['item'].append(section)
                sections[cfg['folder']] = section
                for v in made[(key, False)].get('variable', []):
                    if v['key'] not in have:
                        combined.setdefault('variable', []).append(v)
                        have.add(v['key'])
                say(f"  combined: new folder {cfg['folder']}")
            variables = dict(cvars)
            variables.setdefault(cfg['var'], f"http://localhost:{cfg['port']}")
            added, stale = run_sync(key, section['item'], variables, False, False)
            doomed = {id(it) for _, it in stale} if PRUNE else set()
            if PRUNE and doomed:
                prune_items(section['item'], doomed)
            all_added += [(cfg['folder'],) + (t, r) for t, r in added]
            all_stale += [(cfg['folder'],) + (t, i) for t, i in stale]
        if COMMERCIAL_FOLDER in sections:
            section = sections[COMMERCIAL_FOLDER]
            added, stale = run_sync('wallet', section['item'], dict(collection_variables(combined)), False, True)
            if PRUNE and stale:
                prune_items(section['item'], {id(it) for _, it in stale})
            all_added += [(COMMERCIAL_FOLDER,) + (t, r) for t, r in added]
            all_stale += [(COMMERCIAL_FOLDER,) + (t, i) for t, i in stale]
        for n in referenced_variables({'item': combined['item']}):
            if n not in have:
                combined.setdefault('variable', []).append({'key': n, 'value': defaults.get(n, {}).get('value', ''), 'type': 'string'})
                have.add(n)
        for v in combined.get('variable', []):
            if v['key'] in PORT_FIXES and v.get('value') == PORT_FIXES[v['key']][0]:
                v['value'] = PORT_FIXES[v['key']][1]
        desc = combined['info'].get('description', '')
        for old, new in DESCRIPTION_FIXES:
            desc = desc.replace(old, new)
        combined['info']['description'] = desc
        if write_json(os.path.join(postman_dir('auth'), COMBINED_FILE), combined, cindent):
            CHANGED.append(os.path.join(postman_dir('auth'), COMBINED_FILE))
        for folder, trail, r in all_added:
            say(f"  + premisave-backend: {folder} / {' / '.join(trail)} / {r['name']}   [{r['request']['method']} {r['request']['url']['raw'].split('?')[0]}]")
        for folder, trail, i in all_stale:
            say(f"  {'- removed' if PRUNE else '?'} premisave-backend: {folder} / {' / '.join(trail)} / {i['name']}   [{i['request']['method']} {raw_url(i['request'])}]")
        combined_env = sync_environment(os.path.join(postman_dir('auth'), COMBINED_ENV), 'Premisave Local', combined, defaults, {}, 'premisave-backend', PORT_FIXES)
        spread(combined, cindent, combined_env, postman_dir, order)


def spread(combined, indent, env, postman_dir, order):
    """Puts the collection of every service, and its environment, into the postman folder of every other repository."""
    homes = {k: postman_dir(k) for k in order if k != 'auth'}
    for repo in EXTRA_REPOS:
        if os.path.isdir(os.path.join(ROOT, repo)):
            homes[repo] = os.path.join(ROOT, repo, 'postman')
    for name, home in homes.items():
        for fname, doc in ((COMBINED_FILE, combined), (COMBINED_ENV, env)):
            if write_json(os.path.join(home, fname), doc, indent):
                CHANGED.append(os.path.join(home, fname))
                say(f'  {name}: {fname} brought up to date')
        readme = os.path.join(home, 'README.md')
        rows = [(COMBINED_FILE, 'Every service in one collection, including the wallet commercial API'),
                (COMBINED_ENV, 'The environment of that collection')]
        text = open(readme, encoding='utf-8').read() if os.path.isfile(readme) else None
        if text is None:
            body = ['# Postman', '', 'The requests of every Premisave microservice in one collection, and the environment that goes with them.', '',
                    '| File | What it is |', '|---|---|'] + [f'| `{f}` | {w} |' for f, w in rows] + [
                    '', '## Use', '',
                    '1. In Postman choose Import and select the collection and its environment.',
                    '2. Select the **Premisave Local** environment and fill in `email` and `password`. The collection description lists the port of every service.',
                    '3. Run **Auth Service > Authentication > Sign in (email and password)**. The script saves `token`; every request uses it.', '',
                    '## Keeping it up to date', '',
                    'Run this in the AI service repository, with all the repositories next to it:', '',
                    '```', 'python3 tool/postman_sync.py            # shows what is missing', 'python3 tool/postman_sync.py --write    # adds a request for every endpoint that has none and refreshes the copies', '```']
            new = '\n'.join(body) + '\n'
        elif COMBINED_FILE in text:
            continue
        else:
            lines = text.split('\n')
            last = max((i for i, l in enumerate(lines) if l.startswith('| `')), default=None)
            if last is None:
                continue
            lines[last + 1:last + 1] = [f'| `{f}` | {w} |' for f, w in rows]
            new = '\n'.join(lines)
        if WRITE:
            with open(readme, 'w', encoding='utf-8') as fh:
                fh.write(new)
        CHANGED.append(readme)
        say(f'  {name}: postman/README.md lists the complete collection')


if __name__ == '__main__':
    main()
    print()
    print(('Wrote' if WRITE else 'Would write') + f' {len(CHANGED)} file(s).' + ('' if WRITE else ' Run again with --write to save them.'))
