"""Live frontend JWT flow smoke checks; requires the backend and Vite to be running."""
import argparse
from datetime import datetime, timedelta, timezone
import json
import re
from pathlib import Path
from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument('--url', default='http://127.0.0.1:5174')
parser.add_argument('--browser-channel', default='msedge')
args = parser.parse_args()
checks = []
with sync_playwright() as p:
    options = {'headless': True}
    if args.browser_channel != 'chromium': options['channel'] = args.browser_channel
    browser = p.chromium.launch(**options)
    context = browser.new_context(viewport={'width': 1440, 'height': 1000})
    page = context.new_page()
    page.goto(args.url + '/books')
    page.wait_for_url('**/login')
    checks.append('Unauthenticated book route redirects to login')
    page.get_by_label('用户名', exact=True).fill('demo')
    page.get_by_label('密码', exact=True).fill('123456')
    with page.expect_response(lambda r: r.url.endswith('/api/v1/books') and r.request.method == 'GET') as event:
        page.get_by_role('button', name='登 录').click()
    response = event.value
    assert response.status == 200
    assert response.request.header_value('Authorization').startswith('Bearer ')
    page.get_by_text('深入理解计算机系统', exact=True).wait_for()
    assert not context.cookies(), 'Frontend login unexpectedly used session cookies'
    checks.append('Login stores JWT and book listing sends Authorization; no cookies')
    page.goto(args.url + '/books/1')
    page.get_by_role('heading', name='深入理解计算机系统', exact=True).wait_for()
    page.screenshot(path=str(ROOT / 'docs/screenshots/03-frontend.png'), full_page=True)
    checks.append('Book detail renders authenticated backend data')
    token_before = page.evaluate("localStorage.getItem('bookstore.accessToken')")
    page.goto(args.url + '/profile')
    page.get_by_role('button', name='编辑资料').click()
    page.get_by_label('收货地址', exact=True).fill('作业4浏览器验证地址')
    page.get_by_role('button', name=re.compile(r'保\s*存')).click()
    page.get_by_role('button', name='编辑资料').wait_for()
    assert page.evaluate("localStorage.getItem('bookstore.accessToken')") == token_before
    checks.append('Local profile update preserves the JWT')
    page.evaluate("localStorage.setItem('bookstore.accessToken', 'tampered-token')")
    with page.expect_response(lambda r: r.url.endswith('/api/v1/books') and r.status == 401):
        page.goto(args.url + '/books')
    page.wait_for_url('**/login')
    assert page.evaluate("localStorage.getItem('bookstore.accessToken')") is None
    assert page.evaluate("localStorage.getItem('bookstore.currentUser')") is None
    checks.append('Server 401 clears local credentials and redirects to login')
    page.get_by_label('用户名', exact=True).fill('admin')
    page.get_by_label('密码', exact=True).fill('admin123')
    page.get_by_role('button', name='登 录').click()
    page.wait_for_url('**/books')
    page.goto(args.url + '/admin/orders')
    page.get_by_role('heading', name='订单管理', exact=True).wait_for()
    checks.append('Administrator login opens protected admin UI')
    browser.close()
report = {'testedAt': datetime.now(timezone(timedelta(hours=8), 'Asia/Shanghai')).isoformat(), 'url': args.url,
          'allPassed': True, 'checks': checks}
(ROOT / 'docs/frontend-verification.json').write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
print('PASS: ' + str(len(checks)) + ' frontend JWT flow checks.')
