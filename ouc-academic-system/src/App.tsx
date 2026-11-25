import { lazy, Suspense, useEffect, useState } from "react"
import { Activity, Award, Bell, BookOpen, CalendarDays, ClipboardCheck, ClipboardList, GraduationCap, LayoutDashboard, School, Shield, UserRound, Users } from "lucide-react"
import { ApiFailure, api, message, mutate, resetToken } from "./api"
import type { Identity, Role } from "./api"
import { AccountPage, AuthScreens } from "./AuthScreens"
import { Heading, Status, labelRoles, useRoute } from "./view"

const AdminPage = lazy(() => import("./AdminPage"))
const RolePages = lazy(() => import("./RolePages"))
const paths = { ADMIN: "/admin", TEACHER: "/teacher", STUDENT: "/student" } as const
const links = {
  ADMIN: [
    ["/admin", "数据总览", LayoutDashboard], ["/admin/students", "学生管理", GraduationCap],
    ["/admin/teachers", "教师管理", Users], ["/admin/departments", "学院管理", School], ["/admin/classes", "班级管理", School],
    ["/admin/courses", "课程目录", BookOpen], ["/admin/terms", "学期管理", CalendarDays], ["/admin/offerings", "学期开课", BookOpen],
    ["/admin/enrollment-requests", "选课审核", ClipboardCheck], ["/admin/enrollments", "选课与成绩", ClipboardList],
    ["/admin/profile-review", "资料审核", UserRound], ["/admin/notices", "通告栏", Bell], ["/admin/awards", "评奖评优", Award],
    ["/admin/accounts", "账号管理", Shield], ["/admin/audit-logs", "安全审计", Activity],
  ],
  TEACHER: [["/teacher", "我的授课课程", BookOpen], ["/teacher/timetable", "我的课表", CalendarDays],
    ["/teacher/notices", "通告栏", Bell], ["/teacher/profile", "我的资料", UserRound]],
  STUDENT: [["/student", "我的课程与成绩", BookOpen], ["/student/enrollment", "申请选课", ClipboardList],
    ["/student/timetable", "我的课表", CalendarDays], ["/student/class", "我的班级", School],
    ["/student/notices", "通告栏", Bell], ["/student/awards", "评奖评优", Award],
    ["/student/profile", "我的资料", UserRound]],
} as const

export default function App() {
  const [identity, setIdentity] = useState<Identity | null | undefined>()
  const [sessionError, setSessionError] = useState("")
  const [attempt, setAttempt] = useState(0)
  const [expired, setExpired] = useState(false)
  const route = useRoute()
  useEffect(() => {
    const request = new AbortController()
    api<Identity>("/auth/me", request.signal).then(value => {
      if (!request.signal.aborted) setIdentity(value)
    }, failure => {
      if (request.signal.aborted) return
      if (failure instanceof ApiFailure && failure.status === 401) setIdentity(null)
      else setSessionError(message(failure))
    })
    const expire = () => {
      resetToken()
      setExpired(true)
      setIdentity(null)
    }
    window.addEventListener("ouc-session-expired", expire)
    return () => {
      request.abort()
      window.removeEventListener("ouc-session-expired", expire)
    }
  }, [attempt])

  if (identity === undefined) return <main className="full-status panel">
    <h1>教务管理系统</h1><Status error={sessionError || undefined}>正在连接教务服务…</Status>
    {sessionError ? <button className="secondary" onClick={() => { setSessionError(""); setAttempt(value => value + 1) }}>重新连接</button> : null}
  </main>
  if (identity?.state !== "AUTHENTICATED" || !identity.activeRole) {
    return <AuthScreens key={identity?.state ?? "login"} identity={identity} expired={expired}
      setIdentity={value => { setExpired(false); setIdentity(value) }} />
  }

  return <Workspace key={identity.activeRole} identity={identity} role={identity.activeRole}
    route={route} setIdentity={setIdentity} />
}

function Workspace({ identity, role, route, setIdentity }: {
  identity: Identity; role: Role; route: string; setIdentity: (identity: Identity | null) => void
}) {
  const [error, setError] = useState("")
  const [busy, setBusy] = useState(false)
  const current = route === "/" ? paths[role] : route
  useEffect(() => { document.title = labelRoles[role] + "工作台 · OUC 教务管理系统" }, [role])
  async function change(next: Role) {
    setBusy(true)
    setError("")
    try {
      const session = await mutate<Identity>("/auth/role", "POST", { role: next })
      resetToken()
      window.location.hash = paths[next]
      setIdentity(session)
    } catch (failure) { setError(message(failure)) }
    finally { setBusy(false) }
  }
  async function logout() {
    setBusy(true)
    setError("")
    try {
      await mutate("/auth/logout", "POST")
      resetToken()
      window.location.hash = "/"
      document.title = "OUC 教务管理系统"
      setIdentity(null)
    } catch (failure) { setError(message(failure)) }
    finally { setBusy(false) }
  }
  const allowed = current === paths[role] || current.startsWith(paths[role] + "/")
  return <div className="shell">
    <a className="skip" href="#main" onClick={event => {
      event.preventDefault()
      document.getElementById("main")?.focus()
    }}>跳到主要内容</a>
    <aside className="sidebar">
      <div className="sidebar-brand"><b>OUC</b><span>教务管理系统</span></div>
      <nav aria-label={labelRoles[role] + "导航"}>
        {links[role].map(([href, label, Icon]) => <a href={"#" + href} key={href}
          aria-current={current === href || current.startsWith(href + "/") && href !== paths[role]
            || href === "/teacher" && current.startsWith("/teacher/courses") ? "page" : undefined}>
          <Icon size={17} aria-hidden="true" />{label}</a>)}
      </nav>
      <footer>课程演示 · 非学校官方服务</footer>
    </aside>
    <div className="workspace">
      <header className="topbar">
        <p>{labelRoles[role]}工作台</p>
        <div className="identity">
          {identity.roles.length > 1 ? <label><span className="sr-only">切换角色</span>
            <select value={role} disabled={busy} onChange={event => void change(event.target.value as Role)}>
              {identity.roles.map(option => <option key={option} value={option}>{labelRoles[option]}</option>)}
            </select></label> : null}
          <a className="plain" href="#/account" aria-current={current === "/account" ? "page" : undefined}>
            <UserRound size={16} aria-hidden="true" />{identity.username}</a>
          <button className="secondary" onClick={logout} disabled={busy}>退出</button>
        </div>
      </header>
      <main className="content" id="main" tabIndex={-1}>
        {error ? <Status error={error} /> : null}
        <Suspense fallback={<Status />}>
          {current === "/account" ? <AccountPage identity={identity} saved={setIdentity} />
            : allowed ? role === "ADMIN" ? <AdminPage route={current} /> : <RolePages role={role} route={current} />
            : <Heading title="当前角色无法访问此页面" action={<a className="secondary" href={"#" + paths[role]}>返回工作台</a>} />}
        </Suspense>
      </main>
    </div>
  </div>
}
