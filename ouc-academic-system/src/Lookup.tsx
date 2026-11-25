import { useState } from "react"
import type { Page } from "./api"
import { Status, text, useResource } from "./view"

export type Option = { id: string; label: string }
const lookups = {
  classes: { id: "classId", name: "className", suffix: "departmentName" },
  departments: { id: "departmentId", name: "name", suffix: "" },
  courses: { id: "cno", name: "cname", suffix: "cno" },
  students: { id: "sno", name: "sname", suffix: "sno" },
  teachers: { id: "teacherId", name: "tname", suffix: "tdept" },
  accounts: { id: "accountId", name: "username", suffix: "profileName" },
} as const
type LookupKind = keyof typeof lookups

export function MultiLookup({ kind, label, options, change, limit }: {
  kind: LookupKind; label: string; options: Option[]; change: (options: Option[]) => void; limit: number
}) {
  return <div>
    {options.length < limit ? <Lookup kind={kind} label={label} onChoose={option => {
      if (!options.some(item => item.id === option.id)) change([...options, option])
    }} /> : null}
    {options.length ? <ul className="selected-list">{options.map(option => <li key={option.id}>{option.label}
      <button type="button" className="row-button" aria-label={"移除" + option.label}
        onClick={() => change(options.filter(item => item.id !== option.id))}>移除</button></li>)}</ul> : null}
  </div>
}

export function Lookup({ kind, label, name, initial, required, onChoose, freeAccount = false, skipId }: {
  kind: LookupKind; label: string; name?: string; initial?: Option; required?: boolean
  onChoose?: (option: Option) => void; freeAccount?: boolean; skipId?: string
}) {
  const [chosen, setChosen] = useState(initial)
  const [open, setOpen] = useState(false)
  const [draft, setDraft] = useState("")
  const [query, setQuery] = useState("")
  const [page, setPage] = useState(0)
  const resource = useResource<Page>(open ? "/admin/" + kind + "?" + new URLSearchParams({
    search: query, page: String(page), size: "8", free: freeAccount ? "true" : "false",
  }) : "")
  const fields = lookups[kind]
  function search() { setQuery(draft.trim()); setPage(0) }
  const results = resource?.value?.items.filter(row => text(row, fields.id) !== skipId)
  return <div className="lookup">
    <span className="field-label">{label}{required ? " *" : ""}</span>
    {name ? <input type="hidden" name={name} value={chosen?.id ?? ""} /> : null}
    <div className="lookup-summary">
      <span>{chosen?.label || "尚未选择"}</span>
      <button type="button" className="secondary" aria-expanded={open} aria-label={label + " - " + (open ? "收起" : "选择")}
        onClick={() => setOpen(value => !value)}>{open ? "收起" : "选择"}</button>
      {chosen && !required && !onChoose ? <button type="button" className="plain" onClick={() => setChosen(undefined)}>清除</button> : null}
    </div>
    {open ? <div className="lookup-options">
      <div className="search-form"><input type="search" aria-label={"搜索" + label} placeholder={"搜索" + label}
        value={draft} maxLength={100} onChange={event => setDraft(event.target.value)} onKeyDown={event => {
          if (event.key === "Enter") { event.preventDefault(); search() }
        }} /><button className="secondary" type="button" onClick={search}>搜索</button></div>
      {resource?.error ? <Status error={resource.error} /> : !resource?.value ? <Status />
        : results?.length ? <ul>{results.map(row => {
          const id = text(row, fields.id)
          const label = [text(row, fields.name), text(row, fields.suffix), kind === "classes" ? text(row, "enrollmentYear") : ""]
            .filter(Boolean).join(" · ")
          return <li key={id}><button type="button" className="option" onClick={() => {
            if (onChoose) onChoose({ id, label }); else setChosen({ id, label })
            setOpen(false)
          }}>{label}</button></li>
        })}</ul> : <Status>此页没有可选记录。</Status>}
      {resource?.value ? <div className="lookup-pages">
        <button type="button" className="plain" disabled={!page} onClick={() => setPage(value => value - 1)}>上一页</button>
        <button type="button" className="plain" disabled={(page + 1) * 8 >= resource.value.total}
          onClick={() => setPage(value => value + 1)}>下一页</button>
      </div> : null}
    </div> : null}
  </div>
}

