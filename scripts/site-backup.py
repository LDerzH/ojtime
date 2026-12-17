#!/usr/bin/env python3
"""Capture an OJTime recovery point and verify or stage it for recovery on FNOS."""

import argparse
from datetime import datetime, timedelta, timezone
import fcntl
import gzip
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import stat
import subprocess
import tempfile
import time
from zoneinfo import ZoneInfo
from urllib.parse import urlsplit
from urllib.request import ProxyHandler, build_opener

SITE = Path("/vol1/@appdata/ojtime")
REPOSITORY = Path("/var/lib/ojtime-recovery")
INDEX_DIR = Path("/var/lib/ojtime-backup-index")
SCHEDULE = Path("/var/lib/ojtime-backup-schedule/schedule.json")
SCHEDULE_ZONE = ZoneInfo("Asia/Shanghai")
UNIT = "ojtime-web.service"
PG_BIN = Path("/usr/lib/postgresql/16/bin")
HOST_CONFIG = (
    Path("/etc/systemd/system/ojtime-web.service"),
    Path("/etc/systemd/system/ojtime-web.service.d"),
    Path("/etc/systemd/system/isolate-cgroup.service"),
    Path("/etc/systemd/system/ojtime-site-backup.service"),
    Path("/etc/systemd/system/ojtime-site-rehearsal@.service"),
    Path("/etc/systemd/system/ojtime-site-backup-scheduled.service"),
    Path("/etc/systemd/system/ojtime-site-backup-scheduled.timer"),
    Path("/etc/sudoers.d/ojtime-service"),
    Path("/etc/sudoers.d/ojtime-backup-control"),
    Path("/usr/local/sbin/ojtime-site-backup"),
    Path("/usr/local/etc/isolate"),
    Path("/usr/local/bin/isolate"),
)
# The database is captured with pg_dump. Logs and previous backup generations
# are independent of the state required to recover the application.
EXCLUDES = (
    "/pgdata", "/backups", "/logs", "/dump", "/run",
    "/wwwroot.bak*", "/jar/*.bak*", "/jar/*.pre*",
    "/data/data.tgz", "/dist/dist.tgz", "/build-*.log",
    "/toolchain", "/jdk", "/gccbuild", "/gcc15build",
)
RUNTIME_TREES = (
    Path("/usr/lib/jvm/java-21-openjdk-amd64"),
    Path("/etc/java-21-openjdk"),
    Path("/etc/ssl/certs/java"),
    Path("/usr/local/gcc-15"),
)
RUNTIME_LINKS = (Path("/usr/bin/gcc"), Path("/usr/bin/g++"))
POINT_NAME = re.compile(r"site-[0-9]{8}T[0-9]{6}Z-[a-zA-Z0-9_]+")


def run(*args, **kwargs):
    return subprocess.run(args, check=True, **kwargs)


def systemctl(*args):
    return run("/usr/bin/systemctl", *args)


def wait_until_ready():
    opener = build_opener(ProxyHandler({}))
    for _ in range(60):
        try:
            with opener.open("http://172.17.0.1:8080/api/problems", timeout=2) as response:
                if response.status == 200 and json.load(response).get("code") == 0:
                    return
        except (OSError, ValueError):
            pass
        time.sleep(1)
    raise RuntimeError("OJTime did not pass its readiness check after restarting")


def service_environment():
    pid = subprocess.check_output(
        ["/usr/bin/systemctl", "show", UNIT, "-p", "MainPID", "--value"],
        text=True,
    ).strip()
    if not pid.isdecimal() or int(pid) < 2:
        raise RuntimeError("OJTime must be running before backup")
    entries = Path(f"/proc/{pid}/environ").read_bytes().split(b"\0")
    return dict(os.fsdecode(entry).split("=", 1) for entry in entries if b"=" in entry)


def sync_site(destination, *, final):
    # Preserve nanosecond mtime, so the stopped pass transfers only changes
    # made since the warm pass rather than reading both complete trees.
    options = ["-aHAXx", "--numeric-ids", "--delete", "--modify-window=-1"]
    options.extend(f"--exclude={pattern}" for pattern in EXCLUDES)
    result = subprocess.run(["/usr/bin/rsync", *options, f"{SITE}/", f"{destination}/"])
    # Files may disappear from the warm copy while the site is still running.
    if result.returncode and (final or result.returncode != 24):
        result.check_returncode()


