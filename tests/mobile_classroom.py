"""Mobile flows against the built app. All accounts, assignments and records are synthetic."""
import mimetypes
import os
from pathlib import Path
from urllib.parse import urlparse

from playwright.sync_api import expect, sync_playwright

dist = Path(__file__).resolve().parents[1] / 'ojtime-frontend/dist'
origin = 'http://ojtime.test'
captures = os.environ.get('OJTIME_CAPTURE_DIR')
requests = []
errors = []
session = dict(id=3, startedAt='2026-12-19T10:12:00+08:00', deadline='2026-12-19T10:17:00+08:00', network='221.195.125.0/24')
names = ['林晓雨', '何文庭', '陈一凡', '许澄']
rows = [dict(userId=20+i, username='student'+str(i), realname=name, clazzName='初三 A 班', clazzId=1, rank=i+1,
             status=['PRESENT', 'VERIFY', 'LEAVE', 'ABSENT'][i], seat=str(12+i) if i<2 else None, seatConflict=i==1,
             ip='221.195.125.18' if i<2 else None, signedAt='2026-12-19T10:13:00+08:00' if i<2 else None,
             loginAt='2026-12-19T10:00:00+08:00', value=1562-i*45, tier='green', windowProblemCount=27-i, totalScore=295-i*30,
             cells=[dict(attempts=j+1, solved=j<2, score=100, earnedScore=100 if j<2 else 45,
                         lastSubmitId=200+j, lastSubmitMinutes=j+3) for j in range(6)]) for i,name in enumerate(names)]
titles = ['最长上升子序列', '【提高组】乌龟棋与多维动态规划（Tortoise Chess）', '数字三角形', '背包问题', '过河卒', '采药']
problems = [dict(problemId=i+1, id=i+1, pid=f'DP000{i+1}', title=title, difficulty=i+1, type='normal', isPublic=True,
                 ownerName='示例教师', ownerId=7, score=100, acCount=35-i, submitCount=76, tags=['动态规划','线性 DP'] if i==0 else [],
                 myStatus='AC' if i==0 else None) for i,title in enumerate(titles)]
leave = dict(id=12, clazzName='初三 A 班', sessionId=3, sessionStartedAt=session['startedAt'], status='PENDING',
             realname='陈一凡',username='student2',reason='参加校运会，申请请假')


def serve(route):
    path = urlparse(route.request.url).path
    requests.append(path)
    if not path.startswith('/api/'):
        file = dist / path.lstrip('/')
        if not file.is_file():
            file = dist / 'index.html'
        route.fulfill(path=str(file), content_type=mimetypes.guess_type(file)[0] or 'application/octet-stream')
        return
    data = []
    if path == '/api/settings':
        data = {}
    elif path == '/api/auth/me':
        data = dict(id=4, realnameStatus=2, username='demo', permissions=[
            'identity.'+role, 'ranking.view', 'problem.view', 'contest.view', 'training.view'])
    elif path == '/api/clazz/my-led-group-status':
        data = False
    elif path == '/api/clazz':
        data = dict(total=1,items=[dict(id=1, name='初三 A 班', myRole=role)])
    elif path == '/api/problems':
        data = dict(items=problems, total=1280)
    elif path == '/api/clazz/1/attendance':
        data = dict(manager=True, activeId=None, sessions=[session], leaves=[leave])
    elif path == '/api/clazz/1/attendance/sessions/3':
        data = dict(session=session, open=False, serverNow=session['deadline'], students=rows)
    elif path == '/api/attendance/leaves':
        data = [leave]
    elif path == '/api/rating':
        data = rows
    elif path == '/api/contests/12/ranking':
        data = dict(contestId=12, kind='homework', rule='OI', frozen=False, generatedAt=session['deadline'],
                    problems=problems, rows=rows, clazzOptions=[dict(id=1,name='初三 A 班')])
    elif path == '/api/live/updates':
        route.fulfill(content_type='text/event-stream',body='data: ready\n\n')
        return
    route.fulfill(json=dict(code=0,data=data))


def check(name, selector, width=390):
    expect(page.locator(selector).first).to_be_visible()
    page.wait_for_timeout(420 if name=='leave' else 180)
    if captures:
        page.screenshot(path=str(Path(captures) / f'{name}-{width}.jpg'),quality=85)
    overflow = page.evaluate("""() => [...document.querySelectorAll('.layout-main, .el-card__body, .el-dialog, .compact-ranking, .compact-bank, .compact-roster, .filter-bar, .pager')]
        .filter(el => el.clientWidth && el.scrollWidth > el.clientWidth + 2)
        .map(el => [el.className, el.clientWidth, el.scrollWidth])""")
    assert not overflow, (name, width, overflow)


