import { useEffect, useLayoutEffect, useRef, useState, useSyncExternalStore } from "react"
import type { FormEvent, ReactNode } from "react"
import { api, message, mutate } from "./api"
import type { Page, Row } from "./api"

const subscribe = (notify: () => void) => {
  window.addEventListener("hashchange", notify)
  return () => window.removeEventListener("hashchange", notify)
}
export function useRoute() {
  return useSyncExternalStore(subscribe, () => window.location.hash.slice(1) || "/")
}

export function useResource<T>(path: string, revision = 0) {
  const key = path + "@" + revision
  const [loaded, setLoaded] = useState<{ key: string; value?: T; error?: string }>()
  useEffect(() => {
    if (!path) return
    const request = new AbortController()
    api<T>(path, request.signal).then(value => {
      if (!request.signal.aborted) setLoaded({ key, value })
    }, error => {
      if (!request.signal.aborted) setLoaded({ key, error: message(error) })
    })
    return () => request.abort()
  }, [key, path])
  return path && loaded?.key === key ? loaded : undefined
}

export function Status({ error, children }: { error?: string; children?: ReactNode }) {
  return error ? <p className="status error" role="alert">{error}</p>
    : <p className="status" role="status">{children ?? "正在加载…"}</p>
}

export const labelRoles = { ADMIN: "管理者", TEACHER: "教师", STUDENT: "学生" } as const
export const text = (row: Row, field: string) => String(row[field] ?? "")
export const grade = (value: Row[string]) => value === null ? "未录入" : String(value)
export const dateTime = new Intl.DateTimeFormat("zh-CN", {
  dateStyle: "short", timeStyle: "short", timeZone: "Asia/Shanghai",
})

export type Column = {
  field: string
  name: string
  sortable?: boolean
  numeric?: boolean
  render?: (row: Row) => ReactNode
}
type GridProps = {
  endpoint: string
  columns: Column[]
  keyOf: (row: Row, index: number) => string
  actions?: (row: Row) => ReactNode
  searchLabel?: string
  empty?: string
  revision?: number
  filter?: string
  filterControls?: ReactNode
  initialOrder?: "asc" | "desc"
}
export function Grid({ endpoint, columns, keyOf, actions, searchLabel, empty, revision, filter, filterControls,
  initialOrder = "asc" }: GridProps) {
  const [query, setQuery] = useState({ page: 0, search: "", sort: "", direction: initialOrder })
  const [draft, setDraft] = useState("")
  const [retry, setRetry] = useState(0)
  const params = new URLSearchParams({ ...query, page: String(query.page), size: "12" })
  for (const [key, value] of new URLSearchParams(filter)) params.set(key, value)
  const result = useResource<Page>(`${endpoint}?${params}`, (revision ?? 0) * 1000 + retry)
  const page = result?.value
  const pages = Math.max(1, Math.ceil((page?.total ?? 0) / 12))
  function search(event: FormEvent) {
    event.preventDefault()
    setQuery(current => ({ ...current, page: 0, search: draft.trim() }))
  }
  return <section className="grid-panel">
    {searchLabel || filterControls ? <div className="toolbar">
      {searchLabel ? <form className="search-form" role="search" onSubmit={search}>
        <label className="sr-only" htmlFor="table-search">{searchLabel}</label>
        <input id="table-search" type="search" placeholder={searchLabel} maxLength={100} value={draft}
          onChange={event => setDraft(event.target.value)} />
        <button className="secondary" type="submit">搜索</button>
        <button className="plain" type="button" disabled={!draft && !query.search} onClick={() => {
          setDraft(""); setQuery(current => ({ ...current, page: 0, search: "" }))
        }}>清除</button>
      </form> : null}
      {filterControls}
    </div> : null}
    {page && page.items.length ? <div className="table-scroll" tabIndex={0} role="region" aria-label="数据表">
      <table>
        <thead><tr>{columns.map(col => <th key={col.field} scope="col" className={col.numeric ? "numeric" : undefined}
          aria-sort={query.sort !== col.field ? undefined : query.direction === "asc" ? "ascending" : "descending"}>
          {col.sortable ? <button type="button" className="sort" onClick={() => setQuery(current => ({
            ...current, page: 0, sort: col.field, direction: current.sort === col.field && current.direction === "asc" ? "desc" : "asc",
          }))}>{col.name}<span aria-hidden="true">{query.sort === col.field ? query.direction === "asc" ? " ↑" : " ↓" : " ↕"}</span></button> : col.name}
        </th>)}{actions ? <th scope="col">操作</th> : null}</tr></thead>
        <tbody>{page.items.map((row, index) => <tr key={keyOf(row, index)}>
          {columns.map(col => <td key={col.field} className={col.numeric ? "numeric" : undefined}>
            {col.render ? col.render(row) : String(row[col.field] ?? "—")}
          </td>)}
          {actions ? <td><div className="row-actions">{actions(row)}</div></td> : null}
        </tr>)}</tbody>
      </table>
    </div> : result?.error ? <div className="empty"><Status error={result.error} />
      <button className="secondary" onClick={() => setRetry(value => value + 1)}>重试</button></div>
      : page ? <div className="empty"><Status>{query.search ? "没有符合搜索条件的记录。" : empty ?? "暂无记录。"}</Status></div>
      : <div className="empty"><Status /></div>}
    <div className="pagination">
      <span aria-live="polite">{page ? `共 ${page.total} 条 · 第 ${query.page + 1} / ${pages} 页` : ""}</span>
      <div>
        <button className="secondary" disabled={query.page === 0} onClick={() => setQuery(current => ({
          ...current, page: Math.max(0, Math.min(current.page - 1, pages - 1)),
        }))}>上一页</button>
        <button className="secondary" disabled={!page || query.page + 1 >= pages}
          onClick={() => setQuery(current => ({ ...current, page: current.page + 1 }))}>下一页</button>
      </div>
    </div>
  </section>
}

