#!/usr/bin/env python3
"""Playwright regression test for Contest Arena problem switching, submission target, router-link, and screen guard reuse."""

import argparse
import json
import os
import sys
from playwright.sync_api import sync_playwright


def launch_browser(p):
    kwargs = {}
    if os.path.exists('/usr/bin/chromium'):
        kwargs['executable_path'] = '/usr/bin/chromium'
        kwargs['args'] = ['--no-sandbox']
    try:
        return p.chromium.launch(**kwargs)
    except Exception:
        return p.chromium.launch(executable_path='/usr/bin/chromium', args=['--no-sandbox'])


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--base-url', default='http://127.0.0.1:8088')
    args = parser.parse_args()
    base_url = args.base_url.rstrip('/')

    with sync_playwright() as p:
        browser = launch_browser(p)
        page = browser.new_page()
        page_errors = []
        unresolved_warnings = []
        submitted_payloads = []
        screen_switch_my_calls = 0

        page.on('pageerror', lambda e: page_errors.append(str(e)))
        page.on(
            'console',
            lambda m: unresolved_warnings.append(m.text)
            if 'Failed to resolve component' in m.text
            else None,
        )

        def handle_route(route):
            nonlocal screen_switch_my_calls
            url = route.request.url
            if '/api/studio/sdk/' in url:
                route.continue_()
                return
            if '/api/records' in url and route.request.method == 'POST':
                body = route.request.post_data or '{}'
                submitted_payloads.append(json.loads(body))
                route.fulfill(
                    status=200,
                    content_type='application/json',
                    body=json.dumps({
                        'code': 0,
                        'data': {
                            'id': 99999,
                            'status': 'AC',
                            'score': 100,
                            'timeMs': 10,
                            'memoryKb': 1024,
                        },
                    }),
                )
                return
            if '/api/auth/me' in url:
                route.fulfill(
                    status=200,
                    content_type='application/json',
                    body=json.dumps({
                        'code': 0,
                        'data': {
                            'id': 4,
                            'username': 'test',
                            'role': 'STUDENT',
                            'permissions': ['contest.view', 'problem.view', 'record.submit'],
                        },
                    }),
                )
            elif '/api/contests/23/my-submissions' in url:
                route.fulfill(status=200, content_type='application/json', body='{"code":0,"data":{"items":[]}}')
            elif '/api/contests/23/screen-switch/heartbeat' in url:
                route.fulfill(status=200, content_type='application/json', body='{"code":0,"data":{"serverTime":"2026-12-28T12:00:00Z"}}')
            elif '/api/contests/23/screen-switch/my' in url:
                screen_switch_my_calls += 1
                route.fulfill(status=200, content_type='application/json', body='{"code":0,"data":{"totalCount":1}}')
            elif '/api/contests/23' in url:
                route.fulfill(
                    status=200,
                    content_type='application/json',
                    body=json.dumps({
                        'code': 0,
                        'data': {
                            'id': 23,
                            'title': 'Test Contest',
                            'kind': 'contest',
                            'rule': 'oi',
                            'status': 'running',
                            'participated': True,
                            'arenaEnabled': True,
                            'screenSwitchMonitor': True,
                            'screenSwitchLimit': 3,
                            'problems': [
                                {'problemId': 2, 'pid': 'CCF0221', 'title': 'P1', 'displayOrder': 1, 'score': 100},
                                {'problemId': 3, 'pid': 'CCF0222', 'title': 'P2', 'displayOrder': 2, 'score': 100},
                                {'problemId': 4, 'pid': 'CCF0223', 'title': 'P3', 'displayOrder': 3, 'score': 100},
                            ],
                        },
                    }),
                )
            elif '/api/problems/CCF0221' in url:
                route.fulfill(status=200, content_type='application/json', body='{"code":0,"data":{"id":2,"pid":"CCF0221","title":"P1","type":"default","content":"# P1","timeMs":1000,"memoryKb":262144,"hasData":true}}')
            elif '/api/problems/CCF0222' in url:
                route.fulfill(status=200, content_type='application/json', body='{"code":0,"data":{"id":3,"pid":"CCF0222","title":"P2","type":"default","content":"# P2","timeMs":1000,"memoryKb":262144,"hasData":true}}')
            elif '/api/problems/CCF0223' in url:
                route.fulfill(status=200, content_type='application/json', body='{"code":0,"data":{"id":4,"pid":"CCF0223","title":"P3","type":"default","content":"# P3","timeMs":1000,"memoryKb":262144,"hasData":true}}')
            elif '/attachments' in url:
                route.fulfill(status=200, content_type='application/json', body='{"code":0,"data":[]}')
            elif '/api/code-drafts/' in url:
                route.fulfill(status=200, content_type='application/json', body='{"code":0,"data":null}')
            elif '/api/settings' in url:
                route.fulfill(status=200, content_type='application/json', body='{"code":0,"data":{}}')
            elif '/api/me/ui-prefs' in url:
                route.fulfill(status=200, content_type='application/json', body='{"code":0,"data":{}}')
            elif '/api/my-features' in url:
                route.fulfill(status=200, content_type='application/json', body='{"code":0,"data":[]}')
            else:
                route.fulfill(status=200, content_type='application/json', body='{"code":0,"data":null}')

        page.route('**/api/**', handle_route)
        page.add_init_script("""
            localStorage.setItem('ojtime_token', 'fake-token');
            Object.defineProperty(document, 'fullscreenElement', {
                get: () => document.documentElement,
                configurable: true
            });
            localStorage.setItem('oj-ide-draft:4:23:CCF0223', JSON.stringify({
                code: 'int main(){return 0;}',
                language: 'cpp',
                cppStd: 'c++17',
                cppOptimize: false,
                updatedAt: Date.now()
            }));
        """)

        page.goto(f'{base_url}/contests/23/arena?pid=CCF0221', wait_until='networkidle')
        page.wait_for_timeout(1200)
        assert page.locator('.stmt-pid').text_content() == '#CCF0221', page.locator('.stmt-pid').text_content()
        assert page.locator('.ide-pid').text_content() == '#CCF0221', page.locator('.ide-pid').text_content()

        page.locator('.rail-item').nth(1).click()
        page.wait_for_timeout(1200)
        assert page.locator('.stmt-pid').text_content() == '#CCF0222', page.locator('.stmt-pid').text_content()
        assert page.locator('.ide-pid').text_content() == '#CCF0222', page.locator('.ide-pid').text_content()

        page.locator('.rail-item').nth(2).click()
        page.wait_for_timeout(1200)
        assert page.locator('.stmt-pid').text_content() == '#CCF0223', page.locator('.stmt-pid').text_content()
        assert page.locator('.ide-pid').text_content() == '#CCF0223', page.locator('.ide-pid').text_content()

        page.get_by_role('button', name='提交', exact=True).click()
        page.wait_for_timeout(800)

        assert len(submitted_payloads) == 1, f'Expected 1 submission, got {submitted_payloads}'
        assert submitted_payloads[0]['problemId'] == 4, f'Wrong problemId: {submitted_payloads[0]}'

        detail_link = page.locator('a.ide-detail')
        assert detail_link.count() == 1, 'Expected <a class="ide-detail"> rendered via router-link'
        assert detail_link.get_attribute('href') == '/records/99999', detail_link.get_attribute('href')

        assert screen_switch_my_calls <= 1, f'Expected <=1 screen-switch/my calls, got {screen_switch_my_calls}'
        assert not page_errors, f'Unexpected page errors: {page_errors}'
        assert not unresolved_warnings, f'Unresolved component warnings: {unresolved_warnings}'

        print(f'PASS: submitted={submitted_payloads[0]} detail_href={detail_link.get_attribute("href")} screen_switch_my_calls={screen_switch_my_calls}')
        browser.close()


if __name__ == '__main__':
    sys.exit(main())
