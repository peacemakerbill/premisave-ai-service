#!/usr/bin/env python3
"""Tests of the deployment kit generator. Run:  python3 -m unittest discover -s tool

The tool is run as a program against a small made up set of repositories in a temporary folder, the way a person runs it.
"""
import json, os, re, shutil, subprocess, sys, tempfile, unittest

HERE = os.path.dirname(os.path.abspath(__file__))
TOOL = os.path.join(HERE, 'deploy_sync.py')

REPOS = {
    'listing': 'premisave-listing-service',
    'wallet': 'premisave-wallet-service',
    'c2b': 'premisave-c2b-hakikisha-service-m-pesa',
    'ai': 'premisave-ai-service',
    'auth': 'premisave_auth_service',
    'messenger': 'premisave-messenger-service',
}

YML = {
    'listing': '''server:
  port: ${SERVER_PORT:8082}
spring:
  data:
    mongodb:
      uri: ${MONGODB_URI}
    redis:
      host: ${REDIS_HOST:localhost}
      port: ${REDIS_PORT:6379}
  mail:
    username: ${MAIL_USERNAME}
    password: ${MAIL_PASSWORD}
app:
  frontend: ${FRONTEND_URL}
  jwt: ${JWT_SECRET}
  internal: ${INTERNAL_SERVICE_API_KEY}
  auth: ${AUTH_SERVICE_URL}
  wallet: ${WALLET_SERVICE_URL}
  storage-root: ${STORAGE_ROOT:./listing-images}
  public: ${STORAGE_PUBLIC_BASE_URL:http://localhost:8082}
  optional: ${LISTING_OPTIONAL:hello}
''',
    'wallet': '''spring:
  data:
    mongodb:
      uri: ${MONGODB_URI}
    redis:
      host: ${REDIS_HOST:localhost}
mpesa:
  consumer-key: ${MPESA_CONSUMER_KEY:your_consumer_key_here}
  passkey: ${MPESA_PASSKEY}
  environment: ${MPESA_ENV:sandbox}
  callback: ${MPESA_CALLBACK_URL:http://localhost:8084/payments/stk-callback}
app:
  jwt: ${JWT_SECRET}
  internal: ${INTERNAL_API_KEY}
  frontend: ${FRONTEND_URL}
  storage-root: ${STORAGE_ROOT:./onboarding}
''',
    'c2b': '''app:
  mongo: ${MONGODB_URI}
  wallet: ${WALLET_SERVICE_URL}
  internal: ${INTERNAL_API_KEY}
  jwt: ${JWT_SECRET}
  user: ${HAKIKISHA_USERNAME}
  password: ${HAKIKISHA_PASSWORD}
''',
    'ai': '''app:
  mongo: ${MONGODB_URI}
  jwt: ${JWT_SECRET}
  key: ${AI_ENCRYPTION_KEY}
  provider: ${AI_PROVIDER:ANTHROPIC}
''',
}

ENV_EXAMPLE = {'wallet': 'MPESA_PASSKEY=your_passkey_here\n'}

COOLIFY = '''services:
  %(key)s:
    image: example/%(key)s
    environment:
      - SERVICE_URL_%(up)s_%(port)s
      - JWT_SECRET=${SERVICE_REALBASE64_32_JWT}
      - MONGODB_URI=${%(up)s_MONGODB_URI:-mongodb://mongo:27017/%(key)s}
'''


def build_root(root):
    for key, repo in REPOS.items():
        d = os.path.join(root, repo)
        os.makedirs(os.path.join(d, 'src/main/resources'), exist_ok=True)
        with open(os.path.join(d, 'README.md'), 'w') as fh:
            fh.write(f'# {repo}\n\nSome text.\n\n## Author\n\nBill\n')
        if key in YML:
            with open(os.path.join(d, 'src/main/resources/application.yml'), 'w') as fh:
                fh.write(YML[key])
            if key in ENV_EXAMPLE:
                with open(os.path.join(d, '.env.example'), 'w') as fh:
                    fh.write(ENV_EXAMPLE[key])
        else:
            os.makedirs(os.path.join(d, 'deploy'), exist_ok=True)
            with open(os.path.join(d, 'deploy/docker-compose.coolify.yml'), 'w') as fh:
                fh.write(COOLIFY % dict(key=key, up=key.upper(), port=8080 if key == 'auth' else 8081))


