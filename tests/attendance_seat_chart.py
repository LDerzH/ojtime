"""Browser regression for numbered classroom layouts and attendance seat corrections."""
import mimetypes
import os
from pathlib import Path
from urllib.parse import urlparse
from playwright.sync_api import expect, sync_playwright

origin = 'http://ojtime.test'
dist = Path(__file__).resolve().parents[1] / 'ojtime-frontend/dist'
session = dict(id=3, startedAt='2026-12-19T10:08:00+08:00', deadline='2026-12-19T10:18:00+08:00', network=None)
rows = [
    dict(userId=i, username=f'user{i}', realname=name, seat=seat, status=status, signedAt=session['startedAt'] if seat else None)
    for i, (name, seat, status) in enumerate([
        ('晓明', '０１', 'PRESENT'), ('小文', '1', 'VERIFY'), ('林悦', '21', 'PRESENT'),
        ('陈奇', None, 'PRESENT'), ('郭宁', None, 'LEAVE'), ('卢京', None, 'ABSENT'),
    ], 1)
]
layout = dict(room='机房 A', rows=4, columns=3, axis='COLUMN', serpentine=True, corner='FRONT_LEFT')
saved = None
requests = []


def serve(route):
    global saved
    req = route.request
    path = urlparse(req.url).path
    if not path.startswith('/api/'):
        file = dist / path.lstrip('/')
        if not file.is_file():
            file = dist / 'index.html'
        route.fulfill(path=str(file), content_type=mimetypes.guess_type(file)[0] or 'application/octet-stream')
        return
    student = req.headers.get('authorization') == 'Bearer student'
    data = []
    if path == '/api/settings':
        data = {}
    elif path == '/api/auth/me':
        role = 'student' if student else 'teacher'
        data = dict(id=7 if student else 4, realnameStatus=2, username='fixture',
                    permissions=['identity.' + role, 'clazz.member'])
    elif path == '/api/clazz/my-led-group-status':
        data = False
    elif path == '/api/clazz':
        data = dict(total=1, items=[dict(id=1, name='初三 A 班', myRole='student' if student else 'teacher')])
    elif path == '/api/clazz/1/attendance':
        data = dict(manager=not student, activeId=None, sessions=[session], leaves=[])
    elif path == '/api/clazz/1/attendance/sessions/3':
        data = dict(session=session, open=False, serverNow=session['deadline'], students=rows)
    elif path.endswith('/seat-layout'):
        if req.method == 'PUT':
            payload = req.post_data_json
            requests.append(payload)
            saved = payload['layout']
            data = saved
        else:
            data = dict(session=saved, rooms=[layout])
    elif path.endswith('/students/2') and req.method == 'POST':
        requests.append(req.post_data_json)
        rows[1]['seat'] = req.post_data_json['seat']
        data = None
    route.fulfill(json=dict(code=0, data=data))


with sync_playwright() as pw:
    browser = pw.chromium.launch(executable_path=os.environ.get('CHROMIUM_PATH'), args=['--no-sandbox'])
    page = browser.new_page(viewport=dict(width=390, height=844))
    page.route(origin+'/**', serve)
    page.add_init_script("localStorage.setItem('ojtime_token','teacher')")
    page.goto(origin + '/attendance')
    page.get_by_role('button', name='查看座次表').click()
    dialog = page.get_by_role('dialog', name='签到座次表')
    dialog.get_by_text('选择机房', exact=True).click()
    page.get_by_role('option', name='机房 A').click()
    expect(dialog.locator('.seat-grid tbody tr')).to_have_count(4)
    expected = [[1, 8, 9], [2, 7, 10], [3, 6, 11], [4, 5, 12]]
    for i, line in enumerate(expected):
        seats = dialog.locator('.seat-grid tbody tr').nth(i).locator('td')
        assert [seats.nth(j).get_attribute('data-seat') for j in range(3)] == [str(n) for n in line]
    dialog.get_by_role('button', name='保存并生成座次表').click()
    expect(dialog.get_by_role('heading', name='座位冲突 · 1 个座位')).to_be_visible()
    expect(dialog.locator('[data-seat="1"]')).to_contain_text('晓明')
    expect(dialog.locator('[data-seat="1"]')).to_contain_text('小文')
    expect(dialog.get_by_role('heading', name='座位号无效或超出布局 · 1 人')).to_be_visible()
    expect(dialog.get_by_role('heading', name='座位号缺失 · 1 人')).to_be_visible()
    expect(dialog.get_by_text('郭宁 · 已请假')).to_be_visible()
    expect(dialog.get_by_text('卢京 · 旷课')).to_be_visible()
    assert requests == [dict(layout=layout, rememberRoom=True)]
    assert dialog.evaluate('(el) => el.scrollWidth <= el.clientWidth + 2')
    page.evaluate("""window.print = () => {
      window.printed = document.querySelector('.attendance-seat-print table')?.textContent ?? '';
    }""")
    dialog.get_by_role('button', name='打印 / 保存 PDF').click()
    assert '晓明' in page.evaluate('window.printed')
    dialog.get_by_role('button', name='小文 · 更正座位').click()
    correction = page.get_by_role('dialog', name='更正考勤')
    correction.get_by_role('textbox', name='更正座位号').fill('2')
    correction.locator('textarea').fill('现场核对')
    correction.get_by_role('button', name='保存', exact=True).click()
    expect(correction).not_to_be_visible()
    page.get_by_role('button', name='查看座次表').click()
    expect(dialog.locator('[data-seat="2"]')).to_contain_text('小文')
    expect(dialog.get_by_role('heading', name='座位冲突 · 1 个座位')).to_have_count(0)
    assert requests[-1] == dict(status='SEAT', reason='现场核对', seat='2')
    page.close()

    student = browser.new_page()
    student.route(origin+'/**', serve)
    student.add_init_script("localStorage.setItem('ojtime_token','student')")
    student.goto(origin+'/attendance')
    expect(student).to_have_url(origin+'/dashboard')
    expect(student.get_by_role('button', name='查看座次表')).to_have_count(0)
    browser.close()
print('Verified column snake, invalid and duplicate seats, print layout, corrections and student visibility')
