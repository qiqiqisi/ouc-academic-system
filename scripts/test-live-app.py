"""Browser and HTTP checks against the live isolated MySQL-backed system."""

import base64
from datetime import datetime, timedelta, timezone
import hashlib
import hmac
import json
import os
from pathlib import Path
import re
import secrets
import struct
import time

from playwright.sync_api import expect, sync_playwright

BASE = os.environ["OUC_TEST_BASE"]
API_BASE = os.environ["OUC_TEST_API_BASE"]
EVIDENCE = Path(os.environ["OUC_TEST_EVIDENCE"])
ADMIN = os.environ["OUC_BOOTSTRAP_USERNAME"]
INITIAL = os.environ["OUC_BOOTSTRAP_PASSWORD"]
CHECKS = []


def check(label):
    CHECKS.append(label)
    print("PASS " + label, flush=True)


def password():
    return secrets.token_urlsafe(29)


def api(context, method, path, payload=None, status=200, code=None, with_token=True):
    headers = {}
    if method != "GET" and with_token:
        token_response = context.request.get(BASE + "/api/auth/csrf")
        assert token_response.ok, f"CSRF endpoint returned {token_response.status}"
        token = token_response.json()
        headers[token["headerName"]] = token["token"]
    options = {"headers": headers, "fail_on_status_code": False}
    if payload is not None:
        options["data"] = payload
    response = context.request.fetch(BASE + "/api" + path, method=method, **options)
    assert response.status == status, f"{method} {path}: {response.status}, expected {status}"
    if code:
        actual = response.json().get("code")
        assert actual == code, f"{method} {path}: {actual}, expected {code}"
    return response.json() if response.status != 204 else None


def link(page, name):
    page.get_by_role("navigation").get_by_role("link", name=name, exact=True).click()


def heading(page, name):
    expect(page.get_by_role("heading", name=name, exact=True)).to_be_visible()


def screenshot(page, name, hide_student_account=False, full_page=False):
    masks = [page.locator(".identity > a")]
    if hide_student_account:
        masks.append(page.locator("tbody tr td:nth-child(5)"))
    page.screenshot(path=str(EVIDENCE / name), mask=masks, mask_color="#e7f2f8", full_page=full_page)


def code_at(secret, step=None):
    secret = base64.b32decode(secret)
    step = int(time.time()) // 30 if step is None else step
    digest = hmac.new(secret, struct.pack(">Q", step), hashlib.sha1).digest()
    offset = digest[-1] & 15
    return f"{(struct.unpack('>I', digest[offset:offset + 4])[0] & 0x7fffffff) % 1000000:06d}"


def ui_login(page, username, temporary):
    page.goto(BASE)
    page.wait_for_load_state("networkidle")
    page.get_by_label("账号", exact=True).fill(username)
    page.get_by_label("密码", exact=True).fill(temporary)
    page.get_by_role("button", name="登录", exact=True).click()


def ui_change(page, old, new):
    heading(page, "首次修改密码")
    page.get_by_label("当前密码", exact=True).fill(old)
    page.get_by_label("新密码", exact=True).fill(new)
    page.get_by_label("确认新密码", exact=True).fill(new)
    page.get_by_role("button", name="保存新密码", exact=True).click()