def dump_database(destination, environment):
    jdbc = environment["SPRING_DATASOURCE_URL"]
    if not jdbc.startswith("jdbc:postgresql://"):
        raise RuntimeError("Expected a PostgreSQL JDBC data source")
    target = urlsplit(jdbc.removeprefix("jdbc:"))
    if target.hostname not in ("127.0.0.1", "localhost") or not target.path.strip("/"):
        raise RuntimeError("Expected the local OJTime database")
    env = dict(os.environ, PGPASSWORD=environment["OJTIME_DB_PASSWORD"])
    run(
        PG_BIN / "pg_dump", "--no-password", "--format=custom",
        "--host", target.hostname, "--port", str(target.port or 5432),
        "--username", environment["SPRING_DATASOURCE_USERNAME"],
        "--dbname", target.path.lstrip("/"), "--file", destination,
        env=env,
    )
    run(PG_BIN / "pg_restore", "--list", destination, stdout=subprocess.DEVNULL)
    with (destination.parent / "host/postgres-roles.sql").open("wb") as roles:
        run(
            PG_BIN / "pg_dumpall", "--roles-only", "--no-password",
            "--host", target.hostname, "--port", str(target.port or 5432),
            "--username", environment["SPRING_DATASOURCE_USERNAME"],
            "--database", target.path.lstrip("/"), env=env, stdout=roles,
        )


def backup_host_file(host, source):
    target = host / source.relative_to("/")
    target.parent.mkdir(parents=True, exist_ok=True)
    if source.is_dir() and not source.is_symlink():
        shutil.copytree(source, target, symlinks=True)
    else:
        shutil.copy2(source, target, follow_symlinks=False)
        owner = source.lstat()
        os.chown(target, owner.st_uid, owner.st_gid, follow_symlinks=False)


def save_runtime(host, previous):
    for source in RUNTIME_TREES:
        relative = source.relative_to("/")
        target = host / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        candidate = previous / relative if previous is not None else None
        options = ["-aHAX", "--numeric-ids", "--checksum"]
        if candidate is not None and candidate.is_dir():
            options.append(f"--link-dest={candidate}")
        run("/usr/bin/rsync", *options, f"{source}/", f"{target}/")
    for source in RUNTIME_LINKS:
        backup_host_file(host, source)


def save_images(host, containers, previous):
    destination = host / "images"
    destination.mkdir()
    recorded = {}
    if previous is not None:
        recorded = json.loads((previous.parent / "manifest.json").read_text())["entries"]
    for digest in sorted({container["Image"] for container in containers}):
        if not re.fullmatch(r"sha256:[0-9a-f]{64}", digest):
            raise ValueError("Unexpected OJTime container image identifier")
        archive = destination / f"{digest[7:]}.tar.gz"
        candidate = previous / "images" / archive.name if previous is not None else None
        if candidate is not None and candidate.is_file():
            expected = recorded.get(f"host/images/{archive.name}", {}).get("sha256")
            with candidate.open("rb") as source:
                intact = hashlib.file_digest(source, "sha256").hexdigest() == expected
            if intact:
                os.link(candidate, archive)
                continue
        with tempfile.TemporaryFile(dir=destination) as raw:
            run("/usr/bin/docker", "image", "save", digest, stdout=raw)
            raw.seek(0)
            with gzip.open(archive, "wb", compresslevel=3) as compressed:
                shutil.copyfileobj(raw, compressed)


