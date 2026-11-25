import { useState } from "react"
import type { Role, Row } from "./api"
import { Action, Modal, Status, labelRoles, text, useResource } from "./view"
import { GradeForm } from "./EnrollmentPages"
import { Lookup, MultiLookup } from "./Lookup"
import type { Option } from "./Lookup"

export type Entity = "students" | "teachers" | "classes" | "departments" | "courses" | "enrollments" | "accounts" | "audit-logs"
export type DialogState = { mode: "create" | "edit" | "delete" | "grade" | "account"; row?: Row }
const ids: Partial<Record<Entity, string>> = { students: "sno", teachers: "teacherId", classes: "classId", departments: "departmentId", courses: "cno", accounts: "accountId" }
const names: Partial<Record<Entity, string>> = { students: "sname", teachers: "tname", classes: "className", departments: "name", courses: "cname", accounts: "username" }

export function AdminDialog({ entity, noun, state, close, saved }: {
  entity: Entity; noun: string; state: DialogState; close: () => void; saved: (message: string) => void
}) {
  const { mode } = state
  const row = state.row ?? {}
  const base = "/admin/" + entity
  const id = entity === "enrollments" ? text(row, "sno") + "/" + text(row, "offeringId") : text(row, ids[entity] ?? "")
  const subject = entity === "enrollments" ? text(row, "sname") + " · " + text(row, "cname") : text(row, names[entity] ?? "")
  const title = mode === "account" ? "管理账号"
    : mode === "grade" ? "录入或修改成绩" : mode === "create" ? "新增" + noun
    : mode === "edit" ? "编辑" + noun : (entity === "enrollments" ? "移除选课" : "删除" + noun)
  return <Modal title={title} close={close}>
    {subject ? <p className="dialog-subject">{subject}</p> : null}
    {mode === "delete" ? <Action action={base + "/" + id} method="DELETE" saved={saved}
      success={entity === "enrollments" ? "选课已移除。" : "记录已删除。"}
      button={entity === "enrollments" ? "确认移除" : "确认删除"} destructive>
      <p>{entity === "enrollments" ? "移除选课也会删除该条成绩，请确认后继续。" : "删除后无法从系统中恢复这条记录。"}</p>
    </Action> : mode === "grade" ? <GradeForm endpoint={base + "/" + id} row={row} saved={saved} />

      : mode === "account" ? <AccountActions row={row} saved={saved} />
      : <LoadEntityForm entity={entity} action={mode === "edit" ? base + "/" + id : base}
        editing={mode === "edit"} row={row} saved={saved} />}
  </Modal>
}

type EntityFormProps = {
  entity: Entity; action: string; editing: boolean; row: Row; saved: (message: string) => void
}

function LoadEntityForm(props: EntityFormProps) {
  const loadDepartments = props.entity === "courses" && props.editing
  const detail = useResource<Row>(loadDepartments ? props.action : "")
  if (loadDepartments && !detail?.value) return <Status error={detail?.error} />
  return <EntityForm {...props} row={detail?.value ?? props.row} />
}

function EntityForm({ entity, action, editing, row, saved }: EntityFormProps) {
  const [existing, setExisting] = useState(false)
  const [departments, setDepartments] = useState<Option[]>(() => (row.departmentChoices as Option[] | undefined) ?? [])
  const input = (name: string, label: string, max: number) => <label>{label}
    <input name={name} defaultValue={text(row, name)} maxLength={max} required /></label>
  const nineDigits = (name: string, label: string) => <label>{label}<input name={name} inputMode="numeric"
    pattern="[1-9][0-9]{8}" maxLength={9} title="请输入 9 位数字" required /></label>
  const option = (id: string, field: string): Option | undefined =>
    row[id] ? { id: text(row, id), label: text(row, field) || text(row, id) } : undefined
  function payload(data: FormData) {
    const value = (key: string) => String(data.get(key) ?? "")
    const id = (key: string, label: string) => {
      const found = value(key)
      if (!found) throw new Error("请选择" + label + "。")
      return found
    }
    const account = () => existing ? { existingAccountId: id("existingAccountId", "已有账号") }
      : { username: value("username"), temporaryPassword: value("temporaryPassword") }
    switch (entity) {
      case "students": return { sno: value("sno"), sname: value("sname"), ssex: Number(value("ssex")),
        sage: Number(value("sage")), classId: id("classId", "所属班级"), account: editing ? undefined : account() }
      case "teachers": return { tname: value("tname"), departmentId: id("departmentId", "学院"), account: editing ? undefined : account() }
      case "classes": return { className: value("className"), enrollmentYear: Number(value("enrollmentYear")), departmentId: id("departmentId", "学院") }
      case "departments": return { name: value("name") }
      case "courses": {
        if (!departments.length) throw new Error("请选择课程所属学院。")
        return { cno: value("cno"), cname: value("cname"), ccredit: Number(value("ccredit")), cpno: value("cpno") || null,
          departmentIds: departments.map(department => department.id) }
      }
      case "accounts": return { ...account(), roles: data.has("grantAdmin") ? ["ADMIN"] : [] }
      default: throw new Error("未知表单。")
    }
  }
  const profile = entity === "students" || entity === "teachers"
  return <Action action={action} method={editing ? "PUT" : "POST"} saved={saved} success={editing ? "修改已保存。" : "新增成功。"} payload={payload}>
    {entity === "students" ? <>
      {!editing ? nineDigits("sno", "学号") : null}{input("sname", "姓名", 50)}
      <div className="field-pair"><label>性别<select name="ssex" defaultValue={text(row, "ssex") || "0"}>
        <option value="0">男</option><option value="1">女</option></select></label>
        <label>年龄<input name="sage" type="number" min="0" max="120" defaultValue={text(row, "sage")} required /></label></div>
      <Lookup kind="classes" label="所属班级" name="classId" initial={option("classId", "className")} required />
    </> : null}
    {entity === "teachers" ? <>{input("tname", "姓名", 50)}<Lookup kind="departments" label="学院" name="departmentId" initial={option("departmentId", "tdept")} required /></> : null}
    {entity === "departments" ? input("name", "学院名称", 50) : null}
    {entity === "classes" ? <>{input("className", "班级名称", 80)}
      <Lookup kind="departments" label="学院" name="departmentId" initial={option("departmentId", "departmentName")} required />
      <label>入学年份<input name="enrollmentYear" type="number" min="1900" max="2100" step="1"
        defaultValue={text(row, "enrollmentYear") || new Date().getFullYear()} required /></label></> : null}
    {entity === "courses" ? <>
      {!editing ? nineDigits("cno", "课程号") : null}{input("cname", "课程名称", 100)}
      <label>学分<input name="ccredit" type="number" min="0.1" max="99.9" step="0.1" defaultValue={text(row, "ccredit")} required /></label>
      <Lookup kind="courses" label="先修课程（可选）" name="cpno" initial={option("cpno", "prerequisiteName")} skipId={text(row, "cno")} />
      <MultiLookup kind="departments" label="添加课程所属学院" options={departments} change={setDepartments} limit={20} />
    </> : null}
    {profile && !editing ? <label>登录账号<select value={existing ? "existing" : "new"}
      onChange={event => setExisting(event.target.value === "existing")}>
      <option value="new">同时创建新账号</option><option value="existing">绑定已有空闲账号</option></select></label> : null}
    {(profile && !editing || entity === "accounts") ? existing
      ? <Lookup kind="accounts" label="已有空闲账号" name="existingAccountId" required freeAccount />
      : <><label>账号<input name="username" autoComplete="off" minLength={3} maxLength={64}
          pattern="[A-Za-z0-9][A-Za-z0-9._\-]{2,63}" required /></label><TemporaryPassword /></> : null}
    {entity === "accounts" ? <label className="check"><input type="checkbox" name="grantAdmin" />分配管理者角色</label> : null}
  </Action>
}

