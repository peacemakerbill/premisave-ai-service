#!/usr/bin/env python3
"""Reads the controllers of every Premisave service and writes the endpoint catalogue the AI agent searches.

Usage:  python3 tool/scan_services.py [ROOT] [OUT_DIR]

ROOT    the folder that holds the service repositories (default: the folder above this project)
OUT_DIR where the catalogue is written (default: src/main/resources/catalog)

One JSON file is written per service, plus services.json. Nothing is executed and no service has to run: the controllers are read
as text. Run it again after a service gains endpoints, then rebuild, or point AI_CATALOG_DIR at the output folder.
"""
import json, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = sys.argv[1] if len(sys.argv) > 1 else os.path.dirname(os.path.dirname(HERE))
OUT = sys.argv[2] if len(sys.argv) > 2 else os.path.join(os.path.dirname(HERE), 'src/main/resources/catalog')

# id, folder, what it does, how callers sign in
SERVICES = [
    ('auth', 'premisave_auth_service', 'Accounts, sign in, profiles, applications to become a home owner or technician, security, people search and administration.', 'premisave'),
    ('messenger', 'premisave-messenger-service', 'Chats, groups, messages, statuses, calls and notifications.', 'premisave'),
    ('listing', 'premisave-listing-service', 'Property listings, search, bookings, interests, promotions and moderation.', 'premisave'),
    ('wallet', 'premisave-wallet-service', 'Wallets, deposits, withdrawals, transfers, payments, M-Pesa, cards, statements and finance administration.', 'premisave'),
    ('property', 'premisave-property-management-service', 'Properties, units, leases, tenants, rent, bills, maintenance, work orders, inspections, notices, technicians and reports.', 'premisave'),
    ('c2b', 'premisave-c2b-hakikisha-service-m-pesa', 'M-Pesa name lookup for staff.', 'premisave'),
    ('developer', 'premisave-developer-service', 'Developer accounts, apps, API keys, businesses and transfers.', 'developer'),
]

MAPPING = re.compile(r'@(Get|Post|Put|Patch|Delete|Request)Mapping\s*(?:\(([^)]*)\))?')
CLASS_RE = re.compile(r'^\s*(?:public\s+)?(?:final\s+)?(?:abstract\s+)?(class|record|enum|interface)\s+(\w+)')


def strings(args):
    return re.findall(r'"([^"]*)"', args or '')


def join(a, b):
    p = (a.rstrip('/') + '/' + b.lstrip('/')).replace('//', '/')
    p = re.sub(r'\{(\w+):[^}]*\}', r'{\1}', p)
    if len(p) > 1:
        p = p.rstrip('/')
    return p if p.startswith('/') else '/' + p


def brace_list(text):
    """The text of a leading {...} array, up to the closing brace that is not inside a string."""
    in_str = False
    for k, ch in enumerate(text):
        if ch == '"':
            in_str = not in_str
        elif ch == '}' and not in_str:
            return text[:k]
    return text


def path_of(args):
    if not args:
        return ['']
    m = re.search(r'(?:value|path)\s*=\s*\{([^}]*)\}', args)
    if m:
        return strings(m.group(1)) or ['']
    m = re.search(r'(?:value|path)\s*=\s*"([^"]*)"', args)
    if m:
        return [m.group(1)]
    if args.lstrip().startswith('{'):      # an array of paths: {"/a", "/b"}
        return strings(brace_list(args.lstrip())) or ['']
    first = args.split(',')[0]
    s = strings(first)
    return s[:1] if s and not re.search(r'\bmethod\s*=', first) else ['']


def comment_before(lines, i):
    """The Javadoc or line comments right above line i (an annotation), joined into one sentence."""
    out = []
    j = i - 1
    while j >= 0 and lines[j].strip().startswith('@') and '(' not in lines[j]:
        j -= 1
    while j >= 0:
        t = lines[j].strip()
        if t.startswith('*/'):
            j -= 1
            while j >= 0 and not lines[j].strip().startswith('/**') and not lines[j].strip().startswith('/*'):
                out.append(re.sub(r'^\*\s?', '', lines[j].strip()))
                j -= 1
            break
        if t.startswith('//'):
            out.append(t[2:].strip())
            j -= 1
            continue
        if t.startswith('*'):
            out.append(re.sub(r'^\*\s?', '', t))
            j -= 1
            continue
        break
    text = ' '.join(reversed(out))
    text = re.sub(r'\{@\w+\s+([^}]*)\}', r'\1', text)
    text = re.sub(r'<[^>]+>', '', text)
    text = re.sub(r'@(param|return|throws)\b.*', '', text)
    text = re.sub(r'\s+', ' ', text).strip(' -*/')
    return text[:300]