def administrative_flow(browser):
    admin = browser.new_context(viewport={"width": 1366, "height": 850})
    page = admin.new_page()
    errors = []
    page.on("pageerror", lambda error: errors.append(str(error)))
    page.goto(BASE)
    page.wait_for_load_state("networkidle")
    heading(page, "登录")
    expect(page.get_by_role("button", name="登录", exact=True)).to_be_enabled()
    screenshot(page, "login.png")
    for origin, status in [(BASE, 200), ("https://example.invalid", 403)]:
        result = admin.request.fetch(API_BASE + "/api/auth/login", method="OPTIONS", headers={
            "Origin": origin, "Access-Control-Request-Method": "POST",
            "Access-Control-Request-Headers": "Content-Type, X-CSRF-TOKEN",
        })
        assert result.status == status
        if status == 200:
            assert result.headers["access-control-allow-origin"] == BASE
    api(admin, "GET", "/admin/dashboard", status=401)
    api(admin, "POST", "/auth/login", {"username": ADMIN, "password": password()}, status=403,
        code="CSRF_INVALID", with_token=False)
    api(admin, "POST", "/auth/login", {"username": ADMIN, "password": password()}, status=401, code="AUTH_INVALID")
    check("CORS allowlist, anonymous read, missing CSRF and incorrect password")

    admin_password = password()
    ui_login(page, ADMIN, INITIAL)
    heading(page, "首次修改密码")
    api(admin, "GET", "/admin/dashboard", status=403)
    ui_change(page, INITIAL, admin_password)
    heading(page, "绑定验证器")
    api(admin, "GET", "/admin/dashboard", status=403)
    page.get_by_role("button", name="生成绑定二维码").click()
    expect(page.get_by_role("img", name="用于绑定动态验证码的二维码")).to_be_visible()
    page.get_by_text("查看手动设置密钥", exact=True).click()
    secret = page.locator(".enrollment code").inner_text()
    step = int(time.time()) // 30
    first_code = code_at(secret, step)
    wrong = next(f"{value:06d}" for value in range(4)
                 if f"{value:06d}" not in [code_at(secret, step + delta) for delta in (-1, 0, 1)])
    api(admin, "POST", "/auth/totp/verify-enrollment", {"code": wrong}, status=400)
    page.get_by_label("动态验证码").fill(first_code)
    page.get_by_role("button", name="确认绑定").click()
    heading(page, "数据总览")
    expect(page.get_by_text("成绩录入进度")).to_be_visible()
    expect(page.get_by_role("link", name="去建班级")).to_be_visible()
    check("Browser administrator sign in, initial password change, QR setup and invalid MFA rejection")

    verifier = browser.new_context()
    identity = api(verifier, "POST", "/auth/login", {"username": ADMIN, "password": admin_password})
    assert identity["state"] == "MFA_REQUIRED"
    api(verifier, "GET", "/admin/dashboard", status=403)
    api(verifier, "POST", "/auth/mfa/verify", {"code": first_code}, status=400)
    time.sleep(max(0, (step + 1) * 30 - time.time() + .3))
    api(verifier, "POST", "/auth/mfa/verify", {"code": code_at(secret)})
    verifier.close()
    admin_id = api(admin, "GET", "/auth/me")["accountId"]
    api(admin, "PATCH", "/admin/accounts/" + admin_id + "/status", {"status": "DISABLED"}, status=409, code="LAST_ADMIN")
    api(admin, "POST", "/auth/role", {"role": "TEACHER"}, status=403)
    check("Subsequent administrator MFA, code replay and last-administrator protection")

    link(page, "学院管理")
    heading(page, "学院管理")
    page.get_by_role("button", name="新增学院").click()
    dialog = page.get_by_role("dialog")
    dialog.get_by_label("学院名称").fill("演示海洋学院")
    dialog.get_by_role("button", name="保存", exact=True).click()
    expect(page.get_by_role("cell", name="演示海洋学院")).to_be_visible()
    department = api(admin, "GET", "/admin/departments?search=演示海洋学院")["items"][0]["departmentId"]
    other_department = api(admin, "GET", "/admin/departments?search=生物学院")["items"][0]["departmentId"]

    link(page, "班级管理")
    page.get_by_role("button", name="新增班级").click()
    dialog.get_by_label("班级名称").fill("演示数据班")
    dialog.get_by_role("button", name="学院 - 选择").click()
    dialog.get_by_role("button", name="演示海洋学院", exact=True).click()
    dialog.get_by_label("入学年份").fill("2026")
    dialog.get_by_role("button", name="保存", exact=True).click()
    expect(page.get_by_role("cell", name="演示数据班")).to_be_visible()
    screenshot(page, "admin-class.png")
    class_id = api(admin, "GET", "/admin/classes")["items"][0]["classId"]
    other = api(admin, "POST", "/admin/classes", {"className": "演示隔离班", "enrollmentYear": 2026,
        "departmentId": other_department}, status=201)["classId"]
    api(admin, "DELETE", "/admin/departments/" + department, status=409, code="RESOURCE_REFERENCED")
    check("Browser department creation, class assignment and restricted department deletion")

    now = datetime.now(timezone.utc).replace(second=0, microsecond=0)
    day = now.date()
    prior = api(admin, "POST", "/admin/terms", {"name": "演示往期", "startsOn": str(day - timedelta(days=220)),
        "endsOn": str(day - timedelta(days=60))}, status=201)["termId"]
    link(page, "学期管理")
    page.get_by_role("button", name="新增学期").click()
    dialog.get_by_label("学期名称").fill("演示本学期")
    dialog.get_by_label("开始日期").fill(str(day - timedelta(days=30)))
    dialog.get_by_label("结束日期").fill(str(day + timedelta(days=110)))
    dialog.get_by_role("button", name="保存", exact=True).click()
    expect(page.get_by_role("cell", name="演示本学期")).to_be_visible()
    term = api(admin, "GET", "/campus/terms?search=演示本学期")["items"][0]["termId"]
    api(admin, "POST", "/admin/terms", {"name": "重叠", "startsOn": str(day), "endsOn": str(day)}, status=409, code="TERM_OVERLAP")

    course_a = {"cno": "900000001", "cname": "演示数据库", "cpno": None, "ccredit": 3}
    course_b = {"cno": "900000002", "cname": "演示数据建模", "cpno": course_a["cno"], "ccredit": 2}
    course_c = {"cno": "900000003", "cname": "演示生物信息", "cpno": None, "ccredit": 2}
    course_a["departmentIds"] = [department, other_department]
    course_b["departmentIds"] = [department]
    course_c["departmentIds"] = [other_department]
    for course in (course_a, course_b, course_c):
        api(admin, "POST", "/admin/courses", course, status=201)
    course_detail = api(admin, "GET", "/admin/courses/" + course_a["cno"])
    assert {item["id"] for item in course_detail["departmentChoices"]} == {department, other_department}
    assert "生物学院" in course_detail["departmentNames"]
    link(page, "课程目录")
    page.get_by_role("row").filter(has=page.get_by_role("cell", name=course_a["cno"], exact=True)).get_by_role("button", name="编辑").click()
    expect(dialog.get_by_role("button", name="移除演示海洋学院")).to_be_visible()
    expect(dialog.get_by_role("button", name="移除生物学院")).to_be_visible()
    dialog.get_by_role("button", name="保存", exact=True).click()
    expect(page.get_by_text("修改已保存。")).to_be_visible()
    api(admin, "PUT", "/admin/courses/" + course_a["cno"], {**course_a, "cpno": course_b["cno"]},
        status=409, code="PREREQUISITE_CYCLE")

    username, initial = "student_" + secrets.token_hex(5), password()
    link(page, "学生管理")
    page.get_by_role("button", name="新增学生").click()
    dialog.get_by_label("学号", exact=True).fill("900000011")
    dialog.get_by_label("姓名", exact=True).fill("示例学生甲")
    dialog.get_by_label("年龄", exact=True).fill("20")
    dialog.get_by_role("button", name="所属班级 - 选择").click()
    dialog.get_by_role("button", name="演示数据班 · 演示海洋学院").click()
    dialog.get_by_label("账号", exact=True).fill(username)
    dialog.get_by_label(re.compile("^临时密码")).fill(initial)
    dialog.get_by_role("button", name="保存", exact=True).click()
    expect(page.get_by_role("cell", name="示例学生甲")).to_be_visible()
    student = api(admin, "GET", "/admin/students/900000011")
    assert student["classId"] == class_id and student["sdept"] == "演示海洋学院"
    discarded = "rollback_" + secrets.token_hex(6)
    api(admin, "POST", "/admin/students", {**student, "sno": "900000099", "classId": "99999999",
        "account": {"username": discarded, "temporaryPassword": password()}}, status=409)
    assert api(admin, "GET", "/admin/accounts?search=" + discarded)["total"] == 0
    other_user, other_password = "student_" + secrets.token_hex(5), password()
    api(admin, "POST", "/admin/students", {**student, "sno": "900000012", "sname": "示例学生乙", "classId": other,
        "account": {"username": other_user, "temporaryPassword": other_password}}, status=201)
    screenshot(page, "admin-students.png", hide_student_account=True)
    check("Browser student creation derives department from class, and failed binding rolls back account")

    teacher_user, teacher_password = "teacher_" + secrets.token_hex(5), password()
    teacher = api(admin, "POST", "/admin/teachers", {"tname": "示例教师", "departmentId": department,
        "account": {"username": teacher_user, "temporaryPassword": teacher_password}}, status=201)
    foreign_teacher = api(admin, "POST", "/admin/teachers", {"tname": "示例教师乙", "departmentId": other_department,
        "account": {"username": "teacher_" + secrets.token_hex(5), "temporaryPassword": password()}}, status=201)["teacherId"]
    link(page, "教师管理")
    page.get_by_role("row").filter(has=page.get_by_role("cell", name="示例教师", exact=True)).get_by_role("link", name="开课与授课安排").click()
    heading(page, "示例教师的学期开课")
    page.get_by_role("button", name="新开教学班").click()
    dialog.get_by_label("学期", exact=True).select_option(term)
    dialog.get_by_role("button", name="课程 - 选择").click()
    dialog.get_by_role("button", name="演示数据库 · 900000001").click()
    dialog.get_by_label("地点").fill("演示楼 201")
    dialog.get_by_role("button", name="保存开课安排").click()
    expect(page.get_by_text("开课安排已保存。")).to_be_visible()
    first = api(admin, "GET", "/admin/offerings?termId=" + term)["items"][0]["offeringId"]

    def offering(course, term_id, instructor, start, end, room, section="01", expected=201, code=None):
        return api(admin, "POST", "/admin/offerings", {"termId": term_id, "cno": course["cno"], "section": section,
            "teacherIds": [instructor], "slots": [{"weekday": 1, "startMinute": start, "endMinute": end, "location": room}]},
            status=expected, code=code)

    past = offering(course_a, prior, foreign_teacher, 480, 580, "演示楼 201")["offeringId"]
    second = offering(course_b, term, teacher["teacherId"], 580, 680, "演示楼 201")["offeringId"]
    conflict = offering(course_c, term, foreign_teacher, 500, 570, "演示楼 202")["offeringId"]
    offering(course_c, term, teacher["teacherId"], 500, 570, "演示楼 203", "02", 409, "SCHEDULE_CONFLICT")
    offering(course_a, term, foreign_teacher, 500, 570, "演示楼 201", "02", 409, "SCHEDULE_CONFLICT")
    screenshot(page, "admin-teaching.png")
    check("Browser opens term section from teacher page; teacher and room collisions rejected; touching intervals allowed")

    student_context = browser.new_context(viewport={"width": 390, "height": 844}, is_mobile=True, has_touch=True)
    student_page = student_context.new_page()
    student_page.on("pageerror", lambda error: errors.append(str(error)))
    ui_login(student_page, username, initial)
    ui_change(student_page, initial, password())
    heading(student_page, "我的课程与成绩")
    link(student_page, "申请选课")
    expect(student_page.get_by_text("选课已关闭")).to_be_visible()
    requests = "/student/enrollment-requests"
    request = lambda context, offering_id, **kwargs: api(context, "POST", requests, {"offeringId": offering_id}, **kwargs)
    request(student_context, first, status=409, code="ENROLLMENT_CLOSED")
    window = "/admin/enrollment-window/" + term
    future = {"opensAt": (now + timedelta(minutes=5)).isoformat(), "closesAt": (now + timedelta(minutes=10)).isoformat()}
    api(admin, "PUT", window, future)
    student_page.reload()
    expect(student_page.get_by_text("选课尚未开始")).to_be_visible()
    api(admin, "PUT", window, {**future, "closesAt": future["opensAt"]}, status=400)
    expired = {"opensAt": (now - timedelta(minutes=20)).isoformat(), "closesAt": (now - timedelta(minutes=10)).isoformat()}
    api(admin, "PUT", window, expired)
    request(student_context, first, status=409, code="ENROLLMENT_CLOSED")
    link(page, "选课审核")
    start, finish = now - timedelta(minutes=5), now + timedelta(minutes=20)
    open_window = {"opensAt": start.isoformat(), "closesAt": finish.isoformat()}
    for label, value in (("开始时间（北京时间）", start), ("结束时间（北京时间）", finish)):
        page.get_by_label(label).fill(value.astimezone(timezone(timedelta(hours=8))).strftime("%Y-%m-%dT%H:%M"))
    page.get_by_role("button", name="保存选课时段").click()
    expect(page.get_by_text("选课开放中")).to_be_visible()
    student_page.reload()
    expect(student_page.get_by_text("选课开放中")).to_be_visible()
    expect(student_page.get_by_role("row").filter(has_text=course_b["cname"]).get_by_text("尚未选过先修课")).to_be_visible()
    request(student_context, second, status=409, code="PREREQUISITE_REQUIRED")
    request(student_context, past, status=409, code="ENROLLMENT_CLOSED")
    assert student_page.evaluate("document.documentElement.scrollWidth === innerWidth")
    screenshot(student_page, "student-enrollment.png")
    base_row = student_page.get_by_role("row").filter(has_text=course_a["cname"])
    base_row.get_by_role("button", name="申请选课").click()
    student_page.get_by_role("button", name="确认申请").click()
    expect(base_row.get_by_text("处理中")).to_be_visible()
    request(student_context, first, status=409, code="REQUEST_PENDING")
    request(student_context, conflict, status=409, code="TIMETABLE_CONFLICT")

    other_student = browser.new_context()
    api(other_student, "POST", "/auth/login", {"username": other_user, "password": other_password})
    api(other_student, "POST", "/auth/password/change", {"currentPassword": other_password, "newPassword": password()}, status=204)
    other_request = request(other_student, conflict, status=201)
    first_request = api(student_context, "GET", requests)["items"][0]
    api(other_student, "PATCH", requests + "/" + first_request["requestId"] + "/withdraw", status=403)
    student_page.get_by_role("link", name="我的选课申请").click()
    student_page.get_by_role("button", name="撤回申请").click()
    student_page.get_by_role("button", name="确认撤回").click()
    expect(student_page.get_by_role("cell", name="已撤回")).to_be_visible()
    replacement = request(student_context, conflict, status=201)
    api(student_context, "PATCH", requests + "/" + replacement["requestId"] + "/withdraw")
    first_request = request(student_context, first, status=201)
    check("Selection period, prerequisite, pending conflict, scoped withdrawal and release")

    page.get_by_role("button", name="立即关闭选课").click()
    page.get_by_role("button", name="确认关闭选课").click()
    expect(page.get_by_text("选课已关闭", exact=True)).to_be_visible()
    request(student_context, conflict, status=409, code="ENROLLMENT_CLOSED")

    teacher_context = browser.new_context(viewport={"width": 1280, "height": 780})
    teacher_page = teacher_context.new_page()
    teacher_page.on("pageerror", lambda error: errors.append(str(error)))
    ui_login(teacher_page, teacher_user, teacher_password)
    new_teacher_password = password()
    ui_change(teacher_page, teacher_password, new_teacher_password)
    heading(teacher_page, "我的授课课程")
    first_course = teacher_page.get_by_role("row").filter(has_text=course_a["cname"])
    expect(first_course).to_be_visible()
    expect(teacher_page.get_by_role("cell", name="演示往期")).to_have_count(0)
    screenshot(teacher_page, "teacher-courses.png")
    link(teacher_page, "我的课表")
    expect(teacher_page.get_by_role("region", name="每周课表")).to_be_visible()
    expect(teacher_page.locator(".calendar-week").get_by_text(course_a["cname"], exact=True)).to_be_visible()
    screenshot(teacher_page, "teacher-timetable.png")
    link(teacher_page, "我的授课课程")
    teacher_root = "/teacher/courses/"
    teacher_grades = teacher_root + first + "/enrollments"
    api(teacher_context, "GET", teacher_root + past + "/enrollments", status=403)
    api(teacher_context, "PATCH", teacher_root + conflict + "/enrollments/900000012", {"grade": 100, "expectedGrade": None}, status=403)
    api(teacher_context, "PATCH", "/teacher/enrollment-requests/" + other_request["requestId"], {"status": "APPROVED"}, status=403)
    first_course.get_by_role("link", name="审核选课").click()
    heading(teacher_page, "审核选课申请")
    expect(teacher_page.get_by_role("cell", name="处理中", exact=True)).to_be_visible()
    screenshot(teacher_page, "teacher-enrollment-review.png")
    teacher_page.get_by_role("button", name="同意", exact=True).click()
    teacher_page.get_by_role("button", name="确认同意").click()
    expect(teacher_page.get_by_role("cell", name="已同意")).to_be_visible()
    api(student_context, "PATCH", requests + "/" + first_request["requestId"] + "/withdraw", status=409, code="REQUEST_DECIDED")
    api(admin, "PATCH", "/admin/enrollment-requests/" + other_request["requestId"], {"status": "APPROVED"})
    api(admin, "PUT", window, open_window)
    request(student_context, conflict, status=409, code="TIMETABLE_CONFLICT")
    next_request = request(student_context, second, status=201)
    review_endpoint = "/teacher/enrollment-requests/" + next_request["requestId"]
    api(admin, "PUT", "/admin/courses/" + course_b["cno"], {**course_b, "cpno": course_c["cno"]})
    api(teacher_context, "PATCH", review_endpoint, {"status": "APPROVED"}, status=409, code="PREREQUISITE_REQUIRED")
    api(admin, "PUT", "/admin/courses/" + course_b["cno"], course_b)
    link(teacher_page, "我的授课课程")
    teacher_page.get_by_role("row").filter(has_text=course_b["cname"]).get_by_role("link", name="审核选课").click()
    teacher_page.get_by_role("button", name="拒绝", exact=True).click()
    teacher_page.get_by_role("button", name="确认拒绝").click()
    expect(teacher_page.get_by_role("cell", name="已拒绝")).to_be_visible()
    assert all(row["offeringId"] != second for row in api(student_context, "GET", "/student/me/courses")["items"])
    next_request = request(student_context, second, status=201)
    api(teacher_context, "PATCH", "/teacher/enrollment-requests/" + next_request["requestId"], {"status": "APPROVED"})
    check("Teacher approves and rejects in browser; section scope, rollback and post-close review verified")

    link(teacher_page, "我的授课课程")
    first_course.get_by_role("link", name="录入成绩").click()
    row = teacher_page.get_by_role("row").filter(has_text="示例学生甲")
    expect(row.get_by_text("未录入")).to_be_visible()
    row.get_by_role("button", name="录入成绩").click()
    grade_dialog = teacher_page.get_by_role("dialog")
    grade_dialog.get_by_label("成绩", exact=True).fill("0")
    grade_dialog.get_by_role("button", name="保存", exact=True).click()
    expect(row.get_by_role("cell", name="0", exact=True)).to_be_visible()
    grade_endpoint = "/admin/enrollments/900000011/" + first
    api(admin, "PATCH", grade_endpoint, {"grade": 2, "expectedGrade": None}, status=409, code="STALE_VALUE")
    api(teacher_context, "PATCH", teacher_grades + "/900000011", {"grade": None, "expectedGrade": 0})
    api(teacher_context, "PATCH", teacher_grades + "/900000011", {"grade": 100.001, "expectedGrade": None}, status=400)
    api(teacher_context, "PATCH", teacher_grades + "/900000011", {"grade": 88.5, "expectedGrade": None})
    api(teacher_context, "PATCH", teacher_root + second + "/enrollments/900000011", {"grade": 0, "expectedGrade": None})
    teacher_page.reload()
    expect(row.get_by_role("cell", name="88.5", exact=True)).to_be_visible()
    screenshot(teacher_page, "teacher-grades.png")
    summary = api(student_context, "GET", "/student/me/grade-summary?termId=" + term)
    assert summary == {"weightedAverage": 53.1, "gradedCredits": 5.0, "gradedCourses": 2, "classRank": 1, "classParticipants": 1}
    assert api(student_context, "GET", "/student/me/grade-summary?termId=" + prior)["weightedAverage"] is None
    peer = browser.new_context()
    peer_user, peer_initial = "student_" + secrets.token_hex(5), password()
    api(admin, "POST", "/admin/students", {**student, "sno": "900000013", "sname": "同班演示学生",
        "account": {"username": peer_user, "temporaryPassword": peer_initial}}, status=201)
    api(peer, "POST", "/auth/login", {"username": peer_user, "password": peer_initial})
    api(peer, "POST", "/auth/password/change", {"currentPassword": peer_initial, "newPassword": password()}, status=204)
    peer_summary = api(peer, "GET", "/student/me/grade-summary?termId=" + term)
    assert peer_summary["classRank"] is None and peer_summary["classParticipants"] == 1
    peer_request = request(peer, conflict, status=201)
    api(admin, "PATCH", "/admin/enrollment-requests/" + peer_request["requestId"], {"status": "APPROVED"})
    api(admin, "PATCH", "/admin/enrollments/900000013/" + conflict, {"grade": 53.1, "expectedGrade": None})
    assert api(student_context, "GET", "/student/me/grade-summary?termId=" + term)["classRank"] == 1
    assert api(peer, "GET", "/student/me/grade-summary?termId=" + term)["classRank"] == 1
    api(admin, "PATCH", "/admin/enrollments/900000013/" + conflict, {"grade": 95, "expectedGrade": 53.1})
    summary = api(student_context, "GET", "/student/me/grade-summary?termId=" + term)
    assert summary["classRank"] == 2 and summary["classParticipants"] == 2
    other_grade = "/admin/enrollments/900000012/" + conflict
    api(admin, "PATCH", other_grade, {"grade": 100, "expectedGrade": None})
    assert api(student_context, "GET", "/student/me/grade-summary?termId=" + term) == summary
    peer.close()
    link(student_page, "我的课程与成绩")
    expect(student_page.get_by_text("53.10", exact=True)).to_be_visible()
    expect(student_page.get_by_text("班内第 2 名 / 2 人参评", exact=True)).to_be_visible()
    screenshot(student_page, "student-class-rank.png", full_page=True)
    link(student_page, "我的课表")
    expect(student_page.locator(".weekly-schedule").get_by_text("演示楼 201", exact=True)).to_have_count(2)
    student_page.get_by_label("学期").select_option(prior)
    expect(student_page.get_by_text("该学期暂无上课安排。")).to_be_visible()
    student_page.get_by_label("学期").select_option(term)
    expect(student_page.locator(".weekly-schedule").get_by_text(course_a["cname"], exact=True)).to_be_visible()
    assert student_page.evaluate("document.documentElement.scrollWidth === innerWidth")
    screenshot(student_page, "student-timetable.png", full_page=True)
    assert api(student_context, "GET", "/student/me/class")["departmentName"] == "演示海洋学院"
    check("Grade input, zero and NULL semantics, private class rank and ties, desktop and mobile calendars")

    link(page, "评奖评优")
    page.get_by_role("button", name="新建申报项目").click()
    dialog.get_by_label("学期", exact=True).select_option(term)
    dialog.get_by_label("项目名称").fill("演示综合奖学金")
    dialog.get_by_label("申报说明").fill("请填写实践记录。")
    for label, value in (("开始（北京时间）", start), ("截止（北京时间）", finish)):
        dialog.get_by_label(label).fill(value.astimezone(timezone(timedelta(hours=8))).strftime("%Y-%m-%dT%H:%M"))
    dialog.get_by_role("button", name="保存申报项目").click()
    expect(page.get_by_text("申报项目已保存。")).to_be_visible()
    round_id = api(admin, "GET", "/campus/award-rounds")["items"][0]["roundId"]
    closed_id = api(admin, "POST", "/admin/award-rounds", {**future, "termId": term, "category": "AID",
        "title": "演示助学金", "description": "演示说明", "closed": False}, status=201)["roundId"]
    api(student_context, "POST", "/student/award-applications", {"roundId": closed_id, "statement": "演示"}, status=409, code="AWARD_CLOSED")
    api(student_context, "POST", "/student/award-applications", {"roundId": round_id, "statement": "演示"}, status=409, code="AWARD_PROFILE_REQUIRED")

    link(student_page, "我的资料")
    student_page.get_by_role("button", name="申请修改资料").click()
    profile = student_page.get_by_role("dialog")
    profile.get_by_label("姓名").fill("示例学生甲（修订）")
    profile.get_by_label("年龄").fill("21")
    profile.get_by_label("籍贯").fill("山东青岛（演示）")
    profile.get_by_label("获奖经历").fill("演示课程设计优秀小组")
    profile.get_by_label("照片（选填）").select_option("REPLACE")
    # Chromium creates a valid, synthetic raster fixture without using any person's photo.
    generated_photo = base64.b64decode(student_page.evaluate("() => document.createElement('canvas').toDataURL().split(',')[1]"))
    profile.locator('input[type=file]').set_input_files({"name": "synthetic.png", "mimeType": "image/png", "buffer": generated_photo})
    profile.get_by_role("button", name="提交审核").click()
    expect(student_page.get_by_text("资料修改正在审核", exact=False)).to_be_visible()
    assert api(student_context, "GET", "/student/me")["hometown"] is None
    assert api(student_context, "GET", "/student/me")["sage"] == 20
    api(student_context, "POST", "/student/award-applications", {"roundId": round_id, "statement": "演示"}, status=409, code="AWARD_PROFILE_REQUIRED")
    api(other_student, "GET", "/campus/profile-photo", status=404)
    assert api(other_student, "GET", "/campus/profile-requests")["total"] == 0
    link(page, "资料审核")
    page.get_by_role("button", name="审核", exact=True).click()
    expect(dialog.get_by_role("img", name="申请上传的资料照片")).to_be_visible()
    page.wait_for_function("() => [...document.querySelectorAll('dialog img')].some(image => image.complete && image.naturalWidth > 0)")
    dialog.get_by_label("审核结果").select_option("APPROVED")
    dialog.get_by_role("button", name="提交审核结果").click()
    expect(page.get_by_role("cell", name="已通过")).to_be_visible()
    student_page.reload()
    expect(student_page.get_by_role("heading", name="示例学生甲（修订）")).to_be_visible()
    assert api(student_context, "GET", "/student/me")["sage"] == 21
    assert student_context.request.get(BASE + "/api/campus/profile-photo").headers["content-type"] == "image/jpeg"
    screenshot(student_page, "student-profile.png", full_page=True)
    check("Photo upload, profile review and privacy; scholarship requires approved optional fields")

    api(teacher_context, "POST", "/campus/profile-requests", {"name": "示例教师", "hometown": "演示籍贯",
        "honors": "", "photoAction": "KEEP"}, status=201)
    latest = api(admin, "GET", "/admin/profile-requests")["items"][0]
    api(admin, "PATCH", "/admin/profile-requests/" + latest["requestId"], {"status": "REJECTED", "note": "请补充说明"})
    assert api(teacher_context, "GET", "/teacher/me")["hometown"] is None
    link(student_page, "评奖评优")
    student_page.get_by_role("row").filter(has_text="演示综合奖学金").get_by_role("button", name="申报", exact=True).click()
    student_page.get_by_label("申请说明").fill("参加演示实践活动")
    student_page.get_by_role("button", name="提交申报").click()
    expect(student_page.get_by_text("已提交申报", exact=False)).to_be_visible()
    api(student_context, "POST", "/student/award-applications", {"roundId": round_id, "statement": "重复"}, status=409)
    link(page, "评奖评优")
    page.get_by_role("link", name="审核申请").click()
    page.get_by_role("button", name="审核", exact=True).click()
    expect(dialog.get_by_text("演示课程设计优秀小组", exact=True)).to_be_visible()
    dialog.get_by_label("审核结果").select_option("APPROVED")
    dialog.get_by_role("button", name="提交审核结果").click()
    student_page.get_by_role("link", name="我的评奖申请").click()
    expect(student_page.get_by_role("cell", name="已通过")).to_be_visible()
    assert api(other_student, "GET", "/student/award-applications")["total"] == 0

    link(page, "通告栏")
    page.get_by_role("button", name="新建通告").click()
    dialog.get_by_label("类别").select_option("SPORTS")
    dialog.get_by_label("标题").fill("演示校运会报名")
    dialog.get_by_label("正文").fill("请各班在周五前汇总报名。")
    dialog.get_by_role("button", name="保存通告").click()
    expect(page.get_by_text("通告已保存。")).to_be_visible()
    hidden = api(admin, "POST", "/admin/notices", {"category": "PUBLIC", "title": "暂存公示", "body": "演示暂存", "visible": False}, status=201)
    api(student_context, "GET", "/campus/notices/" + hidden["noticeId"], status=404)
    link(student_page, "通告栏")
    student_page.get_by_role("button", name="演示校运会报名").click()
    expect(student_page.get_by_text("请各班在周五前汇总报名。")).to_be_visible()
    screenshot(student_page, "student-notice.png")
    check("Timed awards, applicant isolation and outcome, plus published versus hidden notices")
    other_student.close()
    student_page.get_by_role("dialog").get_by_role("button", name="关闭").click()
    student_page.get_by_role("button", name="退出", exact=True).click()
    heading(student_page, "登录")
    api(student_context, "GET", "/student/me", status=401)

    endpoint = grade_endpoint

    teacher_id = teacher["accountId"]
    api(admin, "PUT", "/admin/accounts/" + teacher_id + "/roles", {"roles": ["ADMIN", "TEACHER"]})
    api(teacher_context, "GET", "/teacher/me", status=401)
    promoted = api(teacher_context, "POST", "/auth/login", {"username": teacher_user, "password": new_teacher_password})
    assert promoted["state"] == "PASSWORD_CHANGE_REQUIRED"
    api(teacher_context, "POST", "/auth/password/change",
        {"currentPassword": new_teacher_password, "newPassword": password()}, status=204)
    assert api(teacher_context, "GET", "/auth/me")["state"] == "TOTP_ENROLLMENT_REQUIRED"
    api(teacher_context, "GET", "/teacher/me", status=403)
    enrollment = api(teacher_context, "POST", "/auth/totp/enroll")
    api(teacher_context, "POST", "/auth/totp/verify-enrollment", {"code": code_at(enrollment["secret"])})
    teacher_page.goto(BASE)
    teacher_page.wait_for_load_state("networkidle")
    heading(teacher_page, "数据总览")
    teacher_page.get_by_label("切换角色").select_option("TEACHER")
    heading(teacher_page, "我的授课课程")
    api(teacher_context, "GET", "/admin/dashboard", status=403)
    api(teacher_context, "GET", "/teacher/me")
    check("Multi-role elevation revokes prior session, requires MFA and enforces active role after switch")

    blank_user = "transfer_" + secrets.token_hex(5)
    blank = api(admin, "POST", "/admin/accounts", {"username": blank_user, "temporaryPassword": password(), "roles": []}, status=201)
    api(admin, "PUT", "/admin/accounts/" + blank["accountId"] + "/profile", {
        "kind": "STUDENT", "profileId": "900000011"})
    assert api(admin, "GET", "/admin/students/900000011")["accountId"] == blank["accountId"]
    assert api(admin, "GET", endpoint)["grade"] == 88.5
    assert not api(admin, "GET", "/admin/accounts/" + student["accountId"])["roles"]
    api(admin, "PUT", "/admin/accounts/" + blank["accountId"] + "/profile", {
        "kind": "NONE", "replacementAccountId": student["accountId"]})
    api(admin, "POST", "/admin/accounts/" + student["accountId"] + "/reset-password",
        {"temporaryPassword": password()}, status=204)
    api(admin, "DELETE", "/admin/students/900000011", status=409, code="RESOURCE_REFERENCED")
    api(admin, "GET", "/admin/students?sort=unknown", status=400)
    assert api(admin, "GET", "/admin/students?search=%25")["total"] == 0
    assert api(admin, "GET", "/admin/audit-logs?outcome=FAILURE")["total"] > 0
    link(page, "安全审计")
    heading(page, "安全审计")
    expect(page.get_by_role("table")).to_be_visible()
    assert not errors, "Unexpected browser JavaScript errors"
    check("Account profile transfer preserves grade, password reset, delete guard, sort whitelist and failure audit")

    verify_lists_and_status(browser, admin, page, department)
    link(page, "数据总览")
    expect(page.get_by_text("成绩录入进度")).to_be_visible()
    screenshot(page, "admin-dashboard.png")
    student_context.close()
    teacher_context.close()
    admin.close()


