"""Publish one System announcement and changelog entry for a verified OJTime release."""

import datetime
import json
import re
import subprocess
from zoneinfo import ZoneInfo

CATEGORIES = (
    ('breaking', '需要留意的变更'),
    ('features', '新增功能'),
    ('fixes', '问题修复'),
    ('maintenance', '体验与稳定性'),
)
VERSION = re.compile(r'(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)')
BEIJING = ZoneInfo('Asia/Shanghai')

PUBLISH_SQL = """
BEGIN;
LOCK TABLE public.system_setting, public.announcement, public.changelog IN SHARE ROW EXCLUSIVE MODE;
CREATE TEMP TABLE release_notes_payload ON COMMIT DROP AS
SELECT CAST(:'payload' AS jsonb) AS body;

DO $release$
DECLARE
    details jsonb;
    current_version text;
    author bigint;
    release_date date;
    headline text;
BEGIN
    SELECT body INTO STRICT details FROM release_notes_payload;
    IF EXISTS (SELECT 1 FROM public.changelog WHERE note = details->>'note') THEN
        RETURN;
    END IF;

    SELECT btrim(value) INTO current_version FROM public.system_setting WHERE key = 'site.version';
    IF current_version IS DISTINCT FROM details->>'baseVersion' THEN
        RAISE EXCEPTION 'Site version changed during deployment';
    END IF;

    SELECT id INTO STRICT author FROM public.users WHERE id = 1 AND realname = 'System';
    release_date := (clock_timestamp() AT TIME ZONE 'Asia/Shanghai')::date;
    headline := '🎉 OJTime 升级公告 v' || (details->>'version');
    IF EXISTS (SELECT 1 FROM public.announcement WHERE title = headline)
       OR EXISTS (SELECT 1 FROM public.changelog WHERE version = details->>'version') THEN
        RAISE EXCEPTION 'Release version already has a separately authored record';
    END IF;

    INSERT INTO public.announcement (title, content, published, owner_id)
    VALUES (headline, details->>'announcement', true, author);

    INSERT INTO public.changelog (version, released_at, items, note, created_by)
    VALUES (details->>'version', release_date, details->>'items', details->>'note', author);

    UPDATE public.system_setting
    SET value = details->>'version', updated_at = clock_timestamp()
    WHERE key = 'site.version';
END
$release$;
SELECT version FROM public.changelog WHERE note = (SELECT body->>'note' FROM release_notes_payload);
COMMIT;
"""


def load_notes(path, revision):
    with path.open(encoding='utf-8') as file:
        raw = json.load(file)
    if not isinstance(raw, dict) or raw.get('revision') != revision:
        raise ValueError('Release notes must identify the bundle revision')
    unexpected = set(raw) - {'revision', *(key for key, _ in CATEGORIES)}
    if unexpected:
        raise ValueError(f'Unknown release notes fields: {", ".join(sorted(unexpected))}')
    notes = {}
    for key, _ in CATEGORIES:
        values = raw.get(key, [])
        if not isinstance(values, list) or any(not isinstance(v, str) or not v.strip() for v in values):
            raise ValueError(f'Release notes field {key} must contain nonempty text entries')
        notes[key] = [line.strip() for line in values]
    if not any(notes.values()):
        raise ValueError('A release announcement needs at least one change')
    if len(render_items(notes)) > 30_000:
        raise ValueError('Release notes exceed the changelog length limit')
    return notes


def next_version(version, notes):
    match = VERSION.fullmatch(version)
    if not match:
        raise ValueError(f'Site version must use MAJOR.MINOR.PATCH: {version!r}')
    major, minor, patch = map(int, match.groups())
    if notes['breaking']:
        return f'{major + 1}.0.0'
    if notes['features']:
        return f'{major}.{minor + 1}.0'
    return f'{major}.{minor}.{patch + 1}'


def render_items(notes):
    sections = []
    for key, label in CATEGORIES:
        if notes[key]:
            entries = ['- ' + item.replace('\n', '\n  ') for item in notes[key]]
            sections.append(f'## {label}\n\n' + '\n'.join(entries))
    return '\n\n'.join(sections)


def make_payload(revision, base_version, notes):
    version = next_version(base_version, notes)
    items = render_items(notes)
    date = datetime.datetime.now(BEIJING).date().isoformat()
    return {
        'baseVersion': base_version,
        'version': version,
        'note': f'常规发布 · {revision}',
        'items': items,
        'announcement': f'各位同学、老师：\n\nOJTime **v{version}** 已上线。\n\n{items}\n\n**System**\n\n{date}',
    }


def query(sql, **params):
    command = ['docker', 'exec', '-i', 'ojtime-pg', 'psql',
               '-XqAt', '-U', 'ojtime', '-d', 'ojtime', '-v', 'ON_ERROR_STOP=1']
    for key, value in params.items():
        command.extend(('-v', f'{key}={value}'))
    return subprocess.run(command, input=sql, capture_output=True, text=True, check=True).stdout.strip()


def prepare(revision, notes):
    existing = query("SELECT version FROM public.changelog WHERE note = :'note';\n",
                     note=f'常规发布 · {revision}')
    if existing:
        return existing, None
    base_version = query("SELECT btrim(value) FROM public.system_setting WHERE key = 'site.version';\n")
    payload = make_payload(revision, base_version, notes)
    conflict = query(
        "SELECT EXISTS (SELECT 1 FROM public.changelog WHERE version = :'version') "
        "OR EXISTS (SELECT 1 FROM public.announcement WHERE title = '🎉 OJTime 升级公告 v' || :'version');\n",
        version=payload['version'],
    )
    if conflict == 't':
        raise ValueError(f"Version {payload['version']} already has a separately authored release record")
    return payload['version'], payload


def publish(payload):
    version = query(PUBLISH_SQL, payload=json.dumps(payload, ensure_ascii=False))
    if version != payload['version']:
        raise RuntimeError('Published changelog version did not match the planned version')
