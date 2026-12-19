"""Install only explicitly prepared releases during the weekly OJTime window."""

import argparse
import collections
import datetime as dt
import fcntl
import hashlib
import json
from pathlib import Path
import re
import subprocess
import tempfile
from zoneinfo import ZoneInfo

import release
import release_announcement

SITE = Path('/vol1/@appdata/ojtime')
REPO = Path('/home/LDerzH/ojtime')
PLAN = Path('/etc/ojtime/weekly-release.json')
ZONE = ZoneInfo('Asia/Shanghai')
HEX = re.compile(r'[0-9a-f]{40}')
SERVER_USER = 'LDerzH'

LOAD_SQL = """
WITH times AS (
    SELECT clock_timestamp() AS current_time
)
SELECT json_build_object(
    'classes', (SELECT count(*) FROM public.class_schedule s JOIN public.clazz c ON c.id=s.class_id
        CROSS JOIN times t WHERE NOT c.deleted AND s.day_of_week = 1
        AND s.start_time::time < ((t.current_time + interval '30 minutes') AT TIME ZONE 'Asia/Shanghai')::time
        AND s.end_time::time > (t.current_time AT TIME ZONE 'Asia/Shanghai')::time),
    'contests', (SELECT count(*) FROM public.contest c CROSS JOIN times t WHERE NOT coalesce(c.deleted, false)
        AND c.kind <> 'homework' AND c.begin_at <= t.current_time + interval '30 minutes'
        AND c.end_at > t.current_time),
    'deadlines', (SELECT count(*) FROM public.contest c CROSS JOIN times t WHERE NOT coalesce(c.deleted, false)
        AND c.kind = 'homework' AND c.end_at BETWEEN t.current_time - interval '10 minutes'
        AND t.current_time + interval '30 minutes'),
    'attendance', (SELECT count(*) FROM public.clazz_attendance a CROSS JOIN times t
        WHERE a.deadline > t.current_time),
    'queuedJudges', (SELECT count(*) FROM public.record WHERE status IN ('WAITING', 'JUDGING'))
);
"""


def run(*command, **kwargs):
    return subprocess.run(command, text=True, check=True, **kwargs)


def git(*args):
    return run('runuser', '-u', SERVER_USER, '--', 'git', '-C', str(REPO), *args, capture_output=True).stdout.strip()


