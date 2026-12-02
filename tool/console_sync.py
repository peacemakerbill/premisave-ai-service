#!/usr/bin/env python3
"""Keeps the test console of every Premisave repository in step with its Postman collection.

Usage:  python3 tool/console_sync.py [ROOT] [--write]

ROOT     the folder that holds the service repositories (default: the folder above this project)
--write  save the changes; without it the script only prints what it would do

Every console gets two pages from one shared module (tool/console-kit/kit.js):

  Admin settings   the settings of the service: value in force, where it comes from, save and "use .env value"
                   (not in the C2B Hakikisha console: that service has no runtime settings)
  Every request    every request of the service's Postman collection, editable and sendable with the console's own sign in

The module, the list of requests and a small adapter (tool/console-kit/adapters/<console>.js, what only that console knows:
its addresses, variables and signed in accounts) are written into the console's html between marker comments, so the tool
can be run again after the Postman collections change and only replaces what is between the markers.

Run tool/postman_sync.py --write first, so the collections are complete, then this tool.
"""
import json, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
PROJECT = os.path.dirname(HERE)
KIT = os.path.join(HERE, 'console-kit')
ARGS = [a for a in sys.argv[1:] if not a.startswith('--')]
WRITE = '--write' in sys.argv
ROOT = ARGS[0] if ARGS else os.path.dirname(PROJECT)

KIT_BEGIN, KIT_END = '<!-- premisave-kit:begin -->', '<!-- premisave-kit:end -->'
AD_BEGIN, AD_END = '/* premisave-kit:adapter begin */', '/* premisave-kit:adapter end */'
BOOT_LAST_RENDER = '\nrenderApp();\n'

CONSOLES = [
    dict(key='auth', repo='premisave_auth_service', file='test-client/auth-console.html', adapter='auth.js', boot=BOOT_LAST_RENDER,
         collections=[('premisave_auth_service', 'Premisave_Auth_Service', '')]),
    dict(key='listing', repo='premisave-listing-service', file='test-client/premisave-listing-console.html', adapter='listing.js',
         boot='/* ====================== boot ====================== */', collections=[('premisave-listing-service', 'Premisave_Listing_Service', '')]),
    dict(key='property', repo='premisave-property-management-service', file='test-client/premisave-property-console.html', adapter='property.js',
         boot='/* ---------- boot ---------- */', collections=[('premisave-property-management-service', 'Premisave_Property_Service', '')],
         edits=[("slug === 'explorer' ? explorerPage()", "slug === 'kit-settings' ? kitPage('settings') : slug === 'kit-requests' ? kitPage('requests') : slug === 'explorer' ? explorerPage()"),
                ("property: 'http://localhost:8086'", "property: 'http://localhost:8085'")]),
    dict(key='wallet', repo='premisave-wallet-service', file='test-client/wallet-console.html', adapter='wallet.js', boot=BOOT_LAST_RENDER,
         collections=[('premisave-wallet-service', 'Premisave_Wallet_Service', ''), ('premisave-wallet-service', 'Premisave_Commercial_API', 'Commercial API')]),
    dict(key='c2b', repo='premisave-c2b-hakikisha-service-m-pesa', file='test-client/premisave-c2b-hakikisha-frontend.html', adapter='c2b.js',
         boot='/* ====================== boot ====================== */', collections=[('premisave-c2b-hakikisha-service-m-pesa', 'Premisave_C2B_Hakikisha_Service', '')]),
    dict(key='developer', repo='premisave-developer-service', file='test-client/developer-console.html', adapter='developer.js', boot=BOOT_LAST_RENDER,
         collections=[('premisave-developer-service', 'Premisave_Developer_Service', '')]),
]