export function Heading({ title, description, action }: { title: string; description?: string; action?: ReactNode }) {
  return <header className="page-heading">
    <div><h1>{title}</h1>{description ? <p>{description}</p> : null}</div>{action}
  </header>
}

export function Action({ action, method, children, payload, saved, success, button = "保存", destructive, className = "form-stack dialog-form" }: {
  action: string; method: string; children: ReactNode; payload?: (data: FormData) => unknown;
  saved: (message: string) => void; success: string; button?: string; destructive?: boolean; className?: string
}) {
  const [error, setError] = useState("")
  const [busy, setBusy] = useState(false)
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    setError("")
    setBusy(true)
    try {
      const body = await payload?.(new FormData(form))
      await mutate(action, method, body)
      saved(success)
    } catch (failure) { setError(message(failure)) }
    finally {
      for (const input of form.querySelectorAll<HTMLInputElement>('input[type="password"]')) input.value = ""
      setBusy(false)
    }
  }
  return <form className={className} autoComplete="off" onSubmit={submit}>
    {children}
    {error ? <Status error={error} /> : null}
    <div className="form-actions"><button className={destructive ? "danger" : "primary"} disabled={busy}>
      {busy ? "正在提交…" : button}</button></div>
  </form>
}

export function Modal({ title, children, close }: { title: string; children: ReactNode; close: () => void }) {
  const [dialog, setDialog] = useState<HTMLDialogElement | null>(null)
  const trigger = useRef<HTMLElement | null>(null)
  useLayoutEffect(() => {
    if (!dialog || dialog.open) return
    trigger.current = document.activeElement instanceof HTMLElement ? document.activeElement : null
    dialog.showModal()
    return () => { if (dialog.open) dialog.close() }
  }, [dialog])
  function dismiss() {
    if (dialog?.open) dialog.close()
    if (trigger.current?.isConnected) trigger.current.focus()
    close()
  }
  return <dialog ref={setDialog} aria-labelledby="dialog-title" onCancel={event => { event.preventDefault(); dismiss() }}>
    <div className="dialog-head"><h2 id="dialog-title">{title}</h2>
      <button type="button" className="secondary" onClick={dismiss}>关闭</button></div>
    {children}
  </dialog>
}
