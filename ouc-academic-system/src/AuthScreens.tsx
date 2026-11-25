import { useState } from "react"
import type { FormEvent } from "react"
import { api, message, mutate, resetToken } from "./api"
import type { Identity } from "./api"
import { Heading, Status } from "./view"

type Enrollment = { secret: string; qrImage: string }
type AuthProps = { identity: Identity | null; setIdentity: (identity: Identity | null) => void; expired: boolean }

export function AuthScreens({ identity, setIdentity, expired }: AuthProps) {
  const [enrollment, setEnrollment] = useState<Enrollment>()
  const [error, setError] = useState("")
  const [busy, setBusy] = useState(false)
  const state = identity?.state
  const enrolling = state === "TOTP_ENROLLMENT_REQUIRED"
  const verifying = state === "MFA_REQUIRED"
  const title = state === "PASSWORD_CHANGE_REQUIRED" ? "首次修改密码" : enrolling ? "绑定验证器" : verifying ? "验证管理员身份" : "登录"
  const [showPassword, setShowPassword] = useState(false)

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    const values = new FormData(form)
    const current = String(values.get("currentPassword") ?? "")
    const next = String(values.get("newPassword") ?? "")
    if (state === "PASSWORD_CHANGE_REQUIRED" && next !== String(values.get("confirmation") ?? "")) {
      setError("两次输入的新密码不一致。")
      return
    }
    setBusy(true)
    setError("")
    try {
      if (!state) {
        let signedIn: Identity
        try {
          signedIn = await mutate<Identity>("/auth/login", "POST", {
            username: values.get("username"), password: values.get("password"),
          })
        } finally { resetToken() }
        setIdentity(signedIn)
      } else if (state === "PASSWORD_CHANGE_REQUIRED") {
        await mutate("/auth/password/change", "POST", { currentPassword: current, newPassword: next })
        resetToken()
        setIdentity(await api<Identity>("/auth/me"))
      } else {
        const next = await mutate<Identity>(enrolling ? "/auth/totp/verify-enrollment" : "/auth/mfa/verify", "POST",
          { code: values.get("code") })
        resetToken()
        setEnrollment(undefined)
        setIdentity(next)
      }
    } catch (failure) { setError(message(failure)) }
    finally {
      setBusy(false)
      for (const field of form.querySelectorAll<HTMLInputElement>('input[data-secret="true"]')) field.value = ""
    }
  }

  async function reveal() {
    setBusy(true)
    setError("")
    try { setEnrollment(await mutate<Enrollment>("/auth/totp/enroll", "POST")) }
    catch (failure) { setError(message(failure)) }
    finally { setBusy(false) }
  }

  async function cancel() {
    setBusy(true)
    try {
      await mutate("/auth/logout", "POST")
      resetToken()
      setIdentity(null)
    } catch (failure) { setError(message(failure)) }
    finally { setBusy(false) }
  }

  return <main className="auth-layout">
    <aside className="auth-brand">
      <div className="wordmark" aria-hidden="true">OUC</div>
      <div className="brand-rule" aria-hidden="true" />
      <h1>教务管理系统</h1>
      <p>数据库系统课程演示 · 非学校官方服务</p>
    </aside>
    <section className="auth-content" aria-labelledby="auth-title">
      <h2 id="auth-title">{title}</h2>
      {expired && !identity ? <Status>会话已结束，请重新登录。</Status> : null}
      {error ? <Status error={error} /> : null}
      {!state ? <p className="muted">请使用管理者分配的账号。</p> : null}
      {state === "PASSWORD_CHANGE_REQUIRED" ? <p className="muted">请更换临时密码，再继续进入系统。</p> : null}
      {verifying ? <p className="muted">输入验证器中当前显示的 6 位验证码。</p> : null}
      {enrolling ? <p className="muted">用验证器扫描二维码，或将密钥手动添加到验证器。</p> : null}
      {enrolling && !enrollment ? <button className="primary" onClick={reveal} disabled={busy}>生成绑定二维码</button> : null}
      {enrollment ? <div className="enrollment">
        <img src={enrollment.qrImage} alt="用于绑定动态验证码的二维码" width="156" height="156" />
        <details><summary>查看手动设置密钥</summary><code>{enrollment.secret}</code></details>
      </div> : null}
      {!enrolling || enrollment ? <form className="form-stack" onSubmit={submit}>
        {!state ? <>
          <label>账号<input name="username" autoComplete="username" required maxLength={64} spellCheck={false} /></label>
          <label>密码<input name="password" data-secret="true" type={showPassword ? "text" : "password"}
            autoComplete="current-password" required maxLength={256} /></label>
          <label className="check"><input type="checkbox" checked={showPassword}
            onChange={event => setShowPassword(event.target.checked)} />显示密码</label>
        </> : null}
        {state === "PASSWORD_CHANGE_REQUIRED" ? <PasswordFields /> : null}
        {enrolling || verifying ? <label>动态验证码<input name="code" data-secret="true" inputMode="numeric"
          autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6} required /></label> : null}
        <button className="primary" type="submit" disabled={busy}>
          {busy ? "正在提交…" : !state ? "登录" : enrolling ? "确认绑定" : verifying ? "验证并继续" : "保存新密码"}
        </button>
      </form> : null}
      {identity ? <button className="plain back" type="button" onClick={cancel} disabled={busy}>返回登录</button> : null}
    </section>
  </main>
}

function PasswordFields() {
  return <>
    <label>当前密码<input name="currentPassword" type="password" autoComplete="current-password"
      data-secret="true" required maxLength={256} /></label>
    <label>新密码<input name="newPassword" type="password" autoComplete="new-password"
      data-secret="true" required minLength={15} maxLength={256} /></label>
    <label>确认新密码<input name="confirmation" type="password" autoComplete="new-password"
      data-secret="true" required minLength={15} maxLength={256} /></label>
  </>
}

export function AccountPage({ identity, saved }: { identity: Identity; saved: (next: Identity) => void }) {
  const [error, setError] = useState("")
  const [success, setSuccess] = useState(false)
  const [busy, setBusy] = useState(false)
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    const values = new FormData(form)
    setError("")
    setSuccess(false)
    if (values.get("newPassword") !== values.get("confirmation")) { setError("两次输入的新密码不一致。"); return }
    setBusy(true)
    try {
      await mutate("/auth/password/change", "POST", {
        currentPassword: values.get("currentPassword"), newPassword: values.get("newPassword"),
      })
      resetToken()
      saved(await api<Identity>("/auth/me"))
      setSuccess(true)
    } catch (failure) { setError(message(failure)) }
    finally { form.reset(); setBusy(false) }
  }
  return <>
    <Heading title="我的账号" description={identity.username ?? undefined} />
    <section className="panel account-panel" aria-labelledby="account-title">
      <h2 id="account-title">修改密码</h2>
      <p className="muted">保存后，其他已登录的会话需要重新登录。</p>
      {error ? <Status error={error} /> : null}
      {success ? <Status>新密码已保存。</Status> : null}
      <form className="form-stack" onSubmit={submit}><PasswordFields />
        <button className="primary" disabled={busy}>{busy ? "正在保存…" : "保存新密码"}</button>
      </form>
    </section>
  </>
}