def save_host_config(point, environment):
    host = point / "host"
    host.mkdir(mode=0o700)
    for source in HOST_CONFIG:
        backup_host_file(host, source)
    if SCHEDULE.is_file():
        backup_host_file(host, SCHEDULE)
        target = host / SCHEDULE.parent.relative_to("/")
        info = SCHEDULE.parent.stat()
        os.chown(target, info.st_uid, info.st_gid)
        target.chmod(stat.S_IMODE(info.st_mode))
    # These host files can include credentials, so they stay in the private
    # recovery point and never appear in the web index or job output.
    config = {
        key: value for key, value in environment.items()
        if key.startswith(("OJTIME_", "SPRING_", "SERVER_")) or key == "PATH"
    }
    (host / "service-environment.json").write_text(json.dumps(config, ensure_ascii=True))
    containers = json.loads(subprocess.check_output(
        ["/usr/bin/docker", "inspect", "ojtime-pg", "ojtime-nginx"]
    ))
    (host / "containers.json").write_text(json.dumps(containers))
    account_db = {}
    for name in ("passwd", "group", "subuid", "subgid"):
        account_db[name] = [
            entry for entry in Path("/etc", name).read_text().splitlines()
            if entry.split(":", 1)[0] in {"ojtime", "isolate"}
        ]
    (host / "service-accounts.json").write_text(json.dumps(account_db))
    (host / "runtime-platform.json").write_text(json.dumps({
        "architecture": os.uname().machine,
        "osRelease": Path("/etc/os-release").read_text(),
        "postgresClient": subprocess.check_output([PG_BIN / "pg_restore", "--version"], text=True).strip(),
    }))
    previous = next((p / "host" for p in recovery_points() if (p / "host/images").is_dir()), None)
    save_runtime(host, previous)
    save_images(host, containers, previous)


def raise_walk_error(error):
    raise error


def inventory(point):
    entries = {}
    for folder, dirs, files in os.walk(point, followlinks=False, onerror=raise_walk_error):
        for item in sorted(dirs + files):
            path = Path(folder) / item
            name = path.relative_to(point).as_posix()
            if name == "manifest.json":
                continue
            info = path.lstat()
            entry = {"mode": stat.S_IMODE(info.st_mode), "uid": info.st_uid, "gid": info.st_gid}
            if stat.S_ISLNK(info.st_mode):
                entry.update(type="symlink", target=os.readlink(path))
            elif stat.S_ISDIR(info.st_mode):
                entry.update(type="directory")
            elif stat.S_ISREG(info.st_mode):
                with path.open("rb") as file:
                    entry.update(type="file", sha256=hashlib.file_digest(file, "sha256").hexdigest())
            else:
                raise RuntimeError(f"Unsupported filesystem entry: {name}")
            entries[name] = entry
    return entries


def verify(point):
    manifest = json.loads((point / "manifest.json").read_text())
    if manifest.get("version") != 1:
        raise RuntimeError("Unsupported OJTime recovery point version")
    actual = inventory(point)
    if actual != manifest.get("entries"):
        raise RuntimeError("Recovery point integrity check failed")
    run(PG_BIN / "pg_restore", "--list", point / "database.dump", stdout=subprocess.DEVNULL)
    return manifest


def create():
    # Serialize against the production deployment script.
    with (SITE / "backups/.codex-frontend-publish.lock").open("a") as release_lock:
        fcntl.flock(release_lock, fcntl.LOCK_EX)
        capture()


def capture():
    environment = service_environment()
    wait_until_ready()
    with tempfile.TemporaryDirectory(prefix=".pending-", dir=REPOSITORY) as temporary:
        pending = Path(temporary)
        site = pending / "site"
        site.mkdir()
        sync_site(site, final=False)
        save_host_config(pending, environment)
        try:
            systemctl("stop", UNIT)
            captured_at = time.strftime("%Y%m%dT%H%M%SZ", time.gmtime())
            sync_site(site, final=True)
            dump_database(pending / "database.dump", environment)
        finally:
            systemctl("start", UNIT)
            wait_until_ready()
        share_unchanged_files(pending)
        manifest = {"version": 1, "capturedAt": captured_at, "entries": inventory(pending)}
        with (pending / "manifest.json").open("w") as file:
            json.dump(manifest, file, ensure_ascii=True, sort_keys=True)
            file.flush()
            os.fsync(file.fileno())
        run("/usr/bin/sync", "-f", str(pending))
        point = REPOSITORY / f"site-{captured_at}-{pending.name.removeprefix('.pending-')}"
        pending.rename(point)
        run("/usr/bin/sync", "-f", str(REPOSITORY))
        print(point)


def recovery_points():
    return sorted(
        (point for point in REPOSITORY.iterdir()
         if POINT_NAME.fullmatch(point.name) and not point.is_symlink() and point.is_dir()
         and (point / "manifest.json").is_file()),
        reverse=True,
    )


