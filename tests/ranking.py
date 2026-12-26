import mimetypes, os
from pathlib import Path
from urllib.parse import urlparse
from playwright.sync_api import sync_playwright, expect

build=Path(__file__).resolve().parents[1]/'ojtime-frontend/dist'
rows=[
 dict(rank=1,userId=104,username='teacher104',realname='',teacher=True,solvedCount=1,penalty=0,totalScore=100),
 dict(rank=2,userId=101,username='alpha101',realname='',clazzId=10,clazzName='甲班',groupId=21,solvedCount=1,penalty=0,totalScore=100),
 dict(rank=3,userId=102,username='alpha102',realname='',clazzId=10,clazzName='甲班',groupId=None,solvedCount=1,penalty=0,totalScore=75),
 dict(rank=4,userId=103,username='beta103',realname='',clazzId=11,clazzName='乙班',groupId=None,solvedCount=1,penalty=0,totalScore=50),
]
for row in rows:
 row['cells']=[dict(attempts=1, solved=True, score=row['totalScore'],earnedScore=row['totalScore'])]
def serve(route):
 path=urlparse(route.request.url).path
 if path.startswith('/api/'):
  if path=='/api/contests/12/ranking' and mode in ['denied','failed']:
   route.fulfill(status=403 if mode=='denied' else 503,json=dict(code=1,message='test'))
   return
  if path in ['/api/contests/12/ranking', '/api/contests/13/ranking']:
   data=dict(contestId=12,kind='homework' if '/12/' in path else 'contest',rule='OI',frozen=False,generatedAt='2026-12-10T00:00:00Z',problems=[dict(problemId=1,pid=1,title='Fixture',score=100)],rows=[] if mode=="empty" else rows,clazzOptions=[dict(id=11,name='乙班'),dict(id=10,name='甲班')],clazzGroups={'10':[dict(id=21,name='第一组'),dict(id=22,name='空小组')]})
  elif path=='/api/auth/me':
   data=dict(id=99,username='fixture',permissions=[],realnameStatus=2)
  elif path=='/api/settings':
   data={}
  else:
   data=[]
  route.fulfill(json=dict(code=0,data=data))
  return
 asset=build/path.lstrip('/')
 if not asset.is_file(): asset=build/'index.html'
 route.fulfill(path=str(asset),content_type=mimetypes.guess_type(asset)[0] or 'application/octet-stream')

