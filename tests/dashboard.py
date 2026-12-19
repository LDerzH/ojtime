"""Exercise the actual production frontend with synthetic teaching and learning responses."""
import mimetypes
import os
from pathlib import Path
from urllib.parse import urlparse
from playwright.sync_api import expect, sync_playwright

origin = 'http://ojtime.test'
dist = Path(__file__).resolve().parents[1] / 'ojtime-frontend/dist'
captures = os.environ.get('OJTIME_CAPTURE_DIR')
errors, paths = [], []
perms = ['contest.view','contest.participate.student','problem.view','training.view','record.view.self',
         'announcement.view','ranking.view','checkin.use']
tasks = [
    dict(id=11, kind='homework', state='running', title='动态规划入门 · 线性递推', problemCount=5,
         beginAt=None, endAt='2026-12-21T20:00:00+08:00'),
    dict(id=12, kind='contest', state='upcoming', title='初三信息学周测', problemCount=4,
         beginAt='2026-12-25T14:30:00+08:00', endAt='2026-12-25T16:30:00+08:00'),
]
student = dict(deadlines=[dict(tasks[0],submitted=2),tasks[1]], reviews=[],
               practice=dict(pid='DP0018',title='最长上升子序列'),
               training=dict(id=88, title='从递推到背包',stage=2,stages=5,stageTitle='背包问题'))
teacher = dict(deadlines=tasks, reviews=[dict(clazzId=2,name='初三二班',pending=3),dict(clazzId=1,name='初三一班',pending=1)],
               feedback=dict(homeworkId=11,students=32,pid='DP0018',struggling=8))


def serve(route):
    path = urlparse(route.request.url).path
    paths.append(path)
    if not path.startswith('/api/'):
        f = dist / path.lstrip('/')
        if not f.is_file():
            f = dist / 'index.html'
        route.fulfill(path=str(f), content_type=mimetypes.guess_type(f)[0] or 'application/octet-stream')
        return
    data = []
    if path == '/api/auth/me':
        scope = perms + (['identity.teacher','clazz.member','training.create'] if role=='teacher' else [])
        data = dict(id=3,username='test',realnameStatus=2,permissions=[] if role=='limited' else scope)
    elif path == '/api/settings':
        data = {}
    elif path == '/api/dashboard/overview':
        if fail:
            route.fulfill(json=dict(code=500,message='加载失败'))
            return
        data = {'teacher':teacher,'student':student}.get(role, dict(deadlines=[],reviews=[]))
    elif path == '/api/clazz':
        data = dict(total=2,items=[dict(id=1,name='初三一班',myRole='teacher'),dict(id=2,name='初三二班',myRole='teacher')])
    elif path == '/api/clazz/my-led-group-status':
        data = False
    elif path in ('/api/clazz/1/attendance','/api/clazz/2/attendance'):
        data = dict(manager=True,activeId=None,sessions=[],leaves=[dict(id=7,username='demo',realname='测试学生',
                    status='PENDING', reason='参加校运会',beginsAt='2026-12-21T08:30:00+08:00',endsAt='2026-12-21T10:00:00+08:00')])
    elif path in ('/api/problems','/api/training','/api/records','/api/contests','/api/discussions'):
        data = dict(total=100,items=[])
    elif path == '/api/announcements':
        data = dict(total=1,items=[dict(id=9,title='本周训练安排')])
    elif path == '/api/announcements/popup-pending':
        data = None
    elif path == '/api/contests/banner-list':
        data = [dict(tasks[1],status='upcoming',rule='OI')]
    elif path == '/api/live/updates':
        route.fulfill(status=200,content_type='text/event-stream',body='data: ready\\n\\n')
        return
    route.fulfill(json=dict(code=0,data=data))


