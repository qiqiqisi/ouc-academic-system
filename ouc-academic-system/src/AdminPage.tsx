import { useState } from "react"
import { ClipboardList, GraduationCap, BookOpen, School, Users, ListChecks } from "lucide-react"
import { Grid, Heading, Status, dateTime, grade, labelRoles, text, useResource } from "./view"
import type { Column } from "./view"
import type { Role, Row } from "./api"
import { AdminDialog } from "./AdminForms"
import { Lookup } from "./Lookup"
import type { DialogState, Entity } from "./AdminForms"
import { AdminEnrollment } from "./EnrollmentPages"
import { AdminOfferings, AdminTerms, sectionColumn, termColumn } from "./SemesterPages"
import { AwardPage, NoticeBoard, ProfileReviewPage } from "./CampusPages"

const roleText = (row: Row) => {
  const roles = row.roles as Role[] | null
  return roles?.map(role => labelRoles[role]).join("、") || "待分配"
}
const actions: Record<string, string> = {
  LOGIN: "登录", BOOTSTRAP_ADMIN: "初始化管理者", PASSWORD_CHANGE: "修改密码", MFA_VERIFY: "动态验证码验证",
  TOTP_ENROLL: "绑定验证器", ROLE_SWITCH: "切换角色", ACCESS_DENIED: "拒绝访问",
  CREATE_STUDENTS: "新增学生", UPDATE_STUDENTS: "修改学生", DELETE_STUDENTS: "删除学生",
  CREATE_TEACHERS: "新增教师", UPDATE_TEACHERS: "修改教师", DELETE_TEACHERS: "删除教师",
  CREATE_CLASSES: "新增班级", UPDATE_CLASSES: "修改班级", DELETE_CLASSES: "删除班级",
  CREATE_COURSES: "新增课程", UPDATE_COURSES: "修改课程", DELETE_COURSES: "删除课程",
  ASSIGN_CLASSES: "分配教师班级", CREATE_ENROLLMENT: "新增选课", CREATE_ENROLLMENTS: "新增选课",
  ASSIGN_COURSES: "分配授课课程", SET_ENROLLMENT_WINDOW: "设置选课时段", REQUEST_ENROLLMENT: "提交选课申请",
  SAVE_TERM: "保存学期", SAVE_OFFERING: "保存开课", DELETE_OFFERING: "删除开课", WITHDRAW_ENROLLMENT: "撤回选课",
  CREATE_DEPARTMENTS: "新增学院", UPDATE_DEPARTMENTS: "修改学院", DELETE_DEPARTMENTS: "删除学院",
  REQUEST_PROFILE_CHANGE: "提交资料修改", REVIEW_PROFILE_CHANGE: "审核资料修改", SAVE_NOTICE: "保存通告",
  SAVE_AWARD_ROUND: "保存申报项目", APPLY_AWARD: "提交评奖申报", REVIEW_AWARD: "审核评奖申报",
  REVIEW_ENROLLMENT: "审核选课申请", APPROVE_ENROLLMENT: "同意选课申请", REJECT_ENROLLMENT: "拒绝选课申请",
  ACCESS_REQUESTS: "访问选课申请", ACCESS_ENROLLMENTS: "访问选课与成绩",
  DELETE_ENROLLMENT: "移除选课", SET_GRADE: "录入或修改成绩", CLEAR_GRADE: "清空成绩",
  CREATE_ACCOUNTS: "新增账号", ASSIGN_ROLES: "分配角色", BIND_PROFILE: "调整档案绑定",
  CHANGE_ACCOUNT_STATUS: "调整账号状态", RESET_PASSWORD: "重置密码", UPDATE_ACCOUNTS: "修改账号",
}
const col = (field: string, name: string, sortable = false, numeric = false): Column => ({ field, name, sortable, numeric })
const courseCredit: Column = { ...col("ccredit", "学分", true, true), render: row => Number(row.ccredit).toFixed(1) }
const valueGrade: Column = { ...col("grade", "成绩", true, true), render: row => grade(row.grade) }
const lists: Record<Entity, { title: string; noun: string; search: string; key: string; description?: string; columns: Column[] }> = {
  students: { title: "学生管理", noun: "学生", search: "按姓名、学号、学院或班级搜索", key: "sno",
    columns: [col("sno", "学号", true), col("sname", "姓名", true), col("className", "班级", true), col("sdept", "学院", true), col("username", "账号")] },
  teachers: { title: "教师管理", noun: "教师", search: "按姓名、学院或账号搜索", key: "teacherId",
    columns: [col("tname", "姓名", true), col("tdept", "学院", true), col("username", "账号"), col("courseCount", "授课数", true, true)] },
  departments: { title: "学院管理", noun: "学院", search: "按学院名称搜索", key: "departmentId", columns: [col("name", "学院名称", true)] },
  classes: { title: "班级管理", noun: "班级", search: "按班级名称、学院或入学年份搜索", key: "classId",
    columns: [col("className", "班级名称", true), col("departmentName", "学院"), col("enrollmentYear", "入学年份", true, true), col("studentCount", "学生数", true, true)] },
  courses: { title: "课程目录", noun: "课程", search: "按课程名称或课程号搜索", key: "cno",
    columns: [col("cno", "课程号", true), col("cname", "课程名称", true), col("departmentNames", "所属学院"), courseCredit, col("prerequisiteName", "先修课程")] },
  enrollments: { title: "选课与成绩", noun: "选课", search: "按学生、学号、课程或课程号搜索", key: "sno",
    description: "查看正式选课记录并维护成绩。学生提交的新申请请在「选课审核」处理。",
    columns: [termColumn, col("sno", "学号", true), col("sname", "学生", true), col("cname", "课程", true), sectionColumn, valueGrade] },
  accounts: { title: "账号管理", noun: "账号", search: "按账号或档案姓名搜索", key: "accountId",
    columns: [col("username", "账号", true), { ...col("roles", "角色"), render: roleText },
      col("profileName", "绑定档案"), { ...col("status", "状态", true), render: row =>
        <span className={row.status === "ACTIVE" ? "state active" : "state"}>{row.status === "ACTIVE" ? "已启用" : "已停用"}</span> },
      { ...col("lastLoginAt", "最近登录"), render: row => row.lastLoginAt ? dateTime.format(new Date(text(row, "lastLoginAt"))) : "—" }] },
  "audit-logs": { title: "安全审计", noun: "", search: "按操作代码、账号或记录编号搜索", key: "auditId",
    columns: [{ ...col("createdAt", "时间", true), render: row => dateTime.format(new Date(text(row, "createdAt"))) },
      col("username", "操作账号"), { ...col("action", "操作", true), render: row => actions[text(row, "action")] ?? text(row, "action") },
      col("targetId", "记录标识"), { ...col("outcome", "结果"), render: row =>
        <span className={row.outcome === "SUCCESS" ? "state active" : "state problem"}>{row.outcome === "SUCCESS" ? "成功" : "失败"}</span> },
      col("resultCode", "结果代码")] },
}
const overviewItems = [
  ["students", "学生", GraduationCap, "students"], ["teachers", "教师", Users, "teachers"],
  ["classes", "班级", School, "classes"], ["courses", "课程", BookOpen, "courses"],
  ["enrollments", "选课记录", ClipboardList, "enrollments"], ["graded", "已录入成绩", ListChecks, "enrollments"],
] as const