def run(root, *flags):
    p = subprocess.run([sys.executable, '-I', TOOL, root, *flags], capture_output=True, text=True, check=True)
    return p.stdout


def read(root, repo, rel):
    with open(os.path.join(root, REPOS[repo], rel), encoding='utf-8') as fh:
        return fh.read()


class DeploySync(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.root = tempfile.mkdtemp(prefix='deploy-sync-')
        build_root(cls.root)
        cls.first = run(cls.root, '--write', '--only', 'listing,wallet,c2b,ai')

    @classmethod
    def tearDownClass(cls):
        shutil.rmtree(cls.root, ignore_errors=True)

    def test_dry_run_changes_nothing(self):
        other = tempfile.mkdtemp(prefix='deploy-sync-dry-')
        try:
            build_root(other)
            out = run(other, '--only', 'listing')
            self.assertIn('Would write', out)
            self.assertFalse(os.path.exists(os.path.join(other, REPOS['listing'], 'Dockerfile')))
        finally:
            shutil.rmtree(other, ignore_errors=True)

    def test_every_service_gets_the_kit(self):
        for key in ('listing', 'wallet', 'c2b'):
            for rel in ('Dockerfile', 'docker/entrypoint.sh', 'docker/healthcheck.sh', 'docker/defaults.env', '.dockerignore',
                        'docker-compose.yml', 'deploy/docker-compose.coolify.yml', 'deploy/render.yaml', 'heroku.yml', 'app.json',
                        'deploy/fly.toml', 'deploy/railway.json', 'deploy/env/production.env.example', 'deploy/README.md',
                        '.github/workflows/docker-image.yml', 'deploy/.deploy-sync.json'):
                self.assertTrue(os.path.isfile(os.path.join(self.root, REPOS[key], rel)), f'{key}: {rel}')

    def test_second_run_has_nothing_to_do(self):
        out = run(self.root, '--only', 'listing,wallet,c2b,ai')
        self.assertIn('Would write 0 file(s)', out)

    def test_formats_are_valid(self):
        try:
            import yaml
        except ImportError:
            self.skipTest('PyYAML is not installed')
        import tomllib
        for key in ('listing', 'wallet', 'c2b'):
            for rel in ('docker-compose.yml', 'deploy/docker-compose.coolify.yml', 'deploy/render.yaml', '.github/workflows/docker-image.yml'):
                yaml.safe_load(read(self.root, key, rel))
            json.loads(read(self.root, key, 'app.json'))
            json.loads(read(self.root, key, 'deploy/railway.json'))
            tomllib.loads(read(self.root, key, 'deploy/fly.toml'))
        yaml.safe_load(read(self.root, 'ai', 'deploy/platform/docker-compose.yml'))

    def test_scripts_are_valid_shell_and_executable(self):
        for key in ('listing', 'wallet', 'c2b'):
            for rel in ('docker/entrypoint.sh', 'docker/healthcheck.sh'):
                path = os.path.join(self.root, REPOS[key], rel)
                subprocess.run(['sh', '-n', path], check=True)
                self.assertTrue(os.access(path, os.X_OK), path)

    def test_every_setting_reaches_the_container(self):
        for key in ('listing', 'wallet', 'c2b'):
            names = set(re.findall(r'\$\{([A-Z0-9_]+)', YML[key])) - {'SERVER_PORT'}
            compose = read(self.root, key, 'deploy/docker-compose.coolify.yml')
            for n in names:
                self.assertRegex(compose, r'(?m)^      - %s=' % n, f'{key}: {n} is not set in the Coolify compose')

    def test_needed_values_are_required_and_defaults_are_not(self):
        compose = read(self.root, 'listing', 'deploy/docker-compose.coolify.yml')
        self.assertIn('MAIL_USERNAME=${MAIL_USERNAME:?}', compose)
        self.assertRegex(compose, r'LISTING_OPTIONAL=\$\{LISTING_OPTIONAL:-hello\}')
        render = read(self.root, 'listing', 'deploy/render.yaml')
        self.assertRegex(render, r'key: MAIL_USERNAME\n\s+sync: false')

    def test_no_nested_defaults_anywhere(self):
        for key in ('listing', 'wallet', 'c2b'):
            for rel in ('docker-compose.yml', 'deploy/docker-compose.coolify.yml'):
                self.assertNotRegex(read(self.root, key, rel), r'\$\{[^}]*:-\$\{', f'{key}: {rel}')
        self.assertNotRegex(read(self.root, 'ai', 'deploy/platform/docker-compose.yml'), r'\$\{[^}]*:-\$\{')

    def test_coolify_makes_up_the_secrets_and_the_addresses(self):
        compose = read(self.root, 'listing', 'deploy/docker-compose.coolify.yml')
        self.assertIn('SERVICE_URL_LISTING_8082', compose)
        self.assertIn('STORAGE_PUBLIC_BASE_URL=${SERVICE_URL_LISTING}', compose)

    def test_a_service_without_a_health_path_is_not_asked_for_one(self):
        self.assertNotIn('healthCheckPath', read(self.root, 'c2b', 'deploy/render.yaml'))
        self.assertNotIn('healthcheckPath', read(self.root, 'c2b', 'deploy/railway.json'))
        self.assertNotIn('http_service.checks', read(self.root, 'c2b', 'deploy/fly.toml'))
        self.assertIn('HEALTH_ANY="1"', read(self.root, 'c2b', 'Dockerfile'))
        self.assertIn('healthCheckPath', read(self.root, 'listing', 'deploy/render.yaml'))

    def test_the_platform_stack_has_every_service(self):
        stack = read(self.root, 'ai', 'deploy/platform/docker-compose.yml')
        for svc in ('auth', 'messenger', 'listing', 'wallet', 'c2b', 'ai', 'mongo', 'redis'):
            self.assertRegex(stack, r'(?m)^  %s:$' % svc, svc)
        self.assertIn('ghcr.io/peacemakerbill/premisave-listing-service:${PREMISAVE_TAG:-production}', stack)
        self.assertTrue(os.path.isfile(os.path.join(self.root, REPOS['ai'], 'deploy/platform/README.md')))
        self.assertTrue(os.path.isfile(os.path.join(self.root, REPOS['ai'], 'deploy/platform/.env.example')))

    def test_the_readme_gets_one_deploy_section_in_the_right_place(self):
        text = read(self.root, 'listing', 'README.md')
        self.assertEqual(text.count('<!-- deploy-kit:begin -->'), 1)
        self.assertLess(text.index('<!-- deploy-kit:begin -->'), text.index('## Author'))
        run(self.root, '--write', '--only', 'listing')
        self.assertEqual(read(self.root, 'listing', 'README.md').count('<!-- deploy-kit:begin -->'), 1)


class Ownership(unittest.TestCase):
    """What the tool may and may not overwrite."""

    def setUp(self):
        self.root = tempfile.mkdtemp(prefix='deploy-sync-own-')
        build_root(self.root)
        run(self.root, '--write', '--only', 'listing')

    def tearDown(self):
        shutil.rmtree(self.root, ignore_errors=True)

    def test_a_file_you_changed_is_kept(self):
        path = os.path.join(self.root, REPOS['listing'], 'Dockerfile')
        with open(path, 'a') as fh:
            fh.write('# my change\n')
        out = run(self.root, '--write', '--only', 'listing')
        self.assertIn('Dockerfile', out)
        self.assertIn('kept', out)
        with open(path) as fh:
            self.assertIn('# my change', fh.read())

    def test_a_file_you_wrote_before_the_tool_existed_is_kept(self):
        other = tempfile.mkdtemp(prefix='deploy-sync-own2-')
        try:
            build_root(other)
            path = os.path.join(other, REPOS['listing'], 'docker-compose.yml')
            with open(path, 'w') as fh:
                fh.write('services: {}\n')
            run(other, '--write', '--only', 'listing')
            with open(path) as fh:
                self.assertEqual(fh.read(), 'services: {}\n')
        finally:
            shutil.rmtree(other, ignore_errors=True)

    def test_an_untouched_file_follows_a_new_setting(self):
        yml = os.path.join(self.root, REPOS['listing'], 'src/main/resources/application.yml')
        with open(yml, 'a') as fh:
            fh.write('  later: ${LISTING_LATER_SETTING:42}\n')
        run(self.root, '--write', '--only', 'listing')
        for rel in ('docker-compose.yml', 'deploy/docker-compose.coolify.yml', 'deploy/env/production.env.example'):
            self.assertIn('LISTING_LATER_SETTING', read(self.root, 'listing', rel), rel)


class Entrypoint(unittest.TestCase):
    """docker/entrypoint.sh with a stand in for java, run as an ordinary user like Heroku does."""

    @classmethod
    def setUpClass(cls):
        cls.root = tempfile.mkdtemp(prefix='deploy-sync-ep-')
        os.chmod(cls.root, 0o755)
        build_root(cls.root)
        run(cls.root, '--write', '--only', 'wallet')
        cls.app = os.path.join(cls.root, 'app')
        cls.bin = os.path.join(cls.root, 'bin')
        os.makedirs(cls.app)
        os.makedirs(cls.bin)
        docker = os.path.join(cls.root, REPOS['wallet'], 'docker')
        for fn in ('entrypoint.sh', 'defaults.env'):
            shutil.copy(os.path.join(docker, fn), cls.app)
        for d in (cls.app, cls.bin):
            os.chmod(d, 0o755)
        os.chmod(os.path.join(cls.app, 'entrypoint.sh'), 0o755)
        os.chmod(os.path.join(cls.app, 'defaults.env'), 0o644)
        java = os.path.join(cls.bin, 'java')
        with open(java, 'w') as fh:
            fh.write('#!/bin/sh\necho "port=${SERVER_PORT:-unset} passkey=${MPESA_PASSKEY:-unset} env=[${MPESA_ENV-unset}] args=$*"\n')
        os.chmod(java, 0o755)

    @classmethod
    def tearDownClass(cls):
        shutil.rmtree(cls.root, ignore_errors=True)

    def start(self, **env):
        base = {'PATH': self.bin + ':/usr/bin:/bin', 'APP_HOME': self.app, 'JAVA_OPTS': ''}
        base.update(env)
        kw = {'user': 65534, 'group': 65534} if os.getuid() == 0 else {}
        p = subprocess.run(['sh', os.path.join(self.app, 'entrypoint.sh')], env=base, capture_output=True, text=True, **kw)
        self.assertEqual(p.returncode, 0, p.stderr)
        return p.stdout.strip()

    def test_the_default_applies_when_the_platform_set_nothing(self):
        self.assertIn('passkey=your_passkey_here', self.start())

    def test_the_platform_wins(self):
        self.assertIn('passkey=real', self.start(MPESA_PASSKEY='real'))

    def test_a_value_set_to_nothing_stays_nothing(self):
        self.assertIn('env=[]', self.start(MPESA_ENV=''))

    def test_port_becomes_server_port(self):
        self.assertIn('port=10000', self.start(PORT='10000'))
        self.assertIn('port=unset', self.start())

    def test_java_options_reach_java(self):
        self.assertIn('args=-Xmx64m -jar', self.start(JAVA_OPTS='-Xmx64m'))


if __name__ == '__main__':
    unittest.main()