mode='ok'
with sync_playwright() as pw:
 browser=pw.chromium.launch(timeout=8000,executable_path=os.getenv('CHROMIUM_PATH'),args=['--no-sandbox'])
 page=browser.new_page()
 page.route('http://ojtime.test/**',serve)
 page.add_init_script("localStorage.setItem('ojtime_token','fixture')")
 page.goto('http://ojtime.test/contests/12/ranking')
 scope=page.locator('.contest-ranking')
 classes=scope.locator('.clazz-select')
 class_control = classes.get_by_role('combobox')
 groups=scope.locator('.group-select')
 expect(scope.get_by_text('alpha101')).to_be_visible()
 expect(groups).to_have_count(0)
 class_control.press('Enter')
 assert page.get_by_role('option').all_text_contents() == ['全部班级', '乙班', '甲班']
 page.get_by_role('option',name='甲班').click()
 expect(groups).to_be_visible()
 group_control = groups.get_by_role('combobox')
 group_control.press('Enter')
 page.get_by_role('option',name='第一组').click()
 expect(scope.get_by_text('alpha101')).to_be_visible()
 expect(scope.get_by_text('alpha102')).to_have_count(0)
 expect(scope.get_by_text('共 1 人')).to_be_visible()
 expect(group_control).to_have_attribute('aria-expanded', 'false')
 group_control.press('Enter')
 page.get_by_role('option',name='未分组').click()
 expect(scope.get_by_text('alpha102')).to_be_visible()
 expect(scope.get_by_text('alpha101')).to_have_count(0)
 expect(group_control).to_have_attribute('aria-expanded', 'false')
 group_control.press('Enter')
 page.get_by_role('option',name='空小组').click()
 expect(scope.get_by_text('共 0 人')).to_be_visible()
 expect(class_control).to_have_attribute('aria-expanded', 'false')
 class_control.press('Enter')
 page.get_by_role('option',name='乙班').click()
 expect(groups).to_have_count(0)
 expect(scope.get_by_text('beta103')).to_be_visible()
 expect(class_control).to_have_attribute('aria-expanded', 'false')
 class_control.press('Enter')
 page.get_by_role('option',name='甲班').click()
 expect(scope.get_by_text('共 2 人')).to_be_visible()
 expect(scope.get_by_text('全榜名次',exact=True)).to_be_visible()
 settings = scope.get_by_role('button', name='显示设置')
 popover = page.locator('.ranking-display-popover')
 teacher_switch = popover.get_by_role('switch', name='显示教师')
 expect(scope.locator('.clazz-filter .el-switch')).to_have_count(0)
 expect(popover).not_to_be_visible()
 settings.press('Enter')
 expect(popover).to_be_visible()
 expect(teacher_switch).to_have_attribute('aria-checked', 'false')
 expect(scope.get_by_text('teacher104',exact=True)).to_have_count(0)
 teacher_switch.press('Space')
 expect(teacher_switch).to_have_attribute('aria-checked', 'true')
 expect(scope.get_by_text('teacher104',exact=True)).to_have_count(0)
 expect(classes).to_be_visible()
 expect(groups).to_be_visible()
 settings.press('Enter')
 expect(popover).not_to_be_visible()
 expect(class_control).to_have_attribute('aria-expanded', 'false')
 class_control.press('Enter')
 page.get_by_role('option', name='全部班级').click()
 expect(scope.get_by_text('teacher104',exact=True)).to_be_visible()
 expect(scope.get_by_text('alpha101',exact=True)).to_be_visible()
 expect(scope.get_by_text('共 4 人')).to_be_visible()
 teacher_row = scope.locator('.ranking-total-table tbody tr').filter(has_text='teacher104')
 expect(teacher_row.locator('td').nth(2)).to_have_text('—')
 scope.get_by_text('单题榜',exact=True).click()
 expect(scope.get_by_text('teacher104',exact=True)).to_be_visible()
 expect(scope.get_by_text('alpha101',exact=True)).to_be_visible()
 settings.press('Enter')
 expect(popover).to_be_visible()
 teacher_switch.press('Space')
 expect(scope.get_by_text('teacher104',exact=True)).to_have_count(0)
 expect(scope.get_by_text('alpha101',exact=True)).to_be_visible()
 page.goto('http://ojtime.test/contests/13/ranking')
 page.set_viewport_size(dict(width=390, height=840))
 settings.press('Enter')
 expect(popover).to_be_visible()
 expect(teacher_switch).to_have_attribute('aria-checked', 'false')
 expect(scope.get_by_text('teacher104',exact=True)).to_have_count(0)
 teacher_switch.press('Space')
 expect(scope.get_by_text('teacher104',exact=True)).to_be_visible()
 expect(scope.get_by_text('alpha101',exact=True)).to_be_visible()
 page.goto('http://ojtime.test/contests/12/ranking')
 mode='denied'
 page.reload()
 expect(scope.get_by_text('无权查看此榜单',exact=True)).to_be_visible()
 expect(scope.get_by_role('button',name='返回作业或比赛')).to_be_visible()
 mode='failed'
 page.reload()
 expect(scope.get_by_text('榜单加载失败',exact=True)).to_be_visible()
 mode='empty'
 scope.get_by_role('button',name='重试').click()
 expect(scope.get_by_text('暂无上榜记录',exact=True)).to_be_visible()
 print('Browser verified: default-off teacher visibility on homework and contest boards, total and problem ranks, class/groups and error states')
 browser.close()