function Dashboard() {
  const [attempt, setAttempt] = useState(0)
  const result = useResource<Row>("/admin/dashboard", attempt)
  const stats = result?.value
  return <>
    <Heading title="数据总览" description="在这里查看教务数据，并进入对应的管理页面。" />
    {result?.error ? <div className="panel"><Status error={result.error} />
      <button className="secondary" onClick={() => setAttempt(value => value + 1)}>重新加载</button></div> : !stats ? <Status /> : <>
      {stats.classes === 0 ? <section className="panel first-step">
        <div><h2>先建立一个班级</h2><p>新增学生时需要选择所属班级。</p></div>
        <a className="primary" href="#/admin/classes">去建班级</a>
      </section> : null}
      <div className="summary-grid">
        {overviewItems.map(([field, label, Icon, page]) => <a className="summary-item" href={"#/admin/" + page} key={field}>
          <Icon size={20} aria-hidden="true" /><span>{label}</span><strong>{text(stats, field)}</strong>
        </a>)}
      </div>
      <section className="panel reporting"><h2>成绩录入进度</h2>
        <p><strong>{text(stats, "graded")}</strong> / {text(stats, "enrollments")} 条选课记录已录入成绩</p>
        {Number(stats.enrollments) > 0 ? <progress aria-label="成绩录入进度" value={Number(stats.graded)} max={Number(stats.enrollments)} /> : null}
        <p className="muted">已录入成绩的平均分 {stats.averageGrade === null ? "暂无" : Number(stats.averageGrade).toFixed(2)}</p>
      </section>
    </>}
  </>
}

