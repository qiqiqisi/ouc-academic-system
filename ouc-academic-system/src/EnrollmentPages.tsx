import { useEffect, useState } from "react"
import type { Row } from "./api"
import type { Column } from "./view"
import { Action, Grid, Heading, Modal, Status, dateTime, grade, text, useResource } from "./view"
import { Meetings, TermSelect, departmentColumn, scheduleColumn, sectionColumn, termColumn, useTerms } from "./SemesterPages"

type Window = { opensAt: string | null; closesAt: string | null; open: boolean; scheduled: boolean }
type Decision = "APPROVED" | "REJECTED"

const requestStates: Record<string, string> = { PENDING: "处理中", APPROVED: "已同意", REJECTED: "已拒绝", WITHDRAWN: "已撤回" }
const eligibilityStates: Record<string, string> = {
  ENROLLED: "已选", PENDING: "处理中", PREREQUISITE_REQUIRED: "尚未选过先修课", AVAILABLE: "可申请",
  TIMETABLE_CONFLICT: "上课时间冲突",
}
const courseColumns: Column[] = [
  { field: "cno", name: "课程号", sortable: true },
  { field: "cname", name: "课程名称", sortable: true },
  { field: "ccredit", name: "学分", numeric: true, render: row => Number(row.ccredit).toFixed(1) },
  { field: "prerequisiteName", name: "先修课程" },
]
const studentColumns: Column[] = [
  { field: "sno", name: "学号", sortable: true },
  { field: "sname", name: "学生" },
]
const requestColumns: Column[] = [
  { field: "cno", name: "课程号", sortable: true },
  { field: "cname", name: "课程" },
  termColumn, sectionColumn,
  { field: "status", name: "状态", sortable: true, render: row =>
    <span className={row.status === "APPROVED" ? "state active" : row.status === "REJECTED" ? "state problem" : "state"}>
      {requestStates[text(row, "status")]}
    </span> },
  { field: "requestedAt", name: "申请时间", sortable: true, render: row => dateTime.format(new Date(text(row, "requestedAt"))) },
  { field: "decidedAt", name: "审核时间", render: row => row.decidedAt ? dateTime.format(new Date(text(row, "decidedAt"))) : "—" },
]
const enrollmentColumns: Column[] = [
  { ...studentColumns[0] }, { ...studentColumns[1], sortable: true },
  { field: "grade", name: "成绩", sortable: true, numeric: true, render: row => grade(row.grade) },
]
const catalogColumns: Column[] = [
  courseColumns[1], { field: "eligibility", name: "选课资格", render: row => eligibilityStates[text(row, "eligibility")] },
  courseColumns[0], sectionColumn, departmentColumn, scheduleColumn, { field: "teacherNames", name: "任课教师" }, courseColumns[3], courseColumns[2],
]

function useWindow(endpoint: string, revision = 0) {
  const [poll, setPoll] = useState(0)
  useEffect(() => {
    const timer = window.setInterval(() => setPoll(value => value + 1), 15_000)
    return () => window.clearInterval(timer)
  }, [])
  return useResource<Window>(endpoint, revision + poll)
}

function WindowStatus({ value }: { value: Window }) {
  const start = value.opensAt ? new Date(value.opensAt) : null
  const end = value.closesAt ? new Date(value.closesAt) : null
  return <Status>
    <strong>{value.open ? "选课开放中" : value.scheduled ? "选课尚未开始" : "选课已关闭"}</strong>
    {start && end ? <> · {dateTime.format(start)} 至 {dateTime.format(end)}（北京时间）</> : null}
  </Status>
}

export function chinaDateTime(value: string | null) {
  if (!value) return ""
  const chinaTime = new Date(Date.parse(value) + 8 * 60 * 60 * 1000)
  return chinaTime.toISOString().slice(0, 16)
}