with sync_playwright() as pw:
    browser = pw.chromium.launch(executable_path=os.getenv('CHROMIUM_PATH'),args=['--no-sandbox'])
    page = browser.new_page(viewport={'width':390,'height':844}, timezone_id='Asia/Shanghai')
    page.add_init_script("localStorage.setItem('ojtime_token','fixture')")
    page.route(origin+'/**',serve)
    page.on('pageerror',lambda e:errors.append(str(e)))
    for name, path, selector in [
        ('bank','/problems','.compact-bank article'),
        ('ranking','/ranking','.compact-ranking li'),
        ('contest','/contests/12/ranking','.compact-scores'),
        ('attendance','/attendance','.person summary'),
    ]:
        role = 'teacher' if name=='attendance' else 'student'
        page.goto(origin+path)
        for width in [320,768,390]:
            page.set_viewport_size({'width':width,'height':844})
            check(name, selector, width)
        if name == 'bank':
            expect(page.get_by_text(titles[1],exact=True)).to_be_visible()
            page.get_by_role('button',name='筛选',exact=True).click()
            check('filters','.filter-actions')
            page.get_by_role('button',name='重置',exact=True).click()
            before = requests.count('/api/problems')
            page.get_by_label('题号或题名', exact=True).fill('背包')
            page.get_by_role('button',name='搜索题目',exact=True).click()
            page.wait_for_timeout(700)
            assert requests.count('/api/problems') == before + 1
        if name == 'contest':
            assert not any('/xlsx-' in x for x in requests)
            expect(page.locator('.compact-score a.cell-score').first).to_have_attribute('href','/records/200')
            page.get_by_text('单题榜',exact=True).click()
            check('single','.single-title')
            expect(page.get_by_text('林晓雨',exact=True)).to_be_visible()
        if name == 'attendance':
            page.get_by_role('button',name='待核实 1').click()
            expect(page.locator('.person')).to_have_count(1)
            page.locator('.person summary').click()
            check('details','.person-details')
            expect(page.get_by_text('221.195.125.18',exact=True)).to_be_visible()
            page.get_by_role('button',name='更正考勤').click()
            expect(page.get_by_role('button',name='保存',exact=True)).to_be_visible()
            page.keyboard.press('Escape')
            page.get_by_role('button',name='清除筛选').click()
            page.get_by_placeholder('姓名、账号、文化课班级或座位号').fill('林晓')
            expect(page.locator('.person')).to_have_count(1)
            page.get_by_role('button',name='请假审核').click()
            expect(page.get_by_text(leave['reason'])).to_be_visible()
            page.keyboard.press('Escape')
            page.wait_for_timeout(350)
        page.set_viewport_size({'width':1366,'height':850})
        expect(page.locator(selector)).to_have_count(0)
        expect(page.locator('.el-table').first).to_be_visible()
        page.set_viewport_size({'width':390,'height':844})
    role = 'student'
    page.goto(origin + '/problems')
    page.get_by_role('button',name='打开菜单').click()
    page.get_by_text('我的请假',exact=True).last.click()
    check('leave','.compact-dates')
    page.get_by_label('开始时间',exact=True).fill('2026-12-19T12:30')
    page.get_by_label('结束时间',exact=True).fill('2026-12-19T11:00')
    expect(page.get_by_text('结束时间必须晚于开始时间')).to_be_visible()
    page.get_by_label('结束时间',exact=True).fill('2026-12-19T14:00')
    page.get_by_placeholder('请填写请假原因').fill('参加活动')
    expect(page.get_by_role('button',name='提交申请')).to_be_enabled()
    page.set_viewport_size({'width':1280,'height':844})
    expect(page.locator('.leave-range .el-date-editor')).to_be_visible()
    page.set_viewport_size({'width':320,'height':844})
    expect(page.get_by_label('开始时间',exact=True)).to_have_value('2026-12-19T12:30')
    check('leave-filled','.compact-dates',320)
    browser.close()
assert not errors,errors
print('Mobile bank, filters, attendance, corrections, leave form and ranking layouts passed at 320–768 px.')
