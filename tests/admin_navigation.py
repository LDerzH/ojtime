import mimetypes
import os
from pathlib import Path
from urllib.parse import parse_qs, urlparse

from playwright.sync_api import expect, sync_playwright

build = Path(__file__).resolve().parents[1] / 'ojtime-frontend/dist'
owner_permissions = [
    'discuss.moderate', 'content.moderate', 'user.view', 'realname.review', 'solution.moderate',
    'stats.view', 'system.setting', 'system.sensitive', 'system.monitor', 'system.audit',
    'system.backup', 'pm.view', 'mute.view', 'ai.manage', 'paste.manage',
    'problem.create', 'problem.view.staff', 'judge.rejudge', 'problem.tag', 'training.create', 'identity.teacher',
    'announcement.manage', 'force.notice.send', 'banner.manage',
]
limited_requests = []
previews = []
confirmations = []

def serve(route):
    uri = urlparse(route.request.url)
    path = uri.path
    limited = route.request.headers.get('authorization') == 'Bearer limited'
    if path.startswith('/api/'):
        if limited:
            limited_requests.append(path)
        data = []
        if path == '/api/auth/me':
            data = dict(id=99, username='fixture', permissions=['content.moderate'] if limited else owner_permissions,
                        realnameStatus=2, isOwner=not limited)
        elif path == '/api/problems':
            problem = dict(id=14, pid='QA14', title='示例练习', type='normal', difficulty=2, isPublic=True,
                           timeMs=1000, memoryKb=262144, tags=[], ownerId=99)
            invalid = dict(problem, id=15, pid='QA15', title='不可重测', dataIssue='测试数据不完整')
            items = [invalid] if parse_qs(uri.query).get('dataIssues') else [problem, invalid]
            data = dict(items=items, total=len(items), page=1, size=20)
        elif path == '/api/problems/14/rejudge/preview':
            previews.append(route.request.post_data_json)
            version = previews[-1].get('dataVersion')
            data = dict(currentVersion=2, versions=[0,1,2], affected={None:5,0:0,1:2}[version],
                        skipped=3, accepted=0 if version==0 else 1, previewToken=f'preview-{len(previews)}')
        elif path == '/api/problems/14/rejudge':
            confirmations.append(route.request.post_data_json)
            if len(confirmations)==1:
                route.fulfill(json=dict(code=409, message='请重新预览后确认'))
                return
            data = dict(affected=2)
        elif path in ('/api/settings', '/api/admin/settings'):
            data = {}
        elif path == '/api/admin/mute/users':
            data = dict(total=1, items=[dict(userId=42, username='fixture-muted', realname='示例姓名', muted=False)])
        elif path == '/api/admin/reply-reviews':
            data = dict(total=2, items=[], pendingCount=2, aiApprovedCount=0)
        elif path == '/api/admin/pm-reviews':
            data = dict(total=3, items=[], pendingCount=3, aiApprovedCount=0)
        elif path == '/api/admin/reports' and parse_qs(uri.query).get('status') == ['pending']:
            data = [dict(id=1, targetType='discussion', status='pending', targetId=8, parentDiscussionId=8, targetTitle='示例举报', targetSnippet='正文摘要', targetAuthorId=42, targetAuthorName='作者'),
                    dict(id=2, targetType='reply', status='pending', targetId=9)]
        elif path == '/api/admin/reports/1/image':
            import base64
            assert parse_qs(uri.query).get('fileId') == ['88']
            route.fulfill(content_type='image/png', body=base64.b64decode(
                'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jKO0AAAAASUVORK5CYII='))
            return
        elif path == '/api/admin/reports/1/content':
            data = dict(text='原始  文本\n<div>仅显示原文</div>\n![](/api/files/88)', attachmentName='example.txt')
        elif path == '/api/realname/pending':
            data = dict(total=4, items=[])
        elif path == '/api/solutions/pending-count':
            data = dict(count=5)
        route.fulfill(json=dict(code=0, data=data))
        return
    asset = build / path.lstrip('/')
    if not asset.is_file():
        asset = build / 'index.html'
    route.fulfill(path=str(asset), content_type=mimetypes.guess_type(asset)[0] or 'application/octet-stream')