export function AdminEnrollment() {
  const terms = useTerms()
  const available = (terms?.value?.items ?? []).filter(row => !row.archived)
  const [selected, setSelected] = useState<string>()
  const term = selected ?? text(available[0] ?? {}, "termId")
  const endpoint = term ? "/admin/enrollment-window/" + term : ""
  const [revision, setRevision] = useState(0)
  const [notice, setNotice] = useState("")
  const [confirmClose, setConfirmClose] = useState(false)
  const result = useResource<Window>(endpoint, revision)
  const value = result?.value
  const saved = (note: string) => { setConfirmClose(false); setNotice(note); setRevision(count => count + 1) }
  return <>
    <Heading title="选课审核" description="管理学生的选课时段，并处理学生提交的申请。" />
    <section className="panel enrollment-window">
      <h2>选课时段</h2>
      <TermSelect terms={available} selected={term} onChange={setSelected} />
      {notice ? <Status>{notice}</Status> : null}
      {value ? <>
        <WindowStatus value={value} />
        <Action key={term} action={endpoint} method="PUT" saved={saved} success="选课时段已保存。" button="保存选课时段"
          className="form-stack" payload={form => ({
            opensAt: new Date(String(form.get("opensAt")) + "+08:00").toISOString(),
            closesAt: new Date(String(form.get("closesAt")) + "+08:00").toISOString(),
          })}>
          <div className="field-pair">
            <label>开始时间（北京时间）<input type="datetime-local" name="opensAt" defaultValue={chinaDateTime(value.opensAt)} required /></label>
            <label>结束时间（北京时间）<input type="datetime-local" name="closesAt" defaultValue={chinaDateTime(value.closesAt)} required /></label>
          </div>
        </Action>
        {value.open || value.scheduled ? <button type="button" className="secondary"
          onClick={() => setConfirmClose(true)}>立即关闭选课</button> : null}
      </> : <Status error={result?.error ?? terms?.error}>{terms?.value && !term
        ? <a href="#/admin/terms">请先创建学期</a> : undefined}</Status>}
    </section>
    <h2 className="section-title">学生选课申请</h2>
    <Requests endpoint="/admin/enrollment-requests" reviewer="/admin/enrollment-requests" refresh={revision} />
    {confirmClose ? <Modal title="关闭选课" close={() => setConfirmClose(false)}>
      <Action action={endpoint} method="PUT" saved={saved} success="" button="确认关闭选课"
        payload={() => ({ opensAt: null, closesAt: null })} destructive>
        <p>关闭后学生暂时无法提交新申请，已经提交的申请仍可审核。</p>
      </Action>
    </Modal> : null}
  </>
}

