import { useState } from "react"
import type { Page, Row } from "./api"
import { Lookup, MultiLookup } from "./Lookup"
import type { Option } from "./Lookup"
import { Action, Grid, Heading, Modal, Status, text, useResource } from "./view"
import type { Column } from "./view"

type Slot = { weekday: number; startMinute: number; endMinute: number; location: string }
const weekdays = ["周一", "周二", "周三", "周四", "周五", "周六", "周日"]
const time = (minute: number) => String(Math.floor(minute / 60)).padStart(2, "0") + ":" + String(minute % 60).padStart(2, "0")
const minutes = (raw: FormDataEntryValue | null) => {
  if (!raw) throw new Error("请选择上课和下课时间。")
  const [h, m] = String(raw).split(":").map(Number)
  return h * 60 + m
}
const slots = (row: Row) => (row.slots ?? []) as Slot[]
export const sectionColumn: Column = { field: "section", name: "教学班" }
export const termColumn: Column = { field: "termName", name: "学期" }
export const departmentColumn: Column = { field: "departmentNames", name: "课程所属学院" }
export const scheduleColumn: Column = { field: "slots", name: "上课时间与地点", render: row => <Meetings row={row} /> }

export function Meetings({ row }: { row: Row }) {
  const items = slots(row)
  return items.length ? <ul className="meeting-list">{items.map(slot => <li key={slot.weekday + "/" + slot.startMinute}>
    <span>{weekdays[slot.weekday - 1]} {time(slot.startMinute)}–{time(slot.endMinute)}</span>
    <span>{slot.location}</span>
  </li>)}</ul> : <span className="muted">无课表记录</span>
}

export function useTerms(revision = 0) {
  return useResource<Page>("/campus/terms?size=100", revision)
}

export function TermSelect({ terms, label = "学期", all, name, selected, defaultValue, onChange }: {
  terms: Row[]; label?: string; all?: boolean; name?: string; selected?: string; defaultValue?: string; onChange?: (id: string) => void
}) {
  return <label>{label}<select aria-label={label} name={name} value={selected} defaultValue={defaultValue}
    required={Boolean(name)} onChange={onChange ? event => onChange(event.target.value) : undefined}>
    <option value="" disabled={Boolean(name)}>{all ? "全部学期" : "请选择学期"}</option>
    {terms.map(term => <option key={text(term, "termId")} value={text(term, "termId")}>{text(term, "name")}</option>)}
  </select></label>
}

const termFields: Column[] = [{ field: "name", name: "学期名称" }, { field: "startsOn", name: "开始日期" }, { field: "endsOn", name: "结束日期" }]

export function AdminTerms() {
  const [selected, setSelected] = useState<Row>()
  const [revision, setRevision] = useState(0)
  const [notice, setNotice] = useState("")
  return <>
    <Heading title="学期管理" action={<button className="primary" onClick={() => setSelected({})}>新增学期</button>} />
    {notice ? <Status>{notice}</Status> : null}
    <Grid endpoint="/campus/terms" columns={termFields} keyOf={row => text(row, "termId")} revision={revision}
      initialOrder="desc" searchLabel="按学期名称搜索" actions={row => row.archived
        ? <span className="muted">历史归档</span> : <button className="row-button" onClick={() => setSelected(row)}>编辑</button>} />
    {selected ? <Modal title={selected.termId ? "编辑学期" : "新增学期"} close={() => setSelected(undefined)}>
      <Action action={"/admin/terms" + (selected.termId ? "/" + selected.termId : "")} method={selected.termId ? "PUT" : "POST"}
        payload={form => Object.fromEntries(form)} success="学期已保存。"
        saved={note => { setSelected(undefined); setRevision(value => value + 1); setNotice(note) }}>
        <label>学期名称<input name="name" maxLength={50} defaultValue={text(selected, "name")} required /></label>
        <div className="field-pair">
          <label>开始日期<input name="startsOn" type="date" defaultValue={text(selected, "startsOn")} required /></label>
          <label>结束日期<input name="endsOn" type="date" defaultValue={text(selected, "endsOn")} required /></label>
        </div>
      </Action>
    </Modal> : null}
  </>
}