def share_unchanged_files(pending):
    points = recovery_points()
    if not points:
        return
    site = pending / "site"
    with tempfile.TemporaryDirectory(prefix=".linked-", dir=REPOSITORY) as temporary:
        shared = Path(temporary) / "site"
        run(
            "/usr/bin/rsync", "-aHAX", "--numeric-ids", "--checksum",
            f"--link-dest={points[0] / 'site'}", f"{site}/", f"{shared}/",
        )
        # Build the linked tree in an empty directory. No file or metadata in
        # an existing published generation is ever edited in place.
        shutil.rmtree(site)
        shared.rename(site)


def read_schedule():
    try:
        fd = os.open(SCHEDULE, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
    except FileNotFoundError:
        return None
    with os.fdopen(fd, "rb") as settings:
        info = os.fstat(settings.fileno())
        if not stat.S_ISREG(info.st_mode) or info.st_size > 4096:
            raise ValueError("Invalid automatic backup settings file")
        config = json.loads(settings.read(4097))
    if config.get("enabled") is not True:
        return None
    schedule_time = config.get("time")
    retention = config.get("retentionDays")
    if (not isinstance(schedule_time, str) or not re.fullmatch(r"(?:[01][0-9]|2[0-3]):[0-5][0-9]", schedule_time)
            or type(retention) is not int or not 1 <= retention <= 365):
        raise ValueError("Invalid automatic backup schedule or retention period")
    updated = datetime.fromisoformat(config["updatedAt"])
    if updated.tzinfo is None:
        raise ValueError("Invalid automatic backup settings timestamp")
    return schedule_time, retention, updated


def backup_due(config, now, last_attempt):
    if config is None:
        return False
    schedule_time, _, updated = config
    hour, minute = map(int, schedule_time.split(":"))
    due = now.replace(hour=hour, minute=minute, second=0, microsecond=0)
    return updated <= due <= now and last_attempt != now.date().isoformat()


def prune_expired(retention_days, now):
    cutoff = now - timedelta(days=retention_days)
    # Never remove the latest complete generation. Older legacy DB/file
    # backups are stored separately and are never selected by this routine.
    for point in recovery_points()[1:]:
        captured = datetime.strptime(point.name[5:21], "%Y%m%dT%H%M%SZ").replace(tzinfo=timezone.utc)
        if captured >= cutoff:
            continue
        retired = REPOSITORY / f".expired-{point.name}"
        point.rename(retired)
        (REPOSITORY / f".verified-{point.name}").unlink(missing_ok=True)
        shutil.rmtree(retired)


def run_scheduled():
    now = datetime.now(SCHEDULE_ZONE)
    config = read_schedule()
    attempt = REPOSITORY / ".scheduled-attempt"
    last_attempt = attempt.read_text().strip() if attempt.is_file() else None
    if not backup_due(config, now, last_attempt):
        return
    outcome = "failed"
    try:
        create()
        current = read_schedule()
        if current is not None:
            prune_expired(current[1], datetime.now(timezone.utc))
        outcome = "success"
    finally:
        # One attempt per date, even if capture fails. Manual backups still
        # remain available, and the scheduler retries on the following date.
        attempt.write_text(now.date().isoformat())
        refresh_index()
        publish_index_file("last-scheduled.json", {"startedAt": now.isoformat(), "result": outcome})


def refresh_index():
    points = []
    for point in recovery_points():
        manifest = json.loads((point / "manifest.json").read_text())
        report = REPOSITORY / f".verified-{point.name}"
        points.append({
            "name": point.name,
            "capturedAt": manifest["capturedAt"],
            "verifiedAt": report.read_text().strip() if report.is_file() else None,
        })
    publish_index_file("points.json", points)


def publish_index_file(name, value):
    INDEX_DIR.mkdir(mode=0o755, exist_ok=True)
    # The process has a private umask. Only sanitized metadata is readable
    # by the web process, while the parent stays writable exclusively by root.
    INDEX_DIR.chmod(0o755)
    with tempfile.NamedTemporaryFile(mode="w", dir=INDEX_DIR, delete=False) as file:
        temporary = Path(file.name)
        try:
            json.dump(value, file)
            file.flush()
            os.fsync(file.fileno())
            temporary.chmod(0o644)
            temporary.replace(INDEX_DIR / name)
        finally:
            temporary.unlink(missing_ok=True)


def rehearse_managed(point):
    with tempfile.TemporaryDirectory(prefix=".ojtime-rehearsal-", dir="/var/lib") as temporary:
        parent = Path(temporary)
        parent.chmod(0o711)
        rehearse(point, parent / "restore")
    (REPOSITORY / f".verified-{point.name}").write_text(
        time.strftime("%Y%m%dT%H%M%SZ", time.gmtime())
    )
    refresh_index()


def resolve_point(name):
    if not POINT_NAME.fullmatch(name):
        raise ValueError("Invalid recovery point name")
    point = REPOSITORY / name
    if not point.is_dir() or point.is_symlink():
        raise FileNotFoundError(point)
    return point


def stage(point, destination):
    verify(point)
    destination = destination.resolve()
    if destination.is_relative_to(SITE) or destination.is_relative_to(REPOSITORY):
        raise ValueError("Use an independent staging location")
    destination.mkdir(mode=0o700, parents=False, exist_ok=False)
    try:
        run("/usr/bin/rsync", "-aHAX", "--numeric-ids", f"{point}/", f"{destination}/")
        verify(destination)
    except BaseException:
        shutil.rmtree(destination)
        raise
    print(destination)


def check_rehearsal_frontend(point, postgres, pid, temporary):
    captured = json.loads((point / "host/containers.json").read_text())
    nginx = next(container for container in captured if container["Name"] == "/ojtime-nginx")
    ensure_rehearsal_image(point, nginx["Image"])
    site = point / "site"
    config = (site / "nginx/default.conf").read_text()
    config, substitutions = re.subn(
        r"(?m)^(\s*proxy_pass\s+)http://host\.docker\.internal:8080(?=;)",
        r"\g<1>http://127.0.0.1:18080",
        config,
    )
    if substitutions == 0:
        raise RuntimeError("The captured Nginx configuration has no recognized application upstream")
    config_file = Path(temporary) / "nginx.conf"
    config_file.write_text(config)
    proxy = subprocess.check_output([
        "/usr/bin/docker", "run", "--detach", "--pull", "never",
        "--network", f"container:{postgres}",
        "--mount", f"type=bind,source={config_file},target=/etc/nginx/conf.d/default.conf,readonly",
        "--mount", f"type=bind,source={site / 'wwwroot'},target=/usr/share/nginx/html,readonly",
        nginx["Image"],
    ], text=True).strip()
    try:
        curl = [
            "/usr/bin/nsenter", "--target", pid, "--net", "/usr/bin/curl",
            "--noproxy", "*", "--fail", "--silent", "--max-time", "2",
        ]
        base = "http://127.0.0.1:8088"
        for _ in range(30):
            response = subprocess.run([*curl, base + "/api/problems"], capture_output=True)
            if response.returncode == 0 and json.loads(response.stdout).get("code") == 0:
                break
            time.sleep(1)
        else:
            raise RuntimeError("The restored Nginx could not reach the restored app")
        html = subprocess.check_output([*curl, base + "/contest-awards"])
        if html != (site / "wwwroot/index.html").read_bytes():
            raise RuntimeError("The restored route did not serve the captured frontend")
        asset = re.search(rb'(?:src|href)="(/assets/[^"]+)"', html)
        if asset is None:
            raise RuntimeError("The restored frontend has no asset entry")
        served_asset = subprocess.check_output([*curl, base + asset[1].decode("ascii")])
        if not served_asset or served_asset == html:
            raise RuntimeError("The restored frontend asset did not load")
    finally:
        run("/usr/bin/docker", "rm", "--force", "--volumes", proxy, stdout=subprocess.DEVNULL)


def verify_rehearsal_application(point, container_id):
    pid = subprocess.check_output(
        ["/usr/bin/docker", "inspect", "--format", "{{.State.Pid}}", container_id],
        text=True,
    ).strip()
    if not pid.isdecimal() or int(pid) < 2:
        raise RuntimeError("Isolated PostgreSQL container has no network namespace")

    site = point / "site"
    jar = site / "jar/ojtime-web-0.1.0.jar"
    index = site / "wwwroot/index.html"
    if not jar.is_file() or not index.is_file() or index.stat().st_size == 0:
        raise RuntimeError("The recovery point is missing deployed application files")

    environment = json.loads((point / "host/service-environment.json").read_text())
    environment.update(
        SERVER_ADDRESS="127.0.0.1",
        SERVER_PORT="18080",
        OJTIME_STORAGE_ROOT=str(site),
        OJTIME_BACKUP_DIR=str(point / "work"),
        SPRING_DATASOURCE_URL="jdbc:postgresql://127.0.0.1:5432/recovery",
        SPRING_DATASOURCE_USERNAME="postgres",
        SPRING_DATASOURCE_PASSWORD="",
        OJTIME_DB_PASSWORD="",
    )
    with tempfile.TemporaryDirectory(prefix=".rehearsal-", dir=REPOSITORY) as temporary:
        env_file = Path(temporary) / "environment"
        with env_file.open("w") as output:
            for key, value in environment.items():
                if not re.fullmatch(r"[A-Z_][A-Z0-9_]*", key):
                    raise ValueError(f"Invalid service environment setting name: {key!r}")
                escaped = value.replace(chr(92), chr(92) * 2).replace('"', chr(92) + '"')
                output.write(f'{key}="{escaped}"\n')
        work = point / "work"
        work.mkdir(mode=0o700)
        shutil.chown(work, user="ojtime", group="ojtime")
        # Grant traversal only for the application process. The dump and
        # captured deployment secrets stay inaccessible to that account.
        run("/usr/bin/setfacl", "-m", "u:ojtime:--x", point)
        name = "ojtime-rehearsal-" + container_id[:12]
        try:
            run(
                "/usr/bin/systemd-run", "--quiet", f"--unit={name}", "--collect",
                "--uid=ojtime", "--gid=ojtime", f"--working-directory={site}",
                f"--property=NetworkNamespacePath=/proc/{pid}/ns/net",
                f"--property=EnvironmentFile={env_file}",
                "--property=NoNewPrivileges=yes", "--property=PrivateTmp=yes",
                "--property=ProtectSystem=strict",
                f"--property=ReadWritePaths={site} {work}",
                f"--property=InaccessiblePaths=-{SITE} -/var/local/lib/isolate -/run/docker.sock",
                "/usr/lib/jvm/java-21-openjdk-amd64/bin/java", "-Xmx512m", "-jar", jar,
            )
            for _ in range(75):
                result = subprocess.run([
                    "/usr/bin/nsenter", "--target", pid, "--net", "/usr/bin/curl",
                    "--noproxy", "*", "--fail", "--silent", "--max-time", "2",
                    "http://127.0.0.1:18080/api/problems",
                ], capture_output=True)
                if result.returncode == 0 and json.loads(result.stdout).get("code") == 0:
                    check_rehearsal_frontend(point, container_id, pid, temporary)
                    return
                time.sleep(1)
            raise RuntimeError(f"The restored app did not pass readiness checks (unit {name})")
        finally:
            subprocess.run(["/usr/bin/systemctl", "stop", name], check=False)
            run("/usr/bin/setfacl", "-x", "u:ojtime", point)
            shutil.rmtree(work)

def ensure_rehearsal_image(point, digest):
    prefix = ["/usr/bin/docker", "image"]
    found = subprocess.run([*prefix, "inspect", digest], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    if found.returncode == 0:
        return
    if not re.fullmatch(r"sha256:[0-9a-f]{64}", digest):
        raise ValueError("Unexpected OJTime container image identifier")
    image = point / "host/images" / f"{digest[7:]}.tar.gz"
    run(*prefix, "load", "--input", image, stdout=subprocess.DEVNULL)
    run(*prefix, "inspect", digest, stdout=subprocess.DEVNULL)


def restore_into_test_database(point):
    containers = json.loads((point / "host/containers.json").read_text())
    pg = next(container for container in containers if container["Name"] == "/ojtime-pg")
    ensure_rehearsal_image(point, pg["Image"])
    container_id = subprocess.check_output([
        "/usr/bin/docker", "run", "--detach", "--network", "none", "--pull", "never",
        "--env", "POSTGRES_HOST_AUTH_METHOD=trust", "--env", "POSTGRES_DB=recovery",
        pg["Image"],
    ], text=True).strip()
    try:
        command = ["/usr/bin/docker", "exec", container_id]
        for _ in range(60):
            # The image starts a temporary server during initialization. A TCP
            # check distinguishes it from the final server inside the container.
            probe = subprocess.run(
                [*command, "pg_isready", "-h", "127.0.0.1", "-U", "postgres", "-d", "recovery"],
                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
            )
            if probe.returncode == 0:
                break
            time.sleep(1)
        else:
            raise RuntimeError("The isolated PostgreSQL server did not become ready")
        environment = json.loads((point / "host/service-environment.json").read_text())
        role = environment["SPRING_DATASOURCE_USERNAME"]
        roles_file = point / "host/postgres-roles.sql"
        if roles_file.is_file():
            with roles_file.open("rb") as roles:
                result = subprocess.run(
                    ["/usr/bin/docker", "exec", "-i", container_id, "psql", "--no-psqlrc",
                     "--username=postgres", "--dbname=recovery", "--set=ON_ERROR_STOP=1"],
                    stdin=roles, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE,
                )
                if result.returncode:
                    raise RuntimeError("The saved PostgreSQL roles could not be created in rehearsal")
        elif role != "postgres":
            # Foreign-data wrappers can retain references to their mapped roles
            # even when pg_restore is told to omit ownership and grants.
            subprocess.run(
                ["/usr/bin/docker", "exec", "-i", container_id, "psql",
                 "--no-psqlrc", "--username=postgres", "--dbname=recovery",
                 "--set=ON_ERROR_STOP=1", f"--set=app_role={role}"],
                input="SELECT format('CREATE ROLE %I NOLOGIN', :'app_role') \\gexec\n",
                text=True, check=True, stdout=subprocess.DEVNULL,
            )
        with (point / "database.dump").open("rb") as dump:
            result = subprocess.run(
                ["/usr/bin/docker", "exec", "-i", container_id,
                 "pg_restore", "--single-transaction", "--exit-on-error",
                 "--no-owner", "--no-privileges", "--username=postgres", "--dbname=recovery"],
                stdin=dump, stderr=subprocess.PIPE,
            )
            if result.returncode:
                # A failing SQL statement can contain stored credentials.
                raise RuntimeError(
                    "The isolated PostgreSQL restore failed. Diagnostic SQL was withheld."
                )
        run(
            *command, "psql", "--no-psqlrc", "--username=postgres", "--dbname=recovery",
            "--set=ON_ERROR_STOP=1", "--command",
            "SELECT 1 / count(*) FROM pg_namespace WHERE nspname = 'public'",
            stdout=subprocess.DEVNULL,
        )
        verify_rehearsal_application(point, container_id)
    finally:
        run("/usr/bin/docker", "rm", "--force", "--volumes", container_id,
            stdout=subprocess.DEVNULL)


def rehearse(point, destination):
    stage(point, destination)
    restore_into_test_database(destination)
    print("Isolated database, application and site file verification passed.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("create")
    commands.add_parser("scheduled")
    commands.add_parser("refresh-index")
    commands.add_parser("rehearse-managed").add_argument("name")
    commands.add_parser("verify").add_argument("name")
    for command in ("stage", "rehearse"):
        prepare = commands.add_parser(command)
        prepare.add_argument("name")
        prepare.add_argument("destination", type=Path)
    args = parser.parse_args()
    if os.geteuid() != 0:
        parser.error("run as root on the backup host")
    os.umask(0o077)
    REPOSITORY.mkdir(mode=0o700, exist_ok=True)
    info = REPOSITORY.lstat()
    if not stat.S_ISDIR(info.st_mode) or info.st_uid != 0 or info.st_mode & 0o077:
        raise PermissionError(f"{REPOSITORY} must be a private root-owned directory")
    with (REPOSITORY / ".lock").open("a") as lock:
        if args.command == "scheduled":
            try:
                fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            except BlockingIOError:
                return
            run_scheduled()
            return
        fcntl.flock(lock, fcntl.LOCK_EX)
        if args.command == "create":
            create()
            refresh_index()
        elif args.command == "refresh-index":
            refresh_index()
        elif args.command == "rehearse-managed":
            rehearse_managed(resolve_point(args.name))
        elif args.command == "verify":
            print(verify(resolve_point(args.name))["capturedAt"])
        elif args.command == "stage":
            stage(resolve_point(args.name), args.destination)
        else:
            rehearse(resolve_point(args.name), args.destination)


if __name__ == "__main__":
    main()