def look_head_script():
    ids = ['daylight', 'midnight', 'forest', 'savanna', 'blueprint', 'graphite', 'lagoon', 'orchid', 'ember', 'terminal', 'sakura', 'contrast']
    fonts = ['plex', 'inter', 'grotesk', 'editorial', 'serif', 'legible', 'mono', 'system']
    return ('<script>\n(function(){var d=document.documentElement,L=' + json.dumps(ids) + ',F=' + json.dumps(fonts) +
            ',g=function(k){try{return localStorage.getItem(k)}catch(e){return null}},l=g(\'pm-look\'),f=g(\'pm-look-font\');'
            'if(L.indexOf(l)>=0)d.setAttribute(\'data-look\',l);if(F.indexOf(f)>=0)d.setAttribute(\'data-look-font\',f)})();\n</script>\n')


def look_style():
    return '<style id="premisave-look">\n' + open(os.path.join(KIT, 'messenger-look.css'), encoding='utf-8').read() + '</style>\n'


# the messenger console is a chat client with its own look: it gets the themes and fonts of the other consoles as well
CONSOLES.append(dict(
    key='messenger', repo='premisave-messenger-service', file='test-client/index.html', adapter='messenger.js',
    boot='if (S.token) boot().catch(() => {}); else renderLogin();', collections=[('premisave-messenger-service', 'Premisave_Messenger_Service', '')],
    blocks=[dict(begin='<!-- premisave-look:head:begin -->', end='<!-- premisave-look:head:end -->', content=look_head_script, insert=lambda t: t.find('<style>')),
            dict(begin='<!-- premisave-look:style:begin -->', end='<!-- premisave-look:style:end -->', content=look_style, insert=lambda t: t.find('</head>'))],
    edits=[("      item('sliders', 'Settings', openSettings),\n",
            "      item('sliders', 'Settings', openSettings),\n      item('sun', 'Appearance', openAppearance),\n      item('lock', 'Admin settings', openAdminSettings),\n      item('link', 'Every request', openEveryRequest),\n")]))

SECRET = re.compile(r'(token|password|secret|signature|hmac|api_?key|otp)', re.I)
CHANGED = []


def say(msg):
    print(msg)


def var_name(text):
    m = re.fullmatch(r'\s*\{\{\s*([^}]+?)\s*\}\}\s*', text or '')
    return m.group(1) if m else ''


def flatten(items, trail, inherited, out):
    for it in items:
        if 'item' in it:
            flatten(it['item'], trail + [it['name']], it.get('auth', inherited), out)
        else:
            out.append((trail, it, inherited))


def access(req, inherited):
    auth = req.get('request', {}).get('auth', req.get('auth', inherited))
    if not auth:
        return ''
    if auth.get('type') == 'noauth':
        return 'none'
    if auth.get('type') == 'bearer':
        for p in auth.get('bearer', []):
            if p.get('key') == 'token':
                return var_name(p.get('value', '')) or 'token'
    return ''


def body_of(request):
    b = request.get('body')
    if not b:
        return None
    if b.get('mode') == 'raw':
        return {'m': 'raw', 'r': b.get('raw', '')}
    if b.get('mode') == 'formdata':
        return {'m': 'form', 'f': [{'k': p.get('key', ''), 't': 'file' if p.get('type') == 'file' else 'text', 'v': p.get('value', '') if p.get('type') != 'file' else ''}
                                   for p in b.get('formdata', []) if not p.get('disabled')]}
    if b.get('mode') == 'urlencoded':
        return {'m': 'urlencoded', 'f': [{'k': p.get('key', ''), 'v': p.get('value', '')} for p in b.get('urlencoded', []) if not p.get('disabled')]}
    return None


