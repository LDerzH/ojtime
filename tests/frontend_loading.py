"""Check the built assets in a fresh Chromium context, without sending data to a server."""
import mimetypes
import os
from datetime import datetime, timedelta, timezone
from pathlib import Path
from urllib.parse import urlparse

from playwright.sync_api import expect, sync_playwright

build = Path(__file__).resolve().parents[1] / 'ojtime-frontend/dist'
origin = 'http://ojtime.test'
attendance = '/api/clazz/1/attendance'
session = attendance + '/sessions/12'
perms = ['problem.view', 'contest.view', 'record.view', 'training.view', 'announcement.view',
         'checkin.use', 'discuss.view', 'ranking.view', 'record.submit']
errors = []
paths = []


def serve(route):
    path = urlparse(route.request.url).path
    paths.append(path)
    if not path.startswith('/api/'):
        file = build / path.lstrip('/')
        if not file.is_file():
            file = build / 'index.html'
        route.fulfill(path=str(file), content_type=mimetypes.guess_type(file)[0] or 'application/octet-stream')
        return
    data = []
    if path == '/api/auth/me':
        data = dict(id=3, username='demo', realnameStatus=2, permissions=perms + ['identity.' + role])
    elif path in ['/api/settings', '/api/dashboard', '/api/dashboard/overview', '/api/dashboard/tasks']:
        data = {}
    elif path == '/api/clazz':
        data = dict(total=1, items=[dict(id=1, name='初三一班', myRole=role)])
    elif path == '/api/clazz/my-led-group-status':
        data = False
    elif path in ['/api/announcements', '/api/training', '/api/problems', '/api/contests', '/api/records',
                  '/api/discussions', '/api/solutions', '/api/rating']:
        data = dict(items=[], total=0)
    elif path == '/api/announcements/popup-pending':
        data = dict(id=5, title='测试通知', content='**今天开始训练**') if popup else None
    elif path == '/api/problems/QA0001':
        data = dict(id=1, pid='QA0001', title='两数之和', type='normal', tags=[], difficulty=1,
                    hasData=True, content='## 题目描述\n\n计算两个整数的和。', timeMs=1000, memoryKb=65536)
    elif path == '/api/live/updates':
        route.fulfill(status=200, content_type='text/event-stream', body='data: ready\n\n')
        return
    elif path in [attendance, session]:
        now = datetime.now(timezone.utc)
        deadline = now + timedelta(minutes=10 if active else -10)
        entry = dict(id=12, deadline=deadline.isoformat(), startedAt=(deadline-timedelta(minutes=5)).isoformat())
        if path == attendance:
            data = dict(manager=True, activeId=12 if active else None, sessions=[entry], leaves=[])
        else:
            data = dict(open=active, session=entry, students=[], serverNow=now.isoformat())
    route.fulfill(json=dict(code=0, data=data))


def open_page(path, clock=False):
    paths.clear()
    page = browser.new_page(viewport={'width': 1366, 'height': 860})
    page.on('pageerror', lambda e: errors.append(str(e)))
    page.route(origin + '/**', serve)
    if role:
        page.add_init_script("localStorage.setItem('ojtime_token','fixture')")
    if clock:
        page.clock.install()
    page.goto(origin + path)
    return page


def missing(*names):
    return all(not any(name in url for name in names) for url in paths if url.endswith('.js'))


with sync_playwright() as pw:
    browser = pw.chromium.launch(executable_path=os.getenv('CHROMIUM_PATH'), args=['--no-sandbox'])
    popup = active = False
    for role in ('', 'student'):
        page = open_page('/dashboard')
        expect(page.locator('.dashboard')).to_be_visible()
        page.wait_for_timeout(350)
        assert missing('codemirror-', 'markdown-editor-', 'markdown-renderer-', 'AiChatCore-', 'element-data-'), paths
        scripts = [p for p in paths if p.endswith('.js')]
        assert len(scripts) <= 24, scripts
        assert sum((build / p.lstrip('/')).stat().st_size for p in scripts) < 1_000_000
        if role:
            page.locator('.user-dropdown .username').hover()
            page.get_by_text('我的请假', exact=True).last.click()
            expect(page.get_by_role('heading', name='申请请假')).to_be_visible()
        page.close()
    popup = True
    page = open_page('/dashboard')
    expect(page.get_by_text('今天开始训练', exact=True)).to_be_visible()
    assert missing('codemirror-', 'markdown-editor-')
    page.close()
    popup = False
    page = open_page('/problems/QA0001')
    expect(page.get_by_text('计算两个整数的和。')).to_be_visible()
    assert missing('codemirror-', 'markdown-editor-'), paths
    page.get_by_role('button', name='IDE', exact=True).click()
    expect(page.locator('.cm-editor').first).to_be_visible()
    expect(page.locator('.ide-lang .el-select__wrapper')).to_have_css('display', 'flex')
    assert not missing('codemirror-')
    page.close()
    role = 'teacher'
    for active in [False, True]:
        page = open_page('/attendance', clock=True)
        expect(page.get_by_role('heading', name='初三一班')).to_be_visible()
        page.wait_for_timeout(250)
        assert paths.count(session) == 1, paths
        page.clock.fast_forward(6000)
        page.wait_for_timeout(250)
        assert paths.count(session) == (2 if active else 1), paths
        page.evaluate("Object.defineProperty(document, 'hidden', {value:true, configurable:true}); document.dispatchEvent(new Event('visibilitychange'))")
        count = paths.count(attendance)
        page.clock.fast_forward(125000)
        page.wait_for_timeout(200)
        assert paths.count(attendance) == count
        page.evaluate("delete document.hidden; document.dispatchEvent(new Event('visibilitychange'))")
        page.wait_for_timeout(300)
        assert paths.count(attendance) == count + 1
        page.close()
    browser.close()
assert not errors, errors
print('Dashboard asset budget, lazy announcements, leave center, problem IDE and visible attendance refresh passed.')