export function AdminOfferings({ teacherId }: { teacherId?: string }) {
  const [termId, setTerm] = useState("")
  const [dialog, setDialog] = useState<{ mode: "new" | "edit" | "delete"; row?: Row }>()
  const [revision, setRevision] = useState(0)
  const [notice, setNotice] = useState("")
  const termResult = useTerms()
  const teacher = useResource<Row>(teacherId ? "/admin/teachers/" + teacherId : "")
  const filter = new URLSearchParams({ termId, teacherId: teacherId ?? "" }).toString()
  const terms = termResult?.value?.items ?? []
  const saved = (note: string) => { setDialog(undefined); setRevision(value => value + 1); setNotice(note) }
  return <>
    <Heading title={teacher?.value ? text(teacher.value, "tname") + "的学期开课" : "学期开课"}
      description="选择学期、课程、任课教师，填写每周上课时间和地点。"
      action={<button className="primary" disabled={!terms.some(term => !term.archived) || Boolean(teacherId && !teacher?.value)}
        onClick={() => setDialog({ mode: "new" })}>新开教学班</button>} />
    {termResult?.error || teacher?.error ? <Status error={termResult?.error ?? teacher?.error} /> : null}
    {termResult?.value && !terms.some(term => !term.archived) ? <Status><a href="#/admin/terms">先在「学期管理」新增学期</a></Status> : null}
    {notice ? <Status>{notice}</Status> : null}
    <Grid key={filter} endpoint="/admin/offerings" columns={[
      termColumn, { field: "cname", name: "课程" }, sectionColumn, departmentColumn, { field: "teacherNames", name: "任课教师" }, scheduleColumn,
      { field: "studentCount", name: "已选人数", numeric: true },
    ]} keyOf={row => text(row, "offeringId")} initialOrder="desc" revision={revision} filter={filter}
      searchLabel="按学期名称、课程名称或课程号搜索"
      filterControls={<TermSelect terms={terms} all selected={termId} onChange={setTerm} />}
      actions={row => !row.archived ? <>
        <button className="row-button" onClick={() => setDialog({ mode: "edit", row })}>编辑</button>
        <button className="row-button danger-text" onClick={() => setDialog({ mode: "delete", row })}>删除</button>
      </> : null} />
    {dialog ? <Modal title={dialog.mode === "new" ? "新开教学班" : dialog.mode === "edit" ? "编辑教学班" : "删除教学班"}
      close={() => setDialog(undefined)}>
      {dialog.mode === "delete" ? <Action action={"/admin/offerings/" + text(dialog.row ?? {}, "offeringId")}
        method="DELETE" button="确认删除" success="教学班已删除。" destructive saved={saved}>
        <p>删除 {text(dialog.row ?? {}, "cname")} 的教学班和上课安排。</p>
      </Action> : <LoadOffering row={dialog.row} terms={terms.filter(term => !term.archived)}
        termId={termId} teacher={teacherId && teacher?.value ? { id: teacherId, label: text(teacher.value, "tname") } : undefined} saved={saved} />}
    </Modal> : null}
  </>
}

function LoadOffering({ row, terms, termId, teacher, saved }: {
  row?: Row; terms: Row[]; termId: string; teacher?: Option; saved: (note: string) => void
}) {
  const detail = useResource<Row>(row ? "/admin/offerings/" + text(row, "offeringId") : "")
  if (row && !detail?.value) return <Status error={detail?.error} />
  return <OfferingForm row={detail?.value} terms={terms} termId={termId} teacher={teacher} saved={saved} />
}

function OfferingForm({ row, terms, termId, teacher, saved }: {
  row?: Row; terms: Row[]; termId: string; teacher?: Option; saved: (note: string) => void
}) {
  const [teachers, setTeachers] = useState<Option[]>(row ? (row.teachers as Option[]) : teacher ? [teacher] : [])
  const [meetings, setMeetings] = useState(() => {
    const initial = row ? slots(row) : []
    return (initial.length ? initial : [undefined]).map((slot, id) => ({ id, slot }))
  })
  const [next, setNext] = useState(meetings.length)
  return <Action action={"/admin/offerings" + (row ? "/" + row.offeringId : "")} method={row ? "PUT" : "POST"}
    success="开课安排已保存。" saved={saved} button="保存开课安排"
    payload={form => {
      const cno = row ? row.cno : form.get("cno")
      if (!cno || !teachers.length) throw new Error("请选择课程和任课教师。")
      return { termId: row ? row.termId : form.get("termId"), cno, section: form.get("section"),
        teacherIds: teachers.map(item => item.id), slots: meetings.map(({ id }) => ({
          weekday: Number(form.get("day" + id)), startMinute: minutes(form.get("start" + id)),
          endMinute: minutes(form.get("end" + id)), location: form.get("location" + id),
        })) }
    }}>
    {row ? <p><strong>{text(row, "termName")}</strong> · {text(row, "cname")}</p> : <>
      <TermSelect terms={terms} name="termId" defaultValue={terms.some(term => term.termId === termId) ? termId : ""} />
      <Lookup kind="courses" label="课程" name="cno" required />
    </>}
    <label>教学班号<input name="section" defaultValue={row ? text(row, "section") : "01"} maxLength={20} required /></label>
    <MultiLookup kind="teachers" label="添加任课教师" options={teachers} change={setTeachers} limit={10} />
    {meetings.map(({ id, slot }, index) => <fieldset className="slot-editor" key={id}>
      <legend>每周时段 {index + 1}</legend>
      <label>星期<select name={"day" + id} defaultValue={slot?.weekday ?? 1}>
        {weekdays.map((day, dayIndex) => <option key={day} value={dayIndex + 1}>{day}</option>)}
      </select></label>
      <div className="field-pair">
        <label>上课<input name={"start" + id} type="time" defaultValue={slot ? time(slot.startMinute) : "08:00"} required /></label>
        <label>下课<input name={"end" + id} type="time" defaultValue={slot ? time(slot.endMinute) : "09:40"} required /></label>
      </div>
      <label>地点<input name={"location" + id} defaultValue={slot?.location} maxLength={100} required /></label>
      {meetings.length > 1 ? <button type="button" className="row-button"
        onClick={() => setMeetings(items => items.filter(item => item.id !== id))}>移除该时段</button> : null}
    </fieldset>)}
    <button type="button" className="secondary" disabled={meetings.length >= 12} onClick={() => {
      setMeetings(items => [...items, { id: next, slot: undefined }])
      setNext(value => value + 1)
    }}>增加上课时段</button>
  </Action>
}