function TemporaryPassword({ admin = false }: { admin?: boolean }) {
  return <label>临时密码<input name="temporaryPassword" type="password" autoComplete="new-password"
    minLength={admin ? 16 : 15} maxLength={256} required />
    <small>至少 {admin ? 16 : 15} 位，账号首次登录后须修改。</small></label>
}

function AccountActions({ row, saved }: { row: Row; saved: (message: string) => void }) {
  const [tab, setTab] = useState("roles")
  const [kind, setKind] = useState("STUDENT")
  const root = "/admin/accounts/" + text(row, "accountId")
  const hasProfile = row.profileKind === "STUDENT" || row.profileKind === "TEACHER"
  const isActive = row.status === "ACTIVE"
  const granted = row.roles as Role[]
  const tabs = { roles: "角色", profile: "档案", reset: "重置密码", status: isActive ? "停用账号" : "启用账号" } as const
  return <>
    <div className="segmented" aria-label="账号操作">{Object.entries(tabs).map(([value, label]) =>
      <button key={value} type="button" className="secondary" aria-pressed={tab === value}
        onClick={() => setTab(value)}>{label}</button>)}</div>
    {tab === "roles" ? <Action key={tab} action={root + "/roles"} method="PUT"
      payload={form => ({ roles: form.getAll("roles") })} saved={saved} success="角色已保存。">
      {(["ADMIN", "TEACHER", "STUDENT"] as const).filter(role => role === "ADMIN" || role === row.profileKind).map(role =>
        <label key={role} className="check"><input type="checkbox" name="roles" value={role} defaultChecked={granted.includes(role)} />
          {labelRoles[role]}</label>)}
    </Action> : null}
    {tab === "profile" ? <Action key={tab} action={root + "/profile"} method="PUT" saved={saved} success="档案绑定已更新。"
      payload={form => {
        const field = hasProfile ? "replacementAccountId" : "profileId"
        const value = form.get(field)
        if (!value) throw new Error("请先选择记录。")
        return { kind: hasProfile ? "NONE" : kind, [field]: value }
      }}>
      {hasProfile ? <><p>把 {text(row, "profileName")} 的档案转给另一空闲账号。学生成绩和教师班级关系会随档案保留。</p>
        <Lookup kind="accounts" label="接收档案的账号" name="replacementAccountId" required freeAccount /></> : <>
        <label>档案类型<select value={kind} onChange={event => setKind(event.target.value)}>
          <option value="STUDENT">学生</option><option value="TEACHER">教师</option></select></label>
        <p className="muted">将所选档案从当前账号转到这个账号。</p>
        <Lookup key={kind} kind={kind === "STUDENT" ? "students" : "teachers"} label="要接收的档案" name="profileId" required />
      </>}
    </Action> : null}
    {tab === "reset" ? <Action key={tab} action={root + "/reset-password"} method="POST"
      payload={form => ({ temporaryPassword: form.get("temporaryPassword") })} saved={saved} success="密码已重置。"
      button="确认重置"><TemporaryPassword admin={granted.includes("ADMIN")} /></Action> : null}
    {tab === "status" ? <Action key={tab} action={root + "/status"} method="PATCH" destructive={isActive}
      payload={() => ({ status: isActive ? "DISABLED" : "ACTIVE" })} saved={saved} success="账号状态已更新。"
      button={isActive ? "确认停用" : "确认启用"}><p>{isActive ? "停用后该账号无法登录，已登录会话也会失效。" : "启用后，该账号可以再次登录。"}</p></Action> : null}
  </>
}
