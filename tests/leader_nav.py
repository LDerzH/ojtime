import mimetypes, os
from pathlib import Path
from urllib.parse import urlparse
from playwright.sync_api import sync_playwright, expect

build=Path(__file__).resolve().parents[1]/'ojtime-frontend/dist'
rows=[
 dict(rank=1,userId=101,username='alpha101',realname='',clazzId=10,clazzName='甲班',groupId=21,solvedCount=1,penalty=0,totalScore=100),
 dict(rank=2,userId=102,username='alpha102',realname='',clazzId=10,clazzName='甲班',groupId=None,solvedCount=1,penalty=0,totalScore=75),
 dict(rank=3,userId=103,username='beta103',realname='',clazzId=11,clazzName='乙班',groupId=None,solvedCount=1,penalty=0,totalScore=50),
]
for row in rows:
 row['cells']=[dict(attempts=1, solved=True, score=row['totalScore'],earnedScore=row['totalScore'])]
leader = False
requests = []
def serve(route):
 path=urlparse(route.request.url).path
 if path.startswith('/api/'):
  requests.append(path)
  if path=='/api/contests/12/ranking':
   data=dict(contestId=12,kind='homework',rule='OI',frozen=False,generatedAt='2026-12-10T00:00:00Z',problems=[dict(problemId=1,pid=1,title='Fixture',score=100)],rows=rows,clazzGroups={'10':[dict(id=21,name='第一组'),dict(id=22,name='空小组')]})
  elif path=='/api/auth/me':
   data=dict(id=99,username='fixture',permissions=[],realnameStatus=2)
  elif path=='/api/clazz/my-led-group-status':
   data=leader
  elif path=='/api/clazz/my-led-groups':
   data=[dict(clazzId=10,clazzName='甲班',id=21,name='第一组',students=[])] if leader else []
  elif path=='/api/settings':
   data={}
  else:
   data=[]
  route.fulfill(json=dict(code=0,data=data))
  return
 asset=build/path.lstrip('/')
 if not asset.is_file(): asset=build/'index.html'
 route.fulfill(path=str(asset),content_type=mimetypes.guess_type(asset)[0] or 'application/octet-stream')


with sync_playwright() as pw:
 browser=pw.chromium.launch(timeout=8000,executable_path=os.getenv('CHROMIUM_PATH'),args=['--no-sandbox'])
 for mobile in (False, True):
  leader = False
  requests.clear()
  page=browser.new_page(viewport={'width':390 if mobile else 1280,'height':800})
  page.route('http://ojtime.test/**',serve)
  page.add_init_script("localStorage.setItem('ojtime_token','fixture')")
  with page.expect_response('**/api/clazz/my-led-group-status'):
   page.goto('http://ojtime.test/contests/12/ranking')
  if mobile: page.get_by_role('button',name='打开菜单').click()
  button=page.get_by_role('button',name='我的小组',exact=True)
  expect(button).to_have_count(0)
  leader=True
  page.evaluate("window.dispatchEvent(new Event('focus'))")
  expect(button).to_be_visible()
  assert '/api/clazz/my-led-groups' not in requests
  button.click()
  heading=page.get_by_role('heading',name='甲班 · 第一组')
  expect(heading).to_be_visible()
  assert requests.count('/api/clazz/my-led-groups') == 1
  leader=False
  page.evaluate("document.dispatchEvent(new Event('visibilitychange'))")
  expect(heading).to_have_count(0)
  if mobile: page.get_by_role('button',name='打开菜单').click()
  expect(button).to_have_count(0)
  page.close()
 print('Desktop and mobile leader appointment, roster loading and revocation passed.')
 browser.close()