def sha(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def request_counts():
    result = run('docker', 'logs', '--since', '5m', 'ojtime-nginx', capture_output=True)
    counts = collections.Counter()
    for line in (result.stdout + result.stderr).splitlines():
        match = re.search(r'"(GET|POST|PUT|PATCH|DELETE|HEAD) ([^" ]+) HTTP/[^"]+" ([23]\d\d) ', line)
        if not match:
            continue
        counts['successfulRequests'] += 1
        if match[1] == 'POST' and re.search(r'/submit(?:\?|$)|^/api/records(?:\?|$)', match[2]):
            counts['submissions'] += 1
    return counts


def usage():
    activity = json.loads(release_announcement.query(LOAD_SQL))
    counts = request_counts()
    activity['successfulRequests5m'] = counts['successfulRequests']
    activity['submissions5m'] = counts['submissions']
    if any(activity[key] for key in ('classes', 'contests', 'deadlines', 'attendance', 'queuedJudges')):
        return activity, True
    # A sustained two successful requests per second indicates concurrent use on this site.
    return activity, counts['successfulRequests'] >= 600 or counts['submissions'] >= 5


def check_plan(plan):
    rev = plan['revision']
    base = plan['baseRevision']
    if not HEX.fullmatch(rev) or not HEX.fullmatch(base) or rev == base:
        raise ValueError('Invalid release revision or baseline')
    if git('status', '--porcelain'):
        raise RuntimeError('Shared main worktree has uncommitted changes')
    if git('branch', '--show-current') != 'main' or git('rev-parse', 'HEAD') not in {base, rev}:
        raise RuntimeError('Local main no longer matches the prepared release')
    git('merge-base', '--is-ancestor', base, rev)
    advertised = git('rev-parse', '--verify', f"refs/heads/{plan['branch']}")
    if advertised != rev:
        raise RuntimeError('Prepared release branch has changed')

    bundle = REPO / 'release' / rev
    notes_path = bundle / 'release-notes.json'
    if (bundle / 'REVISION').read_text().strip() != rev:
        raise RuntimeError('Bundle revision mismatch')
    if sha(bundle / 'SHA256SUMS') != plan['manifestSha256'] or sha(notes_path) != plan['notesSha256']:
        raise RuntimeError('Bundle manifest or release notes changed after preparation')
    release.verify(bundle)
    notes = release_announcement.load_notes(notes_path, rev)
    installed = release.frontend_is_live(SITE, bundle)
    if not installed:
        if sha(SITE / 'jar/ojtime-web-0.1.0.jar') != plan['previousBackendSha256']:
            raise RuntimeError('The production backend changed after release preparation')
        if sha(SITE / 'wwwroot/index.html') != plan['previousFrontendSha256']:
            raise RuntimeError('The production frontend changed after release preparation')
    version, payload = release_announcement.prepare(rev, notes)
    if not installed and payload is None:
        raise RuntimeError('The candidate has already been announced and is no longer installed')
    return plan, bundle, version, payload, installed


def prepare(branch):
    if PLAN.exists():
        raise RuntimeError('A verified candidate is already queued')
    base = git('rev-parse', 'HEAD')
    revision = git('rev-parse', '--verify', f'refs/heads/{branch}')
    previous = REPO / 'release' / base
    candidate = REPO / 'release' / revision
    plan = {
        'branch': branch,
        'baseRevision': base,
        'revision': revision,
        'manifestSha256': sha(candidate / 'SHA256SUMS'),
        'notesSha256': sha(candidate / 'release-notes.json'),
        'previousBackendSha256': sha(previous / 'backend.jar'),
        'previousFrontendSha256': sha(previous / 'frontend/index.html'),
    }
    _, _, version, _, _ = check_plan(plan)
    with tempfile.NamedTemporaryFile(mode='w', dir=PLAN.parent, delete=False, encoding='utf-8') as file:
        temporary = Path(file.name)
        json.dump(plan, file, indent=2)
        file.write('\n')
    temporary.replace(PLAN)
    print(f'Queued {revision} for v{version}', flush=True)



def main(check):
    now = dt.datetime.now(ZONE)
    if not check and not (now.isoweekday() == 1 and now.hour == 10 and now.minute < 30):
        print('Outside the weekly release window')
        return
    if not PLAN.is_file():
        print('No verified candidate is queued')
        return
    with (SITE / 'backups/.codex-frontend-publish.lock').open('a') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        plan, bundle, version, payload, installed = check_plan(json.loads(PLAN.read_text()))
        activity, busy = usage()
        print(f"Prepared {plan['revision']} → v{version}; activity: {activity}", flush=True)
        if check:
            return
        if not installed:
            if busy:
                print('Release deferred because the site is in active use', flush=True)
                return
            release.switch(SITE, bundle)
        release.verify_public_frontend(bundle, plan['revision'])
        if payload is not None:
            release_announcement.publish(payload)
        if git('rev-parse', 'HEAD') != plan['revision']:
            git('merge', '--ff-only', plan['revision'])
        run('runuser', '-u', SERVER_USER, '--', '/home/LDerzH/ojtime-github/sync-source.sh')
        PLAN.replace(PLAN.with_name(f"weekly-release-{plan['revision'][:12]}.done.json"))
        print(f'OJTime v{version} verified, announced and synced to GitHub', flush=True)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    action = parser.add_mutually_exclusive_group()
    action.add_argument('--check', action='store_true', help='Read-only check of the candidate and current usage')
    action.add_argument('--prepare', metavar='BRANCH', help='Queue an already built and validated release branch')
    args = parser.parse_args()
    if args.prepare:
        with (SITE / 'backups/.codex-frontend-publish.lock').open('a') as lock:
            fcntl.flock(lock, fcntl.LOCK_EX)
            prepare(args.prepare)
    else:
        main(args.check)
