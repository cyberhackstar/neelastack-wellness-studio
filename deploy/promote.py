"""Deploy digest-pinned images to managed projects only. Run from a release bundle."""
import argparse
import fcntl
import json
import os
from pathlib import Path
import re
import subprocess as sp
import sys
from types import SimpleNamespace
from urllib.request import Request, urlopen

from release import plan, require, smoke

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'platform'))
from uat import create

PREFIX = 'ghcr.io/cyberhackstar/wellness-'
SERVICES = ('backend', 'web', 'mailbox')
STATE = Path.home() / '.wellness-releases'


def validate(data, revision):
    require(re.fullmatch('[0-9a-f]{40}', revision) and data['revision'] == revision,
            'Revision mismatch')
    require(set(data['images']) == set(SERVICES), 'Incomplete manifest')
    for value in data['images'].values():
        require(re.fullmatch('sha256:[0-9a-f]{64}', value), 'Expected an image digest')


def save(path, data):
    temp = path.with_suffix('.tmp')
    temp.write_text(json.dumps(data, sort_keys=True))
    temp.replace(path)


def make_target(stage, slug, data):
    home = Path.home() / ('.wellness-' + stage)
    args = SimpleNamespace(stage=stage, studio=slug, env_file=home/'env'/(slug+'.env'))
    cmd, env, domain, port = plan(args)
    require(domain, 'Managed policy is mandatory')
    project = 'wellness-' + slug + '-' + stage
    images = {s: PREFIX + s + '@' + d for s, d in data['images'].items()
              if stage == 'uat' or s != 'mailbox'}
    services = {s: {'image': ref} for s, ref in images.items()}
    services['web']['environment'] = {'STUDIO_ORIGIN': 'https://' + domain if stage == 'production' else ''}
    override = ROOT / (project + '.json')
    save(override, {'services': services})
    cmd[4:4] = ['-f', str(override)]
    config = json.loads(sp.check_output(cmd + ['config','--format','json'], env=env))
    require(all(config['services'][s]['image'] == ref for s, ref in images.items()),
            'Unexpected Compose image')
    return SimpleNamespace(**vars(args), cmd=cmd, env=env, project=project,
                           domain=domain, port=port, images=images)


def verify_site(t):
    smoke(t.domain, t.port, t.stage)
    for path in ('/', '/robots.txt'):
        req = Request(f'http://127.0.0.1:{t.port}'+path, headers={'Host': t.domain})
        with urlopen(req, timeout=10) as response:
            body = response.read().decode()
        if t.stage == 'production':
            expected = 'https://' + t.domain + ('/' if path == '/' else '/sitemap.xml')
        else:
            expected = 'content="noindex"' if path == '/' else 'Disallow: /'
        require(expected in body and 'studio-origin.invalid' not in body, 'Incorrect site metadata')


def deploy(targets, data, before_apply=None, recovery=False):
    for ref in sorted({ref for t in targets for ref in t.images.values()}):
        sp.run(['docker','pull','--platform','linux/arm64',ref], check=True)
        info = json.loads(sp.check_output(['docker','image','inspect',ref]))[0]
        require(info['Architecture'] == 'arm64' and
                info['Config']['Labels']['org.opencontainers.image.revision'] == data['revision'],
                'Unexpected architecture or image revision')
    for t in targets:
        existing = sp.check_output(['docker','ps','-aq','--filter',
                                    'label=com.docker.compose.project='+t.project])
        if existing and t.stage == 'production' and not recovery:
            sp.run(['bash','deploy/backup.sh',t.project,str(STATE/'backups')], check=True)
    if before_apply:
        before_apply()
    for t in targets:
        # Leave the database and its volume in place during application replacements.
        sp.run(t.cmd + ['up','-d','--wait','--no-build','db'], env=t.env, check=True)
        sp.run(t.cmd + ['up','-d','--no-build','--pull','never','--force-recreate',
                        '--no-deps', *t.images], env=t.env, check=True)
        verify_site(t)
        print('Verified', t.project, data['revision'], flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('action', choices=['uat','production','rollback'])
    parser.add_argument('revision')
    parser.add_argument('studio', nargs='?', default='')
    args = parser.parse_args()
    os.umask(0o077)
    STATE.mkdir(mode=0o700, exist_ok=True)
    require(not STATE.stat().st_mode & 0o077, 'Private release directory required')
    with (STATE/'lock').open('a') as lock:
        apply(args, lock)


def apply(args, lock):
    fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    approved = STATE/'uat.json'
    if args.action == 'uat':
        data = json.loads((ROOT/'images.json').read_text())
        validate(data, args.revision)
        create(Path.home()/'.wellness-uat',
               ['lotus-uat.neelastack.com','river-uat.neelastack.com'], [4181,4182])
        targets = [make_target('uat', s, data) for s in ('lotus','river')]
        approved.unlink(missing_ok=True)
        deploy(targets, data)
        save(approved, data)
    else:
        require(re.fullmatch('[a-z][a-z0-9-]{1,36}', args.studio), 'Specify a studio')
        history = STATE/("production-"+args.studio+'.json')
        records = json.loads(history.read_text()) if history.exists() else {}
        if args.action == 'rollback':
            data = records.get('current' if records.get('pending') else 'previous')
            require(data, 'No previous verified deployment for this studio')
        else:
            require(not records.get('pending') or not records.get('current'), 'Recover the pending release first')
            data = json.loads(approved.read_text())
        validate(data, args.revision)
        t = make_target('production', args.studio, data)
        recovery = bool(records.get('pending') and records.get('current'))
        deploy([t], data, lambda: save(history, dict(records, pending=data)), recovery)
        previous = records.get('previous' if data == records.get('current') else 'current')
        save(history, {'current': data, 'previous': previous})


if __name__ == '__main__':
    main()