def fields_of(types, name, depth=0, seen=None):
    """Shallow field list of a request DTO: name:type, with required marks when validation annotations say so."""
    seen = seen or set()
    base = re.sub(r'<.*', '', name).strip()
    if base in seen or base not in types or depth > 1:
        return None
    seen.add(base)
    kind, body = types[base]
    out = []
    if kind == 'record':
        m = re.search(r'record\s+' + base + r'\s*(?:<[^>]*>)?\s*\((.*?)\)\s*(?:implements[^{]*)?\{', body, re.S)
        if m:
            comps = re.split(r',\s*(?![^<(]*[>)])', m.group(1))
            for c in comps:
                c = c.strip()
                if not c:
                    continue
                req = bool(re.search(r'@(NotNull|NotBlank|NotEmpty)', c))
                c = re.sub(r'@\w+(\([^)]*\))?\s*', '', c).strip()
                parts = c.rsplit(None, 1)
                if len(parts) == 2:
                    out.append((parts[1], simple(parts[0]), req))
    else:
        pending = []
        for line in body.split('\n'):
            s = line.strip()
            if s.startswith('@'):
                pending.append(s)
                continue
            m = re.match(r'(?:private|protected|public)\s+(?:final\s+)?([\w<>,.?\[\] ]+?)\s+(\w+)\s*(?:=[^;]*)?;', s)
            if m and 'static' not in s:
                req = any(re.search(r'@(NotNull|NotBlank|NotEmpty)', p) for p in pending)
                out.append((m.group(2), simple(m.group(1)), req))
            if s and not s.startswith('@'):
                pending = []
    return out


def simple(t):
    t = t.strip()
    t = re.sub(r'\bjava\.\w+\.', '', t)
    return {'String': 'string', 'Integer': 'integer', 'int': 'integer', 'Long': 'integer', 'long': 'integer', 'Double': 'number', 'double': 'number',
            'BigDecimal': 'number', 'Boolean': 'boolean', 'boolean': 'boolean', 'LocalDate': 'date', 'LocalDateTime': 'datetime', 'Instant': 'datetime'}.get(t, t)


def read_types(repo):
    types = {}
    for d, _, fs in os.walk(os.path.join(repo, 'src/main/java')):
        for f in fs:
            if not f.endswith('.java'):
                continue
            src = open(os.path.join(d, f), encoding='utf-8', errors='ignore').read()
            for m in re.finditer(r'(?m)^\s*(?:public\s+)?(?:static\s+)?(?:final\s+)?(class|record|enum)\s+(\w+)', src):
                types.setdefault(m.group(2), (m.group(1), src[m.start():]))
    return types


def params(sig, types):
    body, query, path, headers, parts = None, [], [], [], []
    for m in re.finditer(r'@(RequestBody|RequestParam|PathVariable|RequestPart|RequestHeader|ModelAttribute)\s*(\(([^)]*)\))?\s*(?:@\w+(?:\([^)]*\))?\s*)*(?:final\s+)?([\w<>,.?\[\] ]+?)\s+(\w+)\s*(?=[,)])', sig):
        kind, args, typ, var = m.group(1), m.group(3) or '', m.group(4).strip(), m.group(5)
        name = (re.search(r'(?:value|name)\s*=\s*"([^"]*)"', args) or re.match(r'\s*"([^"]*)"', args))
        name = name.group(1) if name else var
        required = 'required = false' not in args and 'defaultValue' not in args
        dv = re.search(r'defaultValue\s*=\s*"([^"]*)"', args)
        if kind == 'RequestBody':
            body = typ
        elif kind == 'RequestParam' and 'MultipartFile' in typ:
            parts.append({'name': name, 'type': 'file', 'required': required})
        elif kind == 'RequestParam':
            query.append({'name': name, 'type': simple(typ), 'required': required, **({'default': dv.group(1)} if dv else {})})
        elif kind == 'PathVariable':
            path.append(name)
        elif kind == 'RequestPart':
            parts.append({'name': name, 'type': simple(typ), 'required': required})
        elif kind == 'RequestHeader':
            headers.append(name)
        elif kind == 'ModelAttribute':
            f = fields_of(types, typ)
            for fn, ft, _ in (f or []):
                query.append({'name': fn, 'type': ft, 'required': False})
    return body, query, path, headers, parts


def signature(lines, i):
    """From the mapping annotation at line i to the brace that opens the method body. Braces inside a string (the {id} of a path)
    or inside parentheses (an array of paths) do not count. Returns the line of that brace and the text before it."""
    text, depth, in_str, j = '', 0, False, i
    while j < len(lines):
        line = lines[j]
        k = 0
        while k < len(line):
            ch = line[k]
            if in_str:
                if ch == '\\':
                    k += 1
                elif ch == '"':
                    in_str = False
            elif ch == '"':
                in_str = True
            elif ch == '(':
                depth += 1
            elif ch == ')':
                depth -= 1
            elif ch == '{' and depth <= 0:
                return j, text + ' ' + line[:k].strip()
            k += 1
        text += ' ' + line.strip()
        j += 1
    return j, text


