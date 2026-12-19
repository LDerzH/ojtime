"""Publish a tested bundle or restore a saved application version on the OJTime host."""
import argparse
import fcntl
import filecmp
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import time
from urllib.request import ProxyHandler, build_opener

unit = 'ojtime-web.service'

def atomic_copy(source, target):
    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=target.parent, delete=False) as f:
        tmp = Path(f.name)
    try:
        shutil.copyfile(source, tmp)
        tmp.chmod(0o644)
        os.replace(tmp, target)
    finally:
        tmp.unlink(missing_ok=True)

def restart():
    command = ['/usr/bin/systemctl', 'restart', unit]
    subprocess.run(command if os.getuid() == 0 else ['sudo', '-n', *command], check=True)
    opener = build_opener(ProxyHandler({}))
    for _ in range(40):
        try:
            with opener.open('http://172.17.0.1:8080/', timeout=2) as response:
                if response.status == 200:
                    return
        except OSError:
            pass
        time.sleep(1)
    raise RuntimeError('Backend health check failed')

def verify(bundle):
    subprocess.run(['sha256sum', '--check', '--quiet', 'SHA256SUMS'], cwd=bundle, check=True)

def switch(root, bundle, *, reload_backend=restart):
    verify(bundle)
    jar = root/'jar/ojtime-web-0.1.0.jar'
    index = root/'wwwroot/index.html'
    assets = bundle/'frontend'
    for source in assets.rglob('*'):
        if source.is_file() and source != assets/'index.html':
            dest = index.parent/source.relative_to(assets)
            if dest.exists() and dest.read_bytes() != source.read_bytes():
                raise ValueError(f'Existing asset has different contents: {dest}')
            if not dest.exists():
                atomic_copy(source, dest)
    backup = Path(tempfile.mkdtemp(prefix='ojtime-release-', dir=root/'backups'))
    (backup/'frontend').mkdir()
    shutil.copy2(jar, backup/'backend.jar')
    shutil.copy2(index, backup/'frontend/index.html')
    with (backup/'SHA256SUMS').open('w') as sums:
        subprocess.run(['sha256sum', 'backend.jar', 'frontend/index.html'], cwd=backup, stdout=sums, check=True)
    print(f'Previous application: {backup}', flush=True)
    try:
        atomic_copy(bundle/'backend.jar', jar)
        reload_backend()
        atomic_copy(assets/'index.html', index)
    except BaseException:
        atomic_copy(backup/'frontend/index.html', index)
        atomic_copy(backup/'backend.jar', jar)
        reload_backend()
        raise
    return backup

def frontend_is_live(root, bundle):
    live = root / 'wwwroot/index.html'
    installed_backend = root / 'jar/ojtime-web-0.1.0.jar'
    return (live.is_file() and installed_backend.is_file()
            and live.read_bytes() == (bundle / 'frontend/index.html').read_bytes()
            and filecmp.cmp(installed_backend, bundle / 'backend.jar', shallow=False))


def verify_public_frontend(bundle, revision):
    opener = build_opener(ProxyHandler({}))
    expected = (bundle / 'frontend/index.html').read_bytes()
    last_error = None
    for _ in range(5):
        try:
            with opener.open(f'https://ojtime.com/?release-check={revision}', timeout=5) as response:
                if response.status == 200 and response.read() == expected:
                    return
            last_error = RuntimeError('Public frontend did not match the release bundle')
        except OSError as error:
            last_error = error
        time.sleep(2)
    raise RuntimeError('Public frontend verification failed before publishing release notes') from last_error


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('bundle', type=Path, help='Release bundle or rollback directory')
    parser.add_argument('--notes', type=Path, help='JSON release notes to publish after successful deployment')
    args = parser.parse_args()
    root = Path('/vol1/@appdata/ojtime')
    bundle = args.bundle.resolve()
    revision = bundle / 'REVISION'
    notes = None
    if args.notes and not revision.is_file():
        parser.error('--notes requires a release bundle with a revision')
    if revision.is_file():
        repo = '/home/LDerzH/ojtime'
        git = ['git', '-c', f'safe.directory={repo}', '-C', repo]
        head = subprocess.check_output([*git, 'rev-parse', 'HEAD'], text=True).strip()
        rev = revision.read_text().strip()
        if rev != head:
            raise SystemExit(f'Bundle {rev[:12]} does not match HEAD {head[:12]}; rebuild with scripts/ci.sh')
        dirty = subprocess.check_output([*git, 'status', '--porcelain'], text=True).strip()
        if dirty:
            raise SystemExit('Working tree is dirty; commit and rebuild before release')
        if args.notes:
            import release_announcement
            notes = release_announcement.load_notes(args.notes, rev)
    with (root/'backups/.codex-frontend-publish.lock').open('a') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        if notes is None:
            switch(root, bundle)
        else:
            verify(bundle)
            version, payload = release_announcement.prepare(rev, notes)
            already_live = frontend_is_live(root, bundle)
            if payload is None and not already_live:
                raise SystemExit('Release notes already exist for a revision that is no longer live')
            if not already_live:
                print(f'Deploying with planned version {version}', flush=True)
                switch(root, bundle)
            verify_public_frontend(bundle, rev)
            if payload is not None:
                release_announcement.publish(payload)
            print(f'Version {version} is live and its announcement is recorded')