export default function AdminPage({ route }: { route: string }) {
  if (route === "/admin" || route === "/admin/dashboard") return <Dashboard />
  if (route === "/admin/enrollment-requests") return <AdminEnrollment />
  if (route === "/admin/terms") return <AdminTerms />
  if (route === "/admin/offerings") return <AdminOfferings key="offerings" />
  const teacher = /^\/admin\/offerings\/teacher\/([1-9]\d*)$/.exec(route)
  if (teacher) return <AdminOfferings key={route} teacherId={teacher[1]} />
  if (route === "/admin/profile-review") return <ProfileReviewPage />
  if (route === "/admin/notices") return <NoticeBoard admin />
  if (route === "/admin/awards" || route === "/admin/awards/requests") return <AwardPage admin history={route.endsWith("/requests")} />
  const key = route.split("/")[2]
  if (!Object.hasOwn(lists, key)) return <Heading title="页面不存在" action={<a className="secondary" href="#/admin">返回总览</a>} />
  return <AdminList key={key} entity={key as Entity} />
}

function AdminList({ entity }: { entity: Entity }) {
  const list = lists[entity]
  const [dialog, setDialog] = useState<DialogState>()
  const [revision, setRevision] = useState(0)
  const [notice, setNotice] = useState("")
  const [filter, setFilter] = useState("")
  const [selectedClass, setSelectedClass] = useState<{ id: string; label: string }>()
  const show = (mode: DialogState["mode"], row?: Row) => { setNotice(""); setDialog({ mode, row }) }
  const rowActions = entity === "audit-logs" ? undefined : (row: Row) => {
    if (entity === "accounts") return <button className="row-button" onClick={() => show("account", row)}>管理</button>
    if (entity === "enrollments") return <>
      <button className="row-button" onClick={() => show("grade", row)}>{row.grade === null ? "录入成绩" : "修改成绩"}</button>
      <button className="row-button danger-text" onClick={() => show("delete", row)}>移除</button>
    </>
    return <>
      <button className="row-button" onClick={() => show("edit", row)}>编辑</button>
      {entity === "teachers" ? <a className="row-button" href={"#/admin/offerings/teacher/" + text(row, "teacherId")}>开课与授课安排</a> : null}
      <button className="row-button danger-text" onClick={() => show("delete", row)}>删除</button>
    </>
  }
  return <>
    <Heading title={list.title} description={list.description}
      action={entity === "enrollments" ? <a className="secondary" href="#/admin/enrollment-requests">查看选课申请</a>
        : list.noun ? <button className="primary" onClick={() => show("create")}>新增{list.noun}</button> : undefined} />
    {notice ? <Status>{notice}</Status> : null}
    <Grid key={selectedClass?.id ?? filter} endpoint={"/admin/" + entity} columns={list.columns}
      keyOf={row => entity === "enrollments" ? text(row, "sno") + "/" + text(row, "offeringId") : text(row, list.key)}
      actions={rowActions} searchLabel={list.search} revision={revision} filter={selectedClass ? "classId=" + selectedClass.id : filter}
      initialOrder={entity === "audit-logs" ? "desc" : "asc"}
      filterControls={entity === "audit-logs" ? <AuditFilters active={filter} apply={setFilter} /> : entity === "students" ?
        <div className="list-filter">
          <Lookup kind="classes" label="按班级筛选" initial={selectedClass} onChoose={setSelectedClass} />
          {selectedClass ? <button type="button" className="plain" onClick={() => setSelectedClass(undefined)}>查看全部班级</button> : null}
        </div> : undefined} />
    {dialog ? <AdminDialog entity={entity} noun={list.noun} state={dialog} close={() => setDialog(undefined)}
      saved={note => { setDialog(undefined); setRevision(value => value + 1); setNotice(note) }} /> : null}
  </>
}

function AuditFilters({ active, apply }: { active: string; apply: (value: string) => void }) {
  const params = new URLSearchParams(active)
  return <form className="audit-filters" onSubmit={event => {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const next = new URLSearchParams()
    for (const [key, value] of data) if (value) next.set(key, String(value))
    apply(next.toString())
  }}>
    <label>操作<select name="action" defaultValue={params.get("action") ?? ""}>
      <option value="">全部操作</option>
      {Object.entries(actions).map(([key, value]) => <option key={key} value={key}>{value}</option>)}
    </select></label>
    <label>结果<select name="outcome" defaultValue={params.get("outcome") ?? ""}>
      <option value="">全部结果</option><option value="SUCCESS">成功</option><option value="FAILURE">失败</option>
    </select></label>
    <label>开始日期<input name="from" type="date" defaultValue={params.get("from") ?? ""} /></label>
    <label>结束日期<input name="to" type="date" defaultValue={params.get("to") ?? ""} /></label>
    <button className="secondary">应用筛选</button>
    <button type="button" className="plain" onClick={event => { event.currentTarget.form?.reset(); apply("") }}>重置</button>
  </form>
}
