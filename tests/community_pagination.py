"""Exercise pagination in the built UI without contacting the live site."""
import mimetypes
import os
from pathlib import Path
from urllib.parse import parse_qs, urlparse

from playwright.sync_api import expect, sync_playwright

dist = Path(__file__).resolve().parents[1] / 'ojtime-frontend/dist'
origin = 'http://ojtime.test'
errors, reads, posted = [], [], []
author = dict(authorId=8, authorName='测试同学', createdAt='2026-12-01T12:00:00+08:00')


def serve(route):
    url = urlparse(route.request.url)
    path = url.path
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
            'identity.student', 'discuss.post', 'ranking.view', 'problem.view'])
    elif path == '/api/clazz/my-led-group-status':
        data = False
    elif path == '/api/live/updates':
        route.fulfill(content_type='text/event-stream', body='data: ready\n\n')
        return
    elif path == '/api/rating':
        offset = int(parse_qs(url.query).get('offset', ['0'])[0])
        data = [dict(userId=i, username='student', rank=i, value=1500, tier='green')
                for i in range(offset+1, offset+52)]
    elif path in {'/api/solutions', '/api/contests', '/api/pastes', '/api/training', '/api/announcements',
                  '/api/records', '/api/my-files', '/api/shop/orders', '/api/coin/transactions', '/api/ladder'}:
        q = parse_qs(url.query)
        n, size = int(q['page'][0]), int(q['size'][0])
        reads.append((path, n, size))
        data = dict(page=n, size=size, total=161, items=[], rows=[], usedBytes=0, quotaBytes=1024)
    elif path.endswith('/replies') and route.request.method == 'POST':
        data = dict(id=500, **author, **route.request.post_data_json)
        posted.append(data)
    elif path.startswith('/api/discussions') or path == '/api/problems':
        q = parse_qs(url.query)
        n, size = int(q['page'][0]), int(q['size'][0])
        reads.append((path, n, size))
        ids = range((n-1)*size+1, min(47, n*size)+1)
        data = dict(page=n, size=size, total=47)
        if path == '/api/discussions':
            data['items'] = [dict(id=i, title=f'讨论 {i}', category='bug', replyCount=47, **author) for i in ids]
        elif path == '/api/problems':
            data['items'] = [dict(id=i, pid=f'T{i:04}', title=f'试题 {i}', type='normal', difficulty=1,
                                  isPublic=True, tags=[], submitCount=0, acCount=0) for i in ids]
        else:
            if q.get('desc') == ['true']:
                ids = [48-i for i in ids]
            replies = [dict(id=i, content=f'内容 {i}', **author) for i in ids]
            if 35 in ids:
                replies.append(dict(id=135, parentId=35, content='楼中楼', **author))
            replies.extend(r for r in posted if r['parentId'] in ids)
            data.update(id=int(path.split('/')[-1]), title='讨论测试', content='正文', category='bug',
                        replies=replies, **author)
    route.fulfill(json=dict(code=0, data=data))


def check_page(n):
    expect(page.locator('.list-pager .el-pager .is-active')).to_have_text([str(n)] * 2)
    assert int(parse_qs(urlparse(page.url).query).get('page', ['1'])[0]) == n, page.url


def check_position(top):
    page.wait_for_function("y => Math.abs(document.querySelector('.layout-main').scrollTop - y) < 4", arg=top)


def check_reload(top, selector):
    page.locator('.layout-main').evaluate('(el, y) => el.scrollTop = y', top)
    check_position(top)
    page.reload()
    expect(page.locator(selector).first).to_be_visible()
    check_page(2)
    check_position(top)


