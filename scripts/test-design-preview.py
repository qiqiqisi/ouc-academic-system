"""Real browser checks of the stage-1 preview, not production acceptance."""
import json
from pathlib import Path
from playwright.sync_api import sync_playwright, expect

root = Path(__file__).resolve().parents[1]
out = root / '.local' / 'design-preview'
out.mkdir(parents=True, exist_ok=True)
out.mkdir(parents=True, exist_ok=True)
checks = []
with sync_playwright() as p:
    browser = p.chromium.launch(headless=True)
    try:
        page = browser.new_page(viewport={'width': 1440, 'height': 1000}, reduced_motion='reduce')
        errors = []
        page.on('pageerror', lambda error: errors.append(str(error)))
        page.goto('http://127.0.0.1:18731/design-preview.html')
        page.wait_for_load_state('networkidle')
        expect(page.get_by_role('heading', name='登录', exact=True)).to_be_visible()
        assert page.locator('html').get_attribute('lang') == 'zh-CN'
        checks.append('login DOM and Chinese language')
        page.screenshot(path=str(out / 'login.png'), full_page=True)
        page.keyboard.press('Tab')
        expect(page.get_by_role('link', name='跳转到正文')).to_be_focused()
        page.keyboard.press('Enter')
        expect(page.locator('#main')).to_be_focused()
        checks.append('keyboard skip link and focus')
        page.get_by_role('button', name='演示填写校验').click()
        expect(page.get_by_label('账号（必填）')).to_be_focused()
        expect(page.get_by_role('status')).to_contain_text('请填写账号')
        checks.append('empty form error and first field focus')
        for key, name in [('admin', '管理者工作台'), ('teacher', '教师页面'), ('student', '学生页面')]:
            page.get_by_role('button', name=name, exact=True).click()
            expect(page.locator('#' + key)).to_be_visible()
            expect(page.get_by_role('button', name=name, exact=True)).to_have_attribute('aria-pressed', 'true')
            page.screenshot(path=str(out / (key + '.png')), full_page=True)
            checks.append(key + ' preview switch and screenshot')
        page.get_by_role('button', name='管理者工作台', exact=True).click()
        page.get_by_label('学生姓名').fill('不存在的示例')
        page.get_by_role('button', name='查询示例').click()
        expect(page.locator('#empty')).to_be_visible()
        checks.append('search empty state')
        page.get_by_role('button', name='重置', exact=True).click()
        expect(page.locator('#student-rows tr:visible')).to_have_count(2)
        expect(page.get_by_label('学生姓名')).to_have_value('')
        checks.append('search reset')
        page.get_by_role('button', name='学生页面', exact=True).click()
        assert 'mode=student' in page.url
        page.reload()
        page.wait_for_load_state('networkidle')
        expect(page.locator('#student')).to_be_visible()
        checks.append('URL preserves mode on reload')
        page.get_by_role('button', name='教师页面', exact=True).click()
        page.go_back()
        expect(page.locator('#student')).to_be_visible()
        checks.append('browser history restores preview mode')
        assert page.evaluate("matchMedia('(prefers-reduced-motion: reduce)').matches")
        checks.append('reduced motion preference')
        page.set_viewport_size({'width': 390, 'height': 844})
        for key, name in [('login','登录页'),('admin','管理者工作台'),('teacher','教师页面'),('student','学生页面')]:
            page.get_by_role('button', name=name, exact=True).click()
            assert page.evaluate('document.documentElement.scrollWidth <= innerWidth'), key
            page.screenshot(path=str(out / (key + '-mobile.png')), full_page=True)
            checks.append(key + ' mobile viewport without page overflow')
        assert not errors, errors
        checks.append('no JavaScript page errors')
        report = {'scope':'phase1 design preview only','status':'PASS','count':len(checks),'checks':checks,'browser':browser.version}
        (out / 'browser-results.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
        print(json.dumps(report,ensure_ascii=True))
    finally:
        browser.close()
