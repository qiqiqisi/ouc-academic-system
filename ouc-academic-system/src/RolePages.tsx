import { useState } from "react"
import { Grid, Heading, Status, grade, text, useResource } from "./view"
import type { Column } from "./view"
import type { Row } from "./api"
import { StudentEnrollment, TeacherCourse, TeacherCourses } from "./EnrollmentPages"
import { AwardPage, NoticeBoard, ProfileEditor } from "./CampusPages"
import { PersonalTimetable, TermSelect, departmentColumn, sectionColumn, termColumn, useTerms } from "./SemesterPages"

const courseColumns: Column[] = [
  { field: "cno", name: "课程号", sortable: true },
  { field: "cname", name: "课程名称", sortable: true },
  { field: "ccredit", name: "学分", numeric: true, render: row => Number(row.ccredit).toFixed(1) },
  { field: "grade", name: "成绩", numeric: true, sortable: true, render: row => grade(row.grade) },
]
function Profile({ title, values }: { title: string; values: [string, string | number][] }) {
  return <section className="panel profile">
    <h2>{title}</h2>
    <dl>{values.map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}</dl>
  </section>
}

function Teacher({ route }: { route: string }) {
  if (route === "/teacher/profile") return <ProfileEditor role="teacher" />
  if (route === "/teacher/notices") return <NoticeBoard />
  if (route === "/teacher/timetable") return <PersonalTimetable role="teacher" />
  if (route === "/teacher" || route === "/teacher/courses") return <TeacherCourses />
  const course = /^\/teacher\/courses\/([1-9]\d*)(\/requests)?$/.exec(route)
  if (course) return <TeacherCourse key={course[1] + (course[2] ?? "")} offeringId={course[1]} requests={Boolean(course[2])} />
  return <Heading title="页面不存在" action={<a className="secondary" href="#/teacher">返回授课课程</a>} />
}

function Student({ route }: { route: string }) {
  const classroom = useResource<Row>(route === "/student/class" ? "/student/me/class" : "")
  if (route === "/student/profile") return <ProfileEditor role="student" />
  if (route === "/student/timetable") return <PersonalTimetable role="student" />
  if (route === "/student/notices") return <NoticeBoard />
  if (route === "/student/awards" || route === "/student/awards/requests") return <AwardPage admin={false} history={route.endsWith("/requests")} />
  if (route === "/student/class") return <>
    <Heading title="我的班级" />
    {classroom?.value ? <Profile title={text(classroom.value, "className")}
      values={[["学院", text(classroom.value, "departmentName")], ["入学年份", text(classroom.value, "enrollmentYear")]]} /> : <Status error={classroom?.error} />}
  </>
  if (route === "/student" || route === "/student/courses") return <StudentGrades />
  if (route === "/student/enrollment" || route === "/student/enrollment/requests") {
    return <StudentEnrollment history={route.endsWith("/requests")} />
  }
  return <Heading title="页面不存在" action={<a className="secondary" href="#/student">返回我的课程</a>} />
}

function StudentGrades() {
  const [term, setTerm] = useState("")
  const terms = useTerms()
  const filter = "termId=" + term
  const summary = useResource<Row>("/student/me/grade-summary?" + filter)
  const average = summary?.value?.weightedAverage
  return <>
    <Heading title="我的课程与成绩" action={<a className="secondary" href="#/student/timetable">查看课表</a>} />
    <section className="panel grade-summary">
      {summary?.value ? <div><h2>加权平均分</h2>
        <strong>{average == null ? "—" : Number(average).toFixed(2)}</strong>
        <p className="muted">{text(summary.value, "gradedCourses")} 门已录分 · {text(summary.value, "gradedCredits")} 学分</p>
        <p className="class-rank">{summary.value.classRank == null ? "班内排名暂缺"
          : "班内第 " + text(summary.value, "classRank") + " 名 / " + text(summary.value, "classParticipants") + " 人参评"}</p>
      </div> : <Status error={summary?.error} />}
      <p>按已录入课程的学分加权。空成绩不计入，零分计入。同分同名次。</p>
    </section>
    {terms?.error ? <Status error={terms.error} /> : null}
    <Grid key={term} endpoint="/student/me/courses" filter={filter}
      filterControls={<TermSelect terms={terms?.value?.items ?? []} all selected={term} onChange={setTerm} />}
      columns={[termColumn, ...courseColumns.slice(0, 3), departmentColumn, sectionColumn, courseColumns[3]]}
      keyOf={row => text(row, "offeringId")} searchLabel="按课程名称或课程号搜索" empty="暂无选课记录。" />
  </>
}

export default function RolePages({ role, route }: { role: "TEACHER" | "STUDENT"; route: string }) {
  return role === "TEACHER" ? <Teacher route={route} /> : <Student route={route} />
}