type Lesson = { row: Row; slot: Slot }

function LessonDetails({ row, slot }: Lesson) {
  return <>
    <time>{time(slot.startMinute)}–{time(slot.endMinute)}</time>
    <strong>{text(row, "cname")}</strong>
    <span>{slot.location}</span>
    <small>{text(row, "cno")} · 教学班 {text(row, "section")}</small>
    <small>{text(row, "departmentNames")}</small>
  </>
}

function WeeklyCalendar({ lessons }: { lessons: Lesson[] }) {
  const ticks = [...new Set(lessons.flatMap(({ slot }) => [slot.startMinute, slot.endMinute]))].sort((a, b) => a - b)
  const byDay = weekdays.map((_, dayIndex) => lessons.filter(item => item.slot.weekday === dayIndex + 1))
  const key = ({ row, slot }: Lesson) => text(row, "offeringId") + "/" + slot.weekday + "/" + slot.startMinute
  return <>
    <section className="calendar-week" aria-label="每周课表"
      style={{ gridTemplateRows: "2.5rem repeat(" + (ticks.length - 1) + ", minmax(6.3rem, auto)) 1.75rem" }}>
      <span className="calendar-time-heading">时间</span>
      {weekdays.map((day, index) => <h2 key={day} style={{ gridColumn: index + 2, gridRow: 1 }}>{day}</h2>)}
      {ticks.map((minute, index) => <div className="calendar-line" key={minute} style={{ gridRow: index + 2 }}>
        <span>{time(minute)}</span>
      </div>)}
      {byDay.flat().map(lesson => <article className="lesson-block" key={key(lesson)}
        style={{ gridColumn: lesson.slot.weekday + 1,
          gridRow: (ticks.indexOf(lesson.slot.startMinute) + 2) + " / " + (ticks.indexOf(lesson.slot.endMinute) + 2) }}>
        <LessonDetails {...lesson} />
      </article>)}
    </section>
    <div className="weekly-schedule">{weekdays.map((day, index) => <section className="day-column" key={day}>
      <h2>{day}</h2>
      {byDay[index].length ? byDay[index].map(lesson => <article key={key(lesson)}><LessonDetails {...lesson} /></article>)
        : <p>无课程</p>}
    </section>)}</div>
  </>
}

export function PersonalTimetable({ role }: { role: "student" | "teacher" }) {
  const termResult = useTerms()
  const terms = termResult?.value?.items ?? []
  const [chosen, setChosen] = useState<string>()
  const term = chosen ?? text(terms.find(row => !row.archived) ?? terms[0] ?? {}, "termId")
  const endpoint = role === "teacher" ? "/teacher/courses" : "/student/me/courses"
  const result = useResource<Page>(term ? endpoint + "?termId=" + term + "&size=100" : "")
  const lessons = (result?.value?.items ?? []).flatMap(row => slots(row).map(slot => ({ row, slot })))
    .sort((left, right) => left.slot.startMinute - right.slot.startMinute)
  return <>
    <Heading title="我的课表" description={role === "teacher" ? "查看本人在所选学期的授课安排。上课时间为北京时间。"
      : "查看所选学期已获同意的教学班。上课时间为北京时间。"} />
    <section className="panel term-bar"><TermSelect terms={terms} selected={term} onChange={setChosen} /></section>
    {termResult?.error || result?.error ? <Status error={termResult?.error ?? result?.error} />
      : !termResult?.value || term && !result?.value ? <Status />
      : lessons.length ? <WeeklyCalendar lessons={lessons} /> : <Status>该学期暂无上课安排。</Status>}
  </>
}
