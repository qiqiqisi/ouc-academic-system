import { useState } from "react"
import { apiUrl } from "./api"
import type { Page, Row } from "./api"
import { chinaDateTime } from "./EnrollmentPages"
import { TermSelect, useTerms } from "./SemesterPages"
import { Action, Grid, Heading, Modal, Status, dateTime, text, useResource } from "./view"
import type { Column } from "./view"

const noticeTypes = { NOTICE: "教务通知", ENROLLMENT: "选课通知", SPORTS: "校运会", PUBLIC: "公示", AWARD: "评奖评优" }
const awardTypes = { SCHOLARSHIP: "奖学金", AID: "助学金", HONOR: "荣誉评优" }
const outcomes: Record<string, string> = { PENDING: "待审核", APPROVED: "已通过", REJECTED: "未通过" }
const date = (field: string, name: string): Column => ({
  field, name, render: row => row[field] ? dateTime.format(new Date(text(row, field))) : "—",
})
const decisionColumn: Column = {
  field: "status", name: "状态", render: row => <span className={row.status === "APPROVED" ? "state active" :
    row.status === "REJECTED" ? "state problem" : "state"}>{outcomes[text(row, "status")]}</span>,
}
const reviewColumns: Column[] = [decisionColumn, date("submittedAt", "提交时间"), { field: "reviewNote", name: "审核意见" }]