function Requests({ endpoint, reviewer, refresh = 0 }: { endpoint: string; reviewer?: string; refresh?: number }) {
  const [filter, setFilter] = useState("")
  const [revision, setRevision] = useState(0)
  const [notice, setNotice] = useState("")
  const [decision, setDecision] = useState<{ row: Row; status: Decision }>()
  const [withdrawal, setWithdrawal] = useState<Row>()
  const label = decision?.status === "APPROVED" ? "同意" : "拒绝"
  return <>
    {notice ? <Status>{notice}</Status> : null}
    <Grid key={filter} endpoint={endpoint} columns={reviewer ? [...studentColumns, ...requestColumns] : requestColumns}
      keyOf={row => text(row, "requestId")} revision={revision + refresh} initialOrder="desc"
      searchLabel={reviewer ? "按学生、学号、课程或课程号搜索" : "按课程名称或课程号搜索"}
      filter={"status=" + filter} filterControls={
        <div className="request-controls">
          <label className="request-filter">申请状态<select value={filter} onChange={event => setFilter(event.target.value)}>
            <option value="">全部状态</option>
            {Object.entries(requestStates).map(([value, status]) => <option value={value} key={value}>{status}</option>)}
          </select></label>
          <button type="button" className="secondary" onClick={() => setRevision(value => value + 1)}>刷新申请</button>
        </div>
      } empty="暂无符合条件的申请。"
      actions={row => row.status !== "PENDING" ? null : reviewer ? <>
        <button className="row-button" onClick={() => setDecision({ row, status: "APPROVED" })}>同意</button>
        <button className="row-button danger-text" onClick={() => setDecision({ row, status: "REJECTED" })}>拒绝</button>
      </> : <button className="row-button" onClick={() => setWithdrawal(row)}>撤回申请</button>} />
    {decision && reviewer ? <Modal title={label + "选课申请"} close={() => setDecision(undefined)}>
      <Action action={reviewer + "/" + text(decision.row, "requestId")} method="PATCH" button={"确认" + label}
        payload={() => ({ status: decision.status })} destructive={decision.status === "REJECTED"}
        success={"已" + label + "选课申请。"}
        saved={note => { setNotice(note); setRevision(value => value + 1); setDecision(undefined) }}>
        <p className="dialog-subject">{text(decision.row, "sname")} · {text(decision.row, "cname")}</p>
      </Action>
    </Modal> : null}
    {withdrawal ? <Modal title="撤回选课申请" close={() => setWithdrawal(undefined)}>
      <Action action={endpoint + "/" + text(withdrawal, "requestId") + "/withdraw"} method="PATCH"
        button="确认撤回" success="申请已撤回。" saved={note => {
          setWithdrawal(undefined); setNotice(note); setRevision(value => value + 1)
        }}>
        <p>撤回 {text(withdrawal, "cname")} 的申请并释放该时段。</p>
      </Action>
    </Modal> : null}
  </>
}

export function StudentEnrollment({ history }: { history: boolean }) {
  if (history) return <>
    <Heading title="我的选课申请" action={<a className="secondary" href="#/student/enrollment">返回申请选课</a>} />
    <Requests endpoint="/student/enrollment-requests" />
  </>
  return <CourseCatalog />
}

function CourseCatalog() {
  const [selected, setSelected] = useState<Row>()
  const [notice, setNotice] = useState("")
  const [revision, setRevision] = useState(0)
  const terms = useTerms()
  const available = (terms?.value?.items ?? []).filter(row => !row.archived)
  const [chosen, setChosen] = useState<string>()
  const term = chosen ?? text(available[0] ?? {}, "termId")
  const result = useWindow(term ? "/student/enrollment-window/" + term : "", revision)
  return <>
    <Heading title="申请选课" description="已选课程和待审申请都会占用上课时段。待审申请可以撤回。"
      action={<a className="secondary" href="#/student/enrollment/requests">我的选课申请</a>} />
    <section className="panel term-bar"><TermSelect terms={available} selected={term} onChange={setChosen} /></section>
    {result?.value ? <WindowStatus value={result.value} /> : <Status error={result?.error ?? terms?.error}>
      {terms?.value && !term ? "目前没有可选课的学期。" : undefined}
    </Status>}
    {notice ? <Status>{notice}</Status> : null}
    {term ? <Grid key={term} endpoint="/student/course-catalog" columns={catalogColumns} revision={revision} filter={"termId=" + term}
      keyOf={row => text(row, "offeringId")} searchLabel="按课程名称或课程号搜索" empty="该学期暂无教学班。"
      actions={row => row.eligibility === "AVAILABLE" ? <button className="row-button" disabled={!result?.value?.open}
        onClick={() => setSelected(row)}>申请选课</button> : null} /> : null}
    {selected ? <Modal title="提交选课申请" close={() => setSelected(undefined)}>
      <Action action="/student/enrollment-requests" method="POST" button="确认申请"
        payload={() => ({ offeringId: text(selected, "offeringId") })} success="已提交选课申请，等待审核。"
        saved={note => { setNotice(note); setRevision(value => value + 1); setSelected(undefined) }}>
        <p className="dialog-subject">{text(selected, "cname")} · {text(selected, "cno")}</p>
      </Action>
    </Modal> : null}
  </>
}