def scan(service, folder, summary, auth):
    repo = os.path.join(ROOT, folder)
    if not os.path.isdir(repo):
        print('skip', service, '(not found at', repo + ')')
        return None
    types = read_types(repo)
    endpoints = []
    for d, _, fs in os.walk(os.path.join(repo, 'src/main/java')):
        for f in sorted(fs):
            if not f.endswith('Controller.java'):
                continue
            src = open(os.path.join(d, f), encoding='utf-8', errors='ignore').read()
            if '@RestController' not in src and '@Controller' not in src:
                continue
            lines = src.split('\n')
            cls = re.search(r'(?m)^\s*(?:public\s+)?(?:final\s+)?class\s+\w+', src)
            head = src[:cls.start()] if cls else ''
            cms = list(re.finditer(r'@RequestMapping\s*(?:\(([^)]*)\))?', head))
            bases = path_of(cms[-1].group(1))[:1] if cms else ['']   # a controller on two prefixes: the first is the public one
            class_roles = re.search(r'@PreAuthorize\(\s*"([^"]*)"\s*\)\s*(?:@\w+(?:\([^)]*\))?\s*)*(?:public\s+)?class', src)
            for i, line in enumerate(lines):
                m = MAPPING.search(line)
                if not m or m.group(1) == 'Request' and 'method' not in (m.group(2) or ''):
                    continue
                if re.match(r'\s*@RequestMapping', line) and not re.search(r'method\s*=', line):
                    continue
                verb = m.group(1).upper()
                args = m.group(2) or ''
                if verb == 'REQUEST':
                    mm = re.search(r'RequestMethod\.(\w+)', args)
                    verb = mm.group(1) if mm else 'GET'
                # the method signature: from the annotation line to the opening brace
                j, sig = signature(lines, i)
                # annotations that sit between the mapping and the signature (e.g. @PreAuthorize) are part of the text above
                window = ' '.join(l.strip() for l in lines[max(0, i - 4):j + 1])
                role = re.search(r'@PreAuthorize\(\s*"([^"]*)"', window) or class_roles
                name = re.search(r'\b(\w+)\s*\(', sig.split(')')[0].split('@' + m.group(1) + 'Mapping')[-1] if False else re.sub(r'^.*?\)\s*(?=\w[\w<>,.? \[\]]*\s+\w+\s*\()', '', sig))
                body, query, path_vars, headers, parts = params(sig, types)
                summary_text = comment_before(lines, i)
                for base in bases:
                    for p in path_of(args):
                        full = join(base, p)
                        entry = {'method': verb, 'path': full}
                        if summary_text:
                            entry['summary'] = summary_text
                        if role:
                            r = role.group(1)
                            entry['access'] = re.sub(r'\s+', ' ', r)
                        template_vars = re.findall(r'\{(\w+)\}', full)
                        if template_vars:
                            entry['pathVariables'] = template_vars
                        if query:
                            entry['query'] = query
                        if body:
                            fl = fields_of(types, body)
                            entry['body'] = {'type': simple(body)}
                            if fl:
                                entry['body']['fields'] = [{'name': n, 'type': t, 'required': r} for n, t, r in fl][:40]
                        if parts:
                            entry['multipart'] = parts
                        entry['controller'] = f.replace('.java', '')
                        endpoints.append(entry)
    seen, unique = set(), []
    for e in endpoints:
        k = (e['method'], e['path'])
        if k not in seen:
            seen.add(k)
            unique.append(e)
    unique.sort(key=lambda e: (e['path'], e['method']))
    return {'service': service, 'summary': summary, 'auth': auth, 'endpoints': unique}


def main():
    os.makedirs(OUT, exist_ok=True)
    index = []
    for service, folder, summary, auth in SERVICES:
        doc = scan(service, folder, summary, auth)
        if doc is None:
            continue
        with open(os.path.join(OUT, service + '.json'), 'w') as fh:
            json.dump(doc, fh, indent=1, ensure_ascii=False)
        index.append({'service': service, 'summary': summary, 'auth': auth, 'endpoints': len(doc['endpoints'])})
        print(f"{service:10} {len(doc['endpoints']):4} endpoints")
    with open(os.path.join(OUT, 'services.json'), 'w') as fh:
        json.dump(index, fh, indent=1)
    print('written to', OUT)


if __name__ == '__main__':
    main()
