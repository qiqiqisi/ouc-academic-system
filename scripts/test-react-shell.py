"""Verify the repaired existing React shell, without claiming business features."""
import json
from pathlib import Path
from playwright.sync_api import sync_playwright, expect

out=Path(__file__).resolve().parents[1]/'docs/screenshots/phase1'
checks=[]
with sync_playwright() as p:
    browser=p.chromium.launch(headless=True)
    try:
        page=browser.new_page(viewport={'width':1280,'height':800})
        errors=[]
        page.on('pageerror',lambda error:errors.append(str(error)))
        page.goto('http://127.0.0.1:18732/')
        page.wait_for_load_state('networkidle')
        expect(page.get_by_role('heading',name='OUC 教务管理系统')).to_be_visible()
        checks.append('real built React app renders')
        assert page.locator('html').get_attribute('lang')=='zh-CN'
        checks.append('Chinese document language')
        expect(page.get_by_text('数据库系统课程演示项目，非学校官方服务。',exact=True)).to_be_visible()
        checks.append('non official and incomplete status visible')
        old_theme=page.locator('html').get_attribute('class')
        page.keyboard.press('d')
        assert page.locator('html').get_attribute('class')==old_theme
        checks.append('undisclosed single key shortcut disabled')
        page.set_viewport_size({'width':390,'height':844})
        assert page.evaluate('document.documentElement.scrollWidth <= innerWidth')
        checks.append('mobile shell has no page overflow')
        page.screenshot(path=str(out/'react-shell.png'),full_page=True)
        blocked=browser.new_page()
        blocked.on('pageerror',lambda error:errors.append(str(error)))
        blocked.add_init_script("Object.defineProperty(window,'localStorage',{get(){throw new DOMException('blocked','SecurityError')}})")
        blocked.goto('http://127.0.0.1:18732/')
        blocked.wait_for_load_state('networkidle')
        expect(blocked.get_by_role('heading',name='OUC 教务管理系统')).to_be_visible()
        checks.append('React remains usable when storage is blocked')
        assert not errors,errors
        checks.append('no JavaScript page errors')
        result={'scope':'existing React engineering shell only','status':'PASS','count':len(checks),'checks':checks,'browser':browser.version}
        (out/'react-shell-results.json').write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf-8')
        print(json.dumps(result,ensure_ascii=True))
    finally:
        browser.close()