def catalog_for(console):
    catalog, defaults = [], {}
    for repo, stem, prefix in console['collections']:
        path = os.path.join(ROOT, repo, 'postman', stem + '.postman_collection.json')
        if not os.path.isfile(path):
            say(f"  {console['key']}: {path} not found")
            continue
        doc = json.load(open(path, encoding='utf-8'))
        for v in doc.get('variable', []):
            if v.get('key') and not SECRET.search(v['key']) and v.get('value') not in (None, ''):
                defaults.setdefault(v['key'], v['value'])
        rows = []
        flatten(doc.get('item', []), [], doc.get('auth'), rows)
        for trail, it, inherited in rows:
            req = it.get('request', {})
            url = req.get('url', {})
            raw = url.get('raw', '') if isinstance(url, dict) else str(url)
            folder = ' / '.join(([prefix] if prefix else []) + trail) or (prefix or 'Requests')
            catalog.append({'f': folder, 'n': it['name'], 'm': req.get('method', 'GET'), 'u': raw,
                            'h': [[h['key'], h.get('value', '')] for h in req.get('header', []) if not h.get('disabled') and h.get('key')],
                            'b': body_of(req), 'a': access(it, inherited)})
    return catalog, defaults


def script_safe(text):
    return text.replace('</', '<\\/')


def kit_block(console):
    catalog, defaults = catalog_for(console)
    data = json.dumps({'catalog': catalog, 'defaults': defaults}, separators=(',', ':'), ensure_ascii=False)
    kit = open(os.path.join(KIT, 'kit.js'), encoding='utf-8').read()
    block = (KIT_BEGIN + '\n<script id="pk-catalog" type="application/json">' + script_safe(data) + '</script>\n<script>\n' + script_safe(kit).rstrip() + '\n</script>\n' + KIT_END + '\n')
    return block, len(catalog)


def adapter_block(console):
    code = open(os.path.join(KIT, 'adapters', console['adapter']), encoding='utf-8').read().rstrip()
    return AD_BEGIN + '\n' + code + '\n' + AD_END + '\n'


def replace_between(text, begin, end, block, insert_at):
    """Replaces the marked block, or inserts it at the position insert_at(text) when there is none."""
    a = text.find(begin)
    if a >= 0:
        b = text.find(end, a)
        if b < 0:
            raise SystemExit('a marker has no end: ' + begin)
        b += len(end)
        if text[b:b + 1] == '\n':
            b += 1
        return text[:a] + block + text[b:]
    pos = insert_at(text)
    return text[:pos] + block + text[pos:]


def sync(console):
    path = os.path.join(ROOT, console['repo'], console['file'])
    if not os.path.isfile(path):
        say(f"skip {console['key']}: {path} not found")
        return
    text = open(path, encoding='utf-8', newline='').read()
    original = text
    crlf = '\r\n' in text
    if crlf:
        text = text.replace('\r\n', '\n')
    block, count = kit_block(console)
    last_script = lambda t: t.rfind('<script')
    text = replace_between(text, KIT_BEGIN, KIT_END, block, last_script)

    def boot_pos(t):
        i = t.rfind(console['boot'])
        if i < 0:
            raise SystemExit(f"{console['key']}: boot anchor not found: {console['boot']!r}")
        return i + 1 if console['boot'].startswith('\n') else i
    text = replace_between(text, AD_BEGIN, AD_END, adapter_block(console), boot_pos)
    for blk in console.get('blocks', []):
        wrapped = blk['begin'] + '\n' + blk['content']().rstrip('\n') + '\n' + blk['end'] + '\n'
        text = replace_between(text, blk['begin'], blk['end'], wrapped, blk['insert'])
    for old, new in console.get('edits', []):
        if new in text:
            continue
        if text.count(old) != 1:
            raise SystemExit(f"{console['key']}: expected one place to edit, found {text.count(old)}: {old[:60]!r}")
        text = text.replace(old, new)
    if crlf:
        text = text.replace('\n', '\r\n')
    if text != original:
        if WRITE:
            with open(path, 'w', encoding='utf-8', newline='') as fh:
                fh.write(text)
        CHANGED.append(path)
        say(f"  {console['key']}: {os.path.relpath(path, ROOT)} updated ({count} requests)")
    else:
        say(f"  {console['key']}: already up to date ({count} requests)")


if __name__ == '__main__':
    for c in CONSOLES:
        sync(c)
    print()
    print(('Wrote' if WRITE else 'Would write') + f' {len(CHANGED)} file(s).' + ('' if WRITE else ' Run again with --write to save them.'))