with sync_playwright() as pw:
    browser = pw.chromium.launch(executable_path=os.getenv('CHROMIUM_PATH'), args=['--no-sandbox'])
    page = browser.new_page(viewport=dict(width=1440, height=900))
    page.route('http://ojtime.test/**', serve)
    page.add_init_script("localStorage.setItem('ojtime_token','owner')")
    page.goto('http://ojtime.test/admin')
    menu = page.get_by_role('navigation', name='管理菜单')
    system = menu.get_by_role('button', name='系统', exact=True)
    review = menu.get_by_role('button', name='审核', exact=True)
    expect(system).to_have_attribute('aria-expanded', 'false')
    expect(review).to_have_attribute('aria-expanded', 'false')
    expect(menu.get_by_role('link', name='站点设置')).not_to_be_visible()
    system.click()
    expect(menu.get_by_role('link', name='站点设置')).to_be_visible()
    review.click()
    expect(system).to_have_attribute('aria-expanded', 'false')
    expect(menu.get_by_role('link', name='内容审核')).to_be_visible()
    expect(page.get_by_role('heading', name='审核待办')).to_be_visible()
    expect(page.get_by_role('heading', name='网站修改与发布约定')).to_have_count(0)
    expect(page.locator('.queue-card').filter(has_text='题解审核')).to_have_text('题解审核5')
    expect(page.locator('.queue-card').filter(has_text='私信复审')).to_have_text('私信复审3')
    page.locator('.queue-card').filter(has_text='举报处理').click()
    expect(page).to_have_url('http://ojtime.test/admin/reports')
    expect(page.get_by_role('heading', name='举报处理')).to_be_visible()
    expect(menu.get_by_role('link', name='内容审核')).to_have_attribute('aria-current', 'page')
    review_tabs = page.get_by_role('navigation', name='内容审核')
    expect(review_tabs.get_by_role('link', name='举报处理')).to_have_attribute('aria-current', 'page')
    expect(review_tabs.get_by_role('link', name='私信复审')).to_be_visible()
    reported_row = page.locator('tr').filter(has_text='示例举报')
    expect(reported_row.get_by_role('link', name='作者')).to_have_attribute('href', '/user/42')
    with page.expect_request('**/api/admin/reports/1/content'):
        reported_row.get_by_role('button', name='查看原文').click()
    preview = page.get_by_role('dialog', name='示例举报')
    expect(preview.locator('pre')).to_be_visible()
    assert preview.locator('pre').text_content() == '原始  文本\n<div>仅显示原文</div>\n![](/api/files/88)'
    assert preview.locator('pre div').count() == 0
    image = preview.get_by_role('img', name='举报内容中的图片')
    expect(image).to_be_visible()
    expect(image).to_have_attribute('src', __import__('re').compile(r'^blob:'))
    expect(preview.get_by_text('附件 example.txt')).to_be_visible()
    with page.expect_popup() as new_tab:
        preview.get_by_role('link', name='打开讨论').click()
    new_tab.value.close()
    expect(page).to_have_url('http://ojtime.test/admin/reports')
    preview.get_by_role('button', name='关闭', exact=True).last.click()
    expect(review).to_have_attribute('aria-expanded', 'true')

    page.goto('http://ojtime.test/admin/review-todo?tab=reply')
    expect(page).to_have_url('http://ojtime.test/admin/reply-reviews')
    expect(page.get_by_role('heading', name='内容复审', exact=False)).to_be_visible()
    page.goto('http://ojtime.test/admin/audit-center?tab=report')
    expect(page).to_have_url('http://ojtime.test/admin/reports')
    page.goto('http://ojtime.test/admin/content-rules')
    expect(page.get_by_role('heading', name='自动审核配置')).to_be_visible()
    page.get_by_role('button', name='去「AI 答疑配置」设置模型').click()
    expect(page).to_have_url('http://ojtime.test/admin/ai-hub?tab=settings')
    expect(page.get_by_role('tab', name='AI 答疑配置')).to_have_attribute('aria-selected', 'true')

    page.goto('http://ojtime.test/admin/force-notice')
    notice_tabs = page.get_by_role('navigation', name='通知发布')
    expect(notice_tabs.get_by_role('link', name='强制通知')).to_have_attribute('aria-current', 'page')
    expect(notice_tabs.get_by_role('link', name='公告')).to_have_attribute('href', '/admin/announcements')
    expect(notice_tabs.get_by_role('link', name='首页横幅')).to_have_attribute('href', '/admin/banners')
    page.goto('http://ojtime.test/admin/settings')
    expect(page.get_by_role('navigation', name='站点设置').get_by_role('link', name='功能总览')).to_have_attribute('href', '/admin/features')

    page.goto('http://ojtime.test/admin/mute')
    username = page.get_by_role('link', name='fixture-muted', exact=True)
    expect(username).to_have_attribute('href', '/user/42')
    expect(page.get_by_role('link', name='示例姓名', exact=True)).to_have_attribute('href', '/user/42')
    username.click()
    expect(page).to_have_url('http://ojtime.test/user/42')

    page.goto('http://ojtime.test/admin/problems')
    problem_tabs = page.get_by_role('navigation', name='题库管理')
    expect(problem_tabs.get_by_role('link', name='题目')).to_have_attribute('aria-current', 'page')
    expect(problem_tabs.get_by_role('link', name='标签')).to_have_attribute('href', '/admin/tags')
    # 只预览不入队。选中空范围、取消、预览过期都不能静默发起重测。
    buttons = page.get_by_role('button', name='重测', exact=True)
    expect(buttons).to_have_count(2)
    expect(buttons.last).to_be_disabled()
    buttons.first.click()
    preview = page.get_by_role('dialog', name='选择重测范围')
    expect(preview).to_contain_text('将重测 5 条，含 1 条已通过')
    expect(preview).to_contain_text('跳过 3 条')
    version_select = preview.get_by_role('combobox', name='原数据版本')
    version_select.press('Enter')
    page.get_by_role('option', name='未记录版本').click()
    expect(preview.get_by_role('button', name='重测 0 条')).to_be_disabled()
    expect(version_select).to_have_attribute('aria-expanded', 'false')
    version_select.press('Enter')
    page.get_by_role('option', name='v1', exact=True).click()
    execute = preview.get_by_role('button', name='重测 2 条')
    expect(execute).to_be_enabled()
    execute.click()
    page.get_by_role('button', name='返回检查').click()
    assert not confirmations
    for attempt in (1,2):
        with page.expect_response(lambda response: urlparse(response.url).path == '/api/problems/14/rejudge'):
            execute.click()
            page.get_by_role('button', name='确认重测').click()
        if attempt==1:
            expect(preview).to_be_visible()
            expect(execute).to_be_enabled()
            assert len(confirmations)==1
    expect(preview).not_to_be_visible()
    assert previews==[{}, {'dataVersion':0}, {'dataVersion':1}, {'dataVersion':1}], previews
    assert confirmations==[{'dataVersion':1,'previewToken':f'preview-{n}'} for n in (3,4)], confirmations
    with page.expect_request(lambda req: parse_qs(urlparse(req.url).query).get('dataIssues') == ['true']):
        page.get_by_text('仅显示测试数据异常', exact=True).click()
    page.goto('http://ojtime.test/admin/specialty-training/123')
    training_tabs = page.get_by_role('navigation', name='训练管理')
    expect(training_tabs.get_by_role('link', name='闯关训练')).to_have_attribute('aria-current', 'page')
    expect(training_tabs.get_by_role('link', name='普通题单')).to_have_attribute('href', '/admin/training')
    expect(menu.get_by_role('link', name='站长设置')).to_have_count(0)
    page.locator('.user-dropdown .username').hover()
    expect(page.get_by_role('link', name='站长设置')).to_have_attribute('href', '/admin/owner-settings')

    mobile = browser.new_page(viewport=dict(width=390, height=840))
    mobile.route('http://ojtime.test/**', serve)
    mobile.add_init_script("localStorage.setItem('ojtime_token','limited')")
    mobile.goto('http://ojtime.test/admin')
    mobile_menu = mobile.get_by_role('navigation', name='管理菜单')
    expect(mobile_menu).not_to_be_visible()
    mobile.get_by_role('button', name='管理菜单').click()
    mobile_menu.get_by_role('button', name='审核', exact=True).click()
    expect(mobile_menu.get_by_role('link', name='内容审核')).to_have_attribute('href', '/admin/reports')
    expect(mobile_menu.get_by_role('link', name='私信复审')).to_have_count(0)
    expect(mobile_menu.get_by_role('link', name='站长设置')).to_have_count(0)
    mobile_menu.get_by_role('link', name='内容审核').click()
    expect(mobile).to_have_url('http://ojtime.test/admin/reports')
    expect(mobile_menu).not_to_be_visible()
    expect(mobile.get_by_role('navigation', name='内容审核')).to_have_count(0)
    mobile.get_by_role('button', name='打开菜单').click()
    expect(mobile.get_by_role('link', name='站长设置')).to_have_count(0)
    mobile.goto('http://ojtime.test/admin/owner-settings')
    expect(mobile).to_have_url('http://ojtime.test/dashboard')
    mobile.goto('http://ojtime.test/admin/pm-reviews')
    expect(mobile).to_have_url('http://ojtime.test/dashboard')
    assert not set(limited_requests).intersection({
        '/api/admin/reply-reviews', '/api/admin/pm-reviews', '/api/solutions/pending-count',
        '/api/realname/pending', '/api/admin/settings',
    }), limited_requests
    browser.close()
print('Verified admin desktop and mobile navigation, work queue counts, legacy links and limited reviewer access.')