export function TeacherCourses() {
  const [term, setTerm] = useState("")
  const terms = useTerms()
  return <>
    <Heading title="我的授课课程" action={<a className="secondary" href="#/teacher/timetable">查看课表</a>} />
    {terms?.error ? <Status error={terms.error} /> : null}
    <Grid key={term} endpoint="/teacher/courses" columns={[...courseColumns.slice(0, 2), termColumn, sectionColumn, departmentColumn, scheduleColumn,
      { field: "pendingCount", name: "待审核申请", numeric: true }, { field: "studentCount", name: "已选人数", numeric: true }]}
      keyOf={row => text(row, "offeringId")} searchLabel="按课程名称或课程号搜索" filter={"termId=" + term}
      filterControls={<TermSelect terms={terms?.value?.items ?? []} all selected={term} onChange={setTerm} />}
      empty="尚未分配课程，请联系管理者。"
      actions={row => <div className="inline-actions">
        <a className="row-button" href={"#/teacher/courses/" + text(row, "offeringId") + "/requests"}>审核选课</a>
        <a className="row-button" href={"#/teacher/courses/" + text(row, "offeringId")}>录入成绩</a>
      </div>} />
  </>
}

export function TeacherCourse({ offeringId, requests }: { offeringId: string; requests: boolean }) {
  const route = "#/teacher/courses/" + offeringId
  const endpoint = "/teacher/courses/" + offeringId
  const detail = useResource<Row>(endpoint)
  const row = detail?.value
  return <>
    <Heading title={requests ? "审核选课申请" : "课程选课与成绩"}
      description={row ? [row.termName, row.cname, "教学班 " + row.section].join(" · ") : undefined}
      action={<a className="secondary" href="#/teacher">返回授课课程</a>} />
    {row ? <section className="panel term-bar"><Meetings row={row} /></section> : <Status error={detail?.error} />}
    <nav className="segmented enrollment-tabs" aria-label="课程选课操作">
      <a className="secondary" href={route} aria-current={!requests ? "page" : undefined}>已选学生与成绩</a>
      <a className="secondary" href={route + "/requests"} aria-current={requests ? "page" : undefined}>选课申请</a>
    </nav>
    {requests ? <Requests endpoint={endpoint + "/enrollment-requests"} reviewer="/teacher/enrollment-requests" />
      : <TeacherGrades endpoint={endpoint + "/enrollments"} />}
  </>
}

function TeacherGrades({ endpoint }: { endpoint: string }) {
  const [selected, setSelected] = useState<Row>()
  const [notice, setNotice] = useState("")
  const [revision, setRevision] = useState(0)
  return <>
    {notice ? <Status>{notice}</Status> : null}
    <Grid endpoint={endpoint} columns={enrollmentColumns} keyOf={row => text(row, "sno")} revision={revision}
      searchLabel="按学生姓名或学号搜索" empty="这门课程暂无正式选课记录。"
      actions={row => <button className="row-button" onClick={() => setSelected(row)}>
        {row.grade === null ? "录入成绩" : "修改成绩"}
      </button>} />
    {selected ? <Modal title="录入或修改成绩" close={() => setSelected(undefined)}>
      <p className="dialog-subject">{text(selected, "sname")} · {text(selected, "cname")}</p>
      <GradeForm endpoint={endpoint + "/" + text(selected, "sno")} row={selected}
        saved={note => { setNotice(note); setRevision(value => value + 1); setSelected(undefined) }} />
    </Modal> : null}
  </>
}

export function GradeForm({ endpoint, row, saved }: { endpoint: string; row: Row; saved: (note: string) => void }) {
  return <Action action={endpoint} method="PATCH" saved={saved} success="成绩已保存。"
    payload={form => ({ grade: form.get("grade") === "" ? null : Number(form.get("grade")), expectedGrade: row.grade })}>
    <label>成绩<input name="grade" type="number" min="0" max="100" step="0.01" defaultValue={text(row, "grade")} /></label>
    <p className="muted field-note">填写 0–100 分，最多两位小数。清空输入框后保存可清空成绩。</p>
  </Action>
}