function Category({ options, name, defaultValue }: { options: Record<string, string>; name: string; defaultValue: string }) {
  return <label>类别<select name={name} defaultValue={defaultValue}>
    {Object.entries(options).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
  </select></label>
}

export function NoticeBoard({ admin = false }: { admin?: boolean }) {
  const [filter, setFilter] = useState("")
  const [dialog, setDialog] = useState<{ row: Row; edit: boolean }>()
  const [revision, setRevision] = useState(0)
  const [notice, setNotice] = useState("")
  return <>
    <Heading title="通告栏" description="查看教务通知、校园活动、评奖评优和公示。"
      action={admin ? <button className="primary" onClick={() => setDialog({ row: {}, edit: true })}>新建通告</button> : undefined} />
    {notice ? <Status>{notice}</Status> : null}
    <Grid key={filter} endpoint={admin ? "/admin/notices" : "/campus/notices"} filter={"category=" + filter}
      columns={[
        { field: "category", name: "类别", render: row => <span className="state">{noticeTypes[row.category as keyof typeof noticeTypes]}</span> },
        { field: "title", name: "标题", render: row => <button className="row-button notice-title"
          onClick={() => setDialog({ row, edit: false })}>{text(row, "title")}</button> },
        date("publishedAt", "发布时间"),
        ...(admin ? [{ field: "visible", name: "可见性", render: (row: Row) => row.visible ? "已发布" : "已隐藏" }] : []),
      ]} keyOf={row => text(row, "noticeId")} revision={revision} initialOrder="desc" searchLabel="搜索通知标题或正文"
      filterControls={<label>类别<select value={filter} onChange={event => setFilter(event.target.value)}>
        <option value="">全部类别</option>{Object.entries(noticeTypes).map(([value, label]) =>
          <option key={value} value={value}>{label}</option>)}
      </select></label>}
      actions={admin ? row => <button className="row-button" onClick={() => setDialog({ row, edit: true })}>编辑</button> : undefined} />
    {dialog ? <Modal title={dialog.edit ? dialog.row.noticeId ? "编辑通告" : "新建通告" : text(dialog.row, "title")}
      close={() => setDialog(undefined)}>
      {dialog.edit ? <Action action={"/admin/notices" + (dialog.row.noticeId ? "/" + dialog.row.noticeId : "")}
        method={dialog.row.noticeId ? "PUT" : "POST"} button="保存通告"
        payload={form => ({ ...Object.fromEntries(form), visible: form.has("visible") })}
        success="通告已保存。" saved={note => { setDialog(undefined); setRevision(value => value + 1); setNotice(note) }}>
        <Category options={noticeTypes} name="category" defaultValue={text(dialog.row, "category") || "NOTICE"} />
        <label>标题<input name="title" maxLength={120} defaultValue={text(dialog.row, "title")} required /></label>
        <label>正文<textarea name="body" rows={7} maxLength={6000} defaultValue={text(dialog.row, "body")} required /></label>
        <label className="check"><input type="checkbox" name="visible" defaultChecked={dialog.row.visible !== false} />发布到通告栏</label>
      </Action> : <article className="notice-content">
        <p className="muted">{dateTime.format(new Date(text(dialog.row, "publishedAt")))}</p>
        <p className="long-copy">{text(dialog.row, "body")}</p>
      </article>}
    </Modal> : null}
  </>
}

export function ProfileEditor({ role }: { role: "teacher" | "student" }) {
  const [show, setShow] = useState(false)
  const [revision, setRevision] = useState(0)
  const [notice, setNotice] = useState("")
  const profile = useResource<Row>("/" + role + "/me", revision)
  const requests = useResource<Page>("/campus/profile-requests?size=1", revision)
  const person = profile?.value
  const pending = requests?.value?.items[0]?.status === "PENDING"
  const name = person ? text(person, role === "teacher" ? "tname" : "sname") : ""
  return <>
    <Heading title="我的资料" action={<button className="primary" disabled={!person || !requests?.value || pending}
      onClick={() => setShow(true)}>申请修改资料</button>} />
    {notice ? <Status>{notice}</Status> : null}
    {pending ? <Status>资料修改正在审核，审核通过后更新此处。</Status> : null}
    {person ? <section className="panel person-card">
      {person.hasPhoto ? <img src={apiUrl("/campus/profile-photo?v=" + revision)} width={112} height={112} alt="本人审核通过的资料照片" />
        : <div className="person-placeholder" aria-hidden="true">{name.slice(0, 1)}</div>}
      <div className="person-details"><h2>{name}</h2>
        <dl>
          <div><dt>{role === "teacher" ? "教师编号" : "学号"}</dt><dd>{text(person, role === "teacher" ? "teacherId" : "sno")}</dd></div>
          <div><dt>学院</dt><dd>{text(person, role === "teacher" ? "tdept" : "sdept")}</dd></div>
          {role === "student" ? <><div><dt>性别</dt><dd>{person.ssex === 0 ? "男" : "女"}</dd></div>
            <div><dt>年龄</dt><dd>{text(person, "sage")}</dd></div></> : null}
          <div><dt>籍贯</dt><dd>{text(person, "hometown") || "未填写"}</dd></div>
          <div><dt>获奖经历</dt><dd className="long-copy">{text(person, "honors") || "未填写"}</dd></div>
        </dl>
      </div>
    </section> : <Status error={profile?.error} />}
    {requests?.error ? <Status error={requests.error} /> : null}
    <h2 className="section-title">修改申请记录</h2>
    <Grid endpoint="/campus/profile-requests" columns={[{ field: "proposedName", name: "申请姓名" }, ...reviewColumns]}
      keyOf={row => text(row, "requestId")} revision={revision} initialOrder="desc" empty="暂无资料修改申请。" />
    {show && person ? <Modal title="申请修改资料" close={() => setShow(false)}>
      <ProfileForm name={name} row={person} saved={note => {
        setShow(false); setNotice(note); setRevision(value => value + 1)
      }} />
    </Modal> : null}
  </>
}

function ProfileForm({ name, row, saved }: { name: string; row: Row; saved: (note: string) => void }) {
  const [photoAction, setPhotoAction] = useState("KEEP")
  return <Action action="/campus/profile-requests" method="POST" button="提交审核" saved={saved} success="资料修改已提交审核。"
    payload={async form => {
      const fields = { name: form.get("name"), hometown: form.get("hometown"), honors: form.get("honors"), photoAction,
        ...(row.sno ? { sex: Number(form.get("sex")), age: Number(form.get("age")) } : {}) }
      if (photoAction !== "REPLACE") return fields
      const file = form.get("photo")
      if (!(file instanceof File) || !file.size || file.size > 1024 * 1024) throw new Error("请选择不超过 1 MB 的 JPEG 或 PNG。")
      const base64 = await new Promise<string>((resolve, reject) => {
        const reader = new FileReader()
        reader.onload = () => resolve(String(reader.result).split(",")[1])
        reader.onerror = () => reject(new Error("无法读取照片，请重新选择。"))
        reader.readAsDataURL(file)
      })
      return { ...fields, photo: base64 }
    }}>
    <label>姓名<input name="name" defaultValue={name} maxLength={50} required /></label>
    {row.sno ? <div className="field-pair">
      <label>性别<select name="sex" defaultValue={text(row, "ssex")}><option value="0">男</option><option value="1">女</option></select></label>
      <label>年龄<input name="age" type="number" min={0} max={120} defaultValue={text(row, "sage")} required /></label>
    </div> : null}
    <label>籍贯（选填）<input name="hometown" defaultValue={text(row, "hometown")} maxLength={80} /></label>
    <label>获奖经历（选填）<textarea name="honors" rows={4} defaultValue={text(row, "honors")} maxLength={2000} /></label>
    <p className="muted">申报奖学金或助学金须先通过籍贯与获奖经历审核。没有获奖经历可填「无」。</p>
    <label>照片（选填）<select value={photoAction} onChange={event => setPhotoAction(event.target.value)}>
      <option value="KEEP">保留当前状态</option><option value="REPLACE">上传照片</option>
      {row.hasPhoto ? <option value="REMOVE">移除已上传照片</option> : null}
    </select></label>
    {photoAction === "REPLACE" ? <label>选择 JPEG 或 PNG（最多 1 MB）
      <input name="photo" type="file" accept="image/jpeg,image/png" required /></label> : null}
  </Action>
}

function ReviewQueue({ profile = false, admin = true }: { profile?: boolean; admin?: boolean }) {
  const [selected, setSelected] = useState<Row>()
  const [revision, setRevision] = useState(0)
  const [notice, setNotice] = useState("")
  const endpoint = profile ? "/admin/profile-requests" : (admin ? "/admin/award-applications" : "/student/award-applications")
  const id = profile ? "requestId" : "applicationId"
  const columns: Column[] = profile ? [
    { field: "previousName", name: "档案姓名" }, { field: "proposedName", name: "申请姓名" }, ...reviewColumns,
  ] : [{ field: "title", name: "申报项目" }, ...(admin ? [{ field: "sname", name: "学生" }] : []), ...reviewColumns]
  return <>
    {notice ? <Status>{notice}</Status> : null}
    <Grid endpoint={endpoint} columns={columns} keyOf={row => text(row, id)} initialOrder="desc" revision={revision}
      searchLabel={profile ? "搜索姓名或档案编号" : "搜索项目名称"} actions={row =>
        <button className="row-button" onClick={() => setSelected(row)}>{admin && row.status === "PENDING" ? "审核" : "查看详情"}</button>} />
    {selected ? <Modal title={profile ? "资料修改详情" : "申报详情"} close={() => setSelected(undefined)}>
      <div className="review-details">
        <p><strong>{text(selected, profile ? "proposedName" : "title")}</strong> · {outcomes[text(selected, "status")]}</p>
        <dl>
          <dt>籍贯</dt><dd>{text(selected, "hometown") || "未填写"}</dd>
          {profile && selected.sno ? <>
            <dt>性别</dt><dd>{selected.previousSex === 0 ? "男" : "女"} → {selected.proposedSex === 0 ? "男" : "女"}</dd>
            <dt>年龄</dt><dd>{text(selected, "previousAge")} → {text(selected, "proposedAge")}</dd>
          </> : null}
          <dt>获奖经历</dt><dd className="long-copy">{text(selected, "honors") || "未填写"}</dd>
          {profile ? <><dt>照片</dt><dd>{selected.photoAction === "REPLACE" ? "更换照片" : selected.photoAction === "REMOVE" ? "移除照片" : "保留当前照片"}</dd></>
            : <><dt>申请说明</dt><dd className="long-copy">{text(selected, "statement")}</dd></>}
          {selected.reviewNote ? <><dt>审核意见</dt><dd className="long-copy">{text(selected, "reviewNote")}</dd></> : null}
        </dl>
        {profile && selected.hasPhoto ? <img src={apiUrl(endpoint + "/" + text(selected, id) + "/photo")}
          alt="申请上传的资料照片" width={112} height={112} /> : null}
      </div>
      {admin && selected.status === "PENDING" ? <Action action={endpoint + "/" + text(selected, id)} method="PATCH"
        button="提交审核结果" success="审核结果已保存。" payload={form => Object.fromEntries(form)}
        saved={note => { setSelected(undefined); setRevision(value => value + 1); setNotice(note) }}>
        <label>审核结果<select name="status" defaultValue="" required><option value="" disabled>请选择</option>
          <option value="APPROVED">同意</option><option value="REJECTED">拒绝</option></select></label>
        <label>审核意见（选填）<textarea name="note" rows={3} maxLength={500} /></label>
      </Action> : null}
    </Modal> : null}
  </>
}

export function ProfileReviewPage() {
  return <><Heading title="资料审核" /><ReviewQueue profile /></>
}

export function AwardPage({ admin, history }: { admin: boolean; history: boolean }) {
  if (history) return <>
    <Heading title={admin ? "评奖申请审核" : "我的评奖申请"} action={<a className="secondary"
      href={admin ? "#/admin/awards" : "#/student/awards"}>返回评奖评优</a>} />
    <ReviewQueue admin={admin} />
  </>
  return <AwardRounds admin={admin} />
}

function AwardRounds({ admin }: { admin: boolean }) {
  const [dialog, setDialog] = useState<{ row: Row; mode: "edit" | "apply" | "read" }>()
  const [notice, setNotice] = useState("")
  const [revision, setRevision] = useState(0)
  const terms = useTerms()
  const saved = (note: string) => { setDialog(undefined); setNotice(note); setRevision(value => value + 1) }
  const links = admin ? "#/admin/awards/requests" : "#/student/awards/requests"
  const regularTerms = (terms?.value?.items ?? []).filter(row => !row.archived)
  return <>
    <Heading title="评奖评优" description="查看奖学金、助学金和荣誉评优项目及申报时间。"
      action={<div className="inline-actions"><a className="secondary" href={links}>{admin ? "审核申请" : "我的评奖申请"}</a>
        {admin ? <button className="primary" disabled={!regularTerms.length} onClick={() =>
          setDialog({ row: {}, mode: "edit" })}>新建申报项目</button> : null}</div>} />
    {terms?.error && admin ? <Status error={terms.error} /> : null}
    {admin && terms?.value && !regularTerms.length ? <Status><a href="#/admin/terms">请先新增学期</a></Status> : null}
    {notice ? <Status>{notice}</Status> : null}
    <Grid endpoint="/campus/award-rounds" initialOrder="desc" revision={revision} keyOf={row => text(row, "roundId")}
      columns={[{ field: "termName", name: "学期" }, { field: "title", name: "项目" },
        { field: "category", name: "类型", render: row => awardTypes[row.category as keyof typeof awardTypes] },
        date("opensAt", "开始时间"), date("closesAt", "截止时间"),
        { field: "isOpen", name: "状态", render: row => row.isOpen ? "申报中" : row.closed ? "已关闭" :
          Date.parse(text(row, "opensAt")) > Date.now() ? "尚未开始" : "已截止" }]}
      searchLabel="搜索项目或学期"
      actions={row => <div className="inline-actions">
        <button className="row-button" onClick={() => setDialog({ row, mode: "read" })}>查看说明</button>
        {admin ? <button className="row-button" onClick={() => setDialog({ row, mode: "edit" })}>编辑</button>
          : row.isOpen ? <button className="row-button" onClick={() => setDialog({ row, mode: "apply" })}>申报</button> : null}
      </div>} />
    {dialog ? <Modal title={dialog.mode === "edit" ? dialog.row.roundId ? "编辑申报项目" : "新建申报项目" : text(dialog.row, "title")}
      close={() => setDialog(undefined)}>
      {dialog.mode === "read" ? <p className="notice-content long-copy">{text(dialog.row, "description")}</p> : null}
      {dialog.mode === "apply" ? <Action action="/student/award-applications" method="POST"
        payload={form => ({ roundId: dialog.row.roundId, statement: form.get("statement") })}
        button="提交申报" success="已提交申报，可在「我的评奖申请」查看结果。" saved={saved}>
        <p className="long-copy">{text(dialog.row, "description")}</p>
        <label>申请说明<textarea name="statement" rows={5} maxLength={2000} required /></label>
      </Action> : null}
      {dialog.mode === "edit" ? <Action action={"/admin/award-rounds" + (dialog.row.roundId ? "/" + dialog.row.roundId : "")}
        method={dialog.row.roundId ? "PUT" : "POST"} button="保存申报项目" success="申报项目已保存。" saved={saved}
        payload={form => ({ ...Object.fromEntries(form), closed: form.has("closed"),
          opensAt: new Date(String(form.get("opensAt")) + "+08:00").toISOString(),
          closesAt: new Date(String(form.get("closesAt")) + "+08:00").toISOString() })}>
        <TermSelect terms={regularTerms} name="termId" defaultValue={text(dialog.row, "termId")} />
        <Category options={awardTypes} name="category" defaultValue={text(dialog.row, "category") || "SCHOLARSHIP"} />
        <label>项目名称<input name="title" maxLength={120} defaultValue={text(dialog.row, "title")} required /></label>
        <label>申报说明<textarea name="description" rows={5} maxLength={3000} defaultValue={text(dialog.row, "description")} required /></label>
        <div className="field-pair">
          <label>开始（北京时间）<input name="opensAt" type="datetime-local" defaultValue={chinaDateTime(text(dialog.row, "opensAt"))} required /></label>
          <label>截止（北京时间）<input name="closesAt" type="datetime-local" defaultValue={chinaDateTime(text(dialog.row, "closesAt"))} required /></label>
        </div>
        <label className="check"><input type="checkbox" name="closed" defaultChecked={Boolean(dialog.row.closed)} />关闭申报</label>
      </Action> : null}
    </Modal> : null}
  </>
}