with sync_playwright() as pw:
    browser = pw.chromium.launch(executable_path=os.getenv('CHROMIUM_PATH'), args=['--no-sandbox'])
    page = browser.new_page(viewport={'width': 1366, 'height': 760})
    page.set_default_timeout(5000)
    page.add_init_script("localStorage.setItem('ojtime_token','fixture')")
    page.route(origin + '/**', serve)
    page.on('pageerror', lambda e: errors.append(str(e)))
    page.goto(origin + '/discussions')
    check_page(1)
    page.locator('.list-pager-bottom .btn-next').click()
    expect(page.locator('.discuss-row').first).to_contain_text('讨论 21')
    check_page(2)
    check_reload(620, '.discuss-row')
    row = page.locator('.discuss-row').nth(8)
    row.scroll_into_view_if_needed()
    before = page.locator('.layout-main').evaluate('el => el.scrollTop')
    row.click()
    expect(page.locator('#reply-1')).to_be_visible()
    page.locator('.list-pager-top .btn-next').click()
    expect(page.locator('#reply-135 .floor')).to_have_text('#35.1')
    check_page(2)
    assert reads.count(('/api/discussions/29', 2, 20)) == 1, reads
    check_reload(900, '#reply-35')
    page.locator('#reply-35').get_by_role('button', name='回复', exact=True).click()
    dialog = page.locator('.el-dialog:visible')
    dialog.locator('.cm-content, textarea').first.fill('测试回复')
    dialog.locator('.el-dialog__footer .el-button--primary').click()
    expect(page.locator('#reply-500 .floor')).to_have_text('#35.2')
    check_page(2)
    page.locator('.detail-back-btn').click()
    expect(page.locator('.discuss-row').first).to_contain_text('讨论 21')
    check_page(2)
    check_position(before)
    page.locator('.cat-filter .cat-chip').nth(1).click()
    expect(page.locator('.discuss-row').first).to_contain_text('讨论 1')
    check_page(1)

    page.goto(origin + '/discussions/1?page=99&size=10')
    expect(page.locator('#reply-41 .floor')).to_have_text('#41')
    check_page(5)
    page.locator('.list-pager-bottom .el-select').click()
    page.locator('.el-select-dropdown__item:visible').nth(1).click()
    expect(page.locator('#reply-20')).to_be_visible()
    check_page(1)
    page.locator('.list-pager-bottom .btn-next').click()
    expect(page.locator('#reply-21')).to_be_visible()
    check_page(2)
    expect(page.locator('.list-pager-top')).to_be_in_viewport()
    page.locator('.reply-order').get_by_text('倒序', exact=True).click()
    expect(page.locator('.floor').first).to_have_text('#47')
    expect(page.locator('#reply-135 .floor')).to_have_text('#35.1')
    check_page(1)
    assert 'desc=1' in page.url
    page.locator('.list-pager-top .btn-next').click()
    expect(page.locator('.floor').first).to_have_text('#27')
    check_reload(560, '#reply-27')
    expect(page.locator('.floor').first).to_have_text('#27')
    expect(page.locator('.floor').last).to_have_text('#8')
    page.locator('.list-pager-bottom .btn-next').click()
    expect(page.locator('.floor').first).to_have_text('#7')
    expect(page.locator('.floor').last).to_have_text('#1')
    check_page(3)
    page.locator('.reply-order').get_by_text('正序', exact=True).click()
    expect(page.locator('.floor').first).to_have_text('#1')
    check_page(1)
    assert 'desc=' not in page.url
    for width in [320, 390, 768]:
        page.set_viewport_size({'width': width, 'height': 720})
        expect(page.locator('.list-pager-top .el-pagination--small')).to_be_visible()
        assert page.locator('.list-pager').evaluate_all(
            'els => els.every(el => el.scrollWidth <= el.clientWidth + 2)'), width
    page.goto(origin + '/discussions/1?page=-3&size=2')
    expect(page.locator('#reply-20')).to_be_visible()
    check_page(1)
    page.goto(origin + '/problems?page=3&size=10')
    expect(page.locator('.compact-bank article').first).to_contain_text('试题 21')
    check_page(3)
    page.reload()
    expect(page.locator('.compact-bank article').first).to_contain_text('试题 21')
    check_page(3)
    page.set_viewport_size({'width': 1366, 'height': 760})
    for view in ['solutions', 'contests', 'homework', 'training', 'announcements', 'paste',
                 'records', 'my-files', 'shop', 'coin', 'ladder', 'ranking']:
        page.goto(origin + '/' + view + '?page=2')
        check_page(2)
        page.locator('.list-pager-top .btn-next').click()
        page.wait_for_url('**/' + view + '?page=3')
        check_page(3)
        page.reload()
        check_page(3)
    assert not errors, errors
    browser.close()
    print('Community pagination passed')