def verify_lists_and_status(browser, admin, page, department):
    for number in range(1, 14):
        api(admin, "POST", "/admin/classes", {"className": f"演示分页班 {number:02}", "enrollmentYear": 2026, "departmentId": department}, status=201)
    link(page, "班级管理")
    expect(page.get_by_text("共 15 条 · 第 1 / 2 页")).to_be_visible()
    page.get_by_role("button", name="下一页").click()
    expect(page.get_by_text("共 15 条 · 第 2 / 2 页")).to_be_visible()
    page.get_by_role("button", name="上一页").click()
    expect(page.get_by_text("共 15 条 · 第 1 / 2 页")).to_be_visible()
    page.get_by_role("button", name=re.compile("^班级名称")).click()
    expect(page.get_by_role("columnheader", name=re.compile("^班级名称"))).to_have_attribute("aria-sort", "ascending")
    page.get_by_role("searchbox", name="按班级名称、学院或入学年份搜索").fill("演示分页班 13")
    page.get_by_role("searchbox").press("Enter")
    row = page.get_by_role("row", name=re.compile("演示分页班 13"))
    expect(row).to_be_visible()
    row.get_by_role("button", name="编辑").click()
    dialog = page.get_by_role("dialog")
    dialog.get_by_label("班级名称").fill("演示分页班 13 已编辑")
    dialog.get_by_role("button", name="保存", exact=True).click()
    expect(page.get_by_role("cell", name="演示分页班 13 已编辑")).to_be_visible()
    row.get_by_role("button", name="删除").click()
    expect(dialog).to_be_visible()
    page.keyboard.press("Escape")
    expect(dialog).to_have_count(0)
    expect(row).to_be_visible()
    expect(row.get_by_role("button", name="删除")).to_be_focused()
    row.get_by_role("button", name="删除").click()
    dialog.get_by_role("button", name="确认删除").click()
    expect(page.get_by_text("没有符合搜索条件的记录。")).to_be_visible()
    page.get_by_role("button", name="清除").click()
    expect(page.get_by_text("共 14 条 · 第 1 / 2 页")).to_be_visible()
    check("Browser pagination, sorting, search, edit, Escape, restored focus and confirmed deletion")

    user = "disabled_" + secrets.token_hex(5)
    temporary = password()
    account = api(admin, "POST", "/admin/accounts", {"username": user, "temporaryPassword": temporary, "roles": ["ADMIN"]},
                  status=201)
    root = "/admin/accounts/" + account["accountId"]
    api(admin, "PATCH", root + "/status", {"status": "DISABLED"}, status=204)
    guest = browser.new_context()
    api(guest, "POST", "/auth/login", {"username": user, "password": temporary}, status=401, code="AUTH_INVALID")
    api(admin, "PATCH", root + "/status", {"status": "ACTIVE"}, status=204)
    for _ in range(5):
        api(guest, "POST", "/auth/login", {"username": user, "password": password()}, status=401, code="AUTH_INVALID")
    api(guest, "POST", "/auth/login", {"username": user, "password": temporary}, status=401, code="AUTH_INVALID")
    replacement = password()
    api(admin, "POST", root + "/reset-password", {"temporaryPassword": replacement}, status=204)
    assert api(guest, "POST", "/auth/login", {"username": user, "password": replacement})["state"] == "PASSWORD_CHANGE_REQUIRED"
    guest.close()
    check("Disabled account, five-failure account lock and administrator reset")


with sync_playwright() as playwright:
    browser = playwright.chromium.launch(headless=True)
    version = browser.version
    try:
        administrative_flow(browser)
    finally:
        browser.close()
    result = {"status": "PASS", "browser": version, "count": len(CHECKS), "checks": CHECKS}
    (EVIDENCE / "browser-results.json").write_text(json.dumps(result, indent=2), encoding="utf-8")