def layout(width):
    page.set_viewport_size(dict(width=width,height=895))
    page.wait_for_timeout(220)
    if captures:
        page.screenshot(path=str(Path(captures)/f'dashboard-{role}-{width}.jpg'),quality=85)
    bad = page.evaluate("""() => [...document.querySelectorAll('.layout-main,.dashboard,.today,.today .item,.recent-card,.hero')]
        .filter(e => e.clientWidth && e.scrollWidth > e.clientWidth+2).map(e=>[e.className,e.clientWidth,e.scrollWidth])""")
    assert not bad,(role,width,bad)


with sync_playwright() as pw:
    browser = pw.chromium.launch(executable_path=os.getenv('CHROMIUM_PATH'),args=['--no-sandbox'])
    fail = False
    for role in ('student','teacher','limited','guest'):
        paths.clear()
        page = browser.new_page(viewport=dict(width=1366,height=895),timezone_id='Asia/Shanghai')
        page.set_default_timeout(5000)
        if role!='guest':
            page.add_init_script("localStorage.setItem('ojtime_token','fixture');localStorage.setItem('ojtime.attendance.defaultClass.3','1')")
        if role=='teacher':
            page.add_init_script("localStorage.setItem('ojtime-theme','dark')")
        page.route(origin+'/**',serve)
        page.on('pageerror',lambda e:errors.append(str(e)))
        page.goto(origin+'/dashboard')
        panel = page.locator('.today')
        if role=='guest':
            expect(page.locator('.hero')).to_be_visible()
            expect(panel).to_have_count(0)
            expect(page.locator('.stats')).to_be_visible()
            assert '/api/dashboard/overview' not in paths
        else:
            expect(panel).to_be_visible()
            expect(panel.locator('.agenda')).to_have_attribute('aria-busy','false')
            assert paths.count('/api/dashboard/overview')==1,paths
            assert not set(paths).intersection(['/api/problems','/api/training','/api/records','/api/contests']), paths
        if role=='student':
            expect(panel).to_contain_text('已提交 2 / 5 题')
            expect(panel.locator('a[href="/specialty-training/88"]')).to_contain_text('背包问题')
            expect(panel.locator('a[href="/problems/DP0018"]')).to_contain_text('继续练习')
            expect(panel.locator('a[href="/contests/11"]')).to_be_visible()
            expect(panel.locator('a[href="/attendance"]')).to_have_count(0)
        if role=='teacher':
            expect(panel.locator('a[href="/contests/11/ranking"]')).to_contain_text('8 人尝试后未通过')
            expect(panel.locator('a[href="/attendance"]')).to_have_text('班级签到')
            expect(panel.locator('.review')).to_have_count(1)
        if role=='limited':
            expect(panel.locator('a')).to_have_count(0)
            assert '/api/contests/banner-list' not in paths
        for width in (1366,768,390,320):
            layout(width)
        if role=='teacher':
            panel.get_by_role('button',name='还有 1 个班待审核，展开查看').click()
            expect(panel.locator('.review')).to_have_count(2)
            panel.locator('.review').first.click()
            expect(page.get_by_role('dialog',name='请假审核')).to_be_visible()
            expect(page.get_by_role('dialog',name='请假审核')).to_contain_text('参加校运会')
            assert '/api/clazz/2/attendance' in paths and '/api/clazz/1/attendance' not in paths,paths
            assert page.evaluate("localStorage.getItem('ojtime.attendance.defaultClass.3')")=='1'
            page.goto(origin+'/attendance')
            expect(page.get_by_role('heading',name='初三一班')).to_be_visible()
            expect(page.get_by_role('dialog',name='请假审核')).to_have_count(0)
        if role=='student':
            fail = True
            panel.get_by_role('button',name='刷新安排').click()
            expect(panel).to_contain_text('暂时无法读取安排')
            fail = False
            panel.get_by_role('button',name='重新加载').click()
            expect(panel).to_contain_text('已提交 2 / 5 题')
        page.close()
    browser.close()
assert not errors, errors
print('Dashboard roles, deadline and practice links, default class, review drawer, retry and 320–1366px layouts verified.')
