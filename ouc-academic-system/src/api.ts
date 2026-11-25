export type Role = "ADMIN" | "TEACHER" | "STUDENT"
export type Identity = {
  accountId: string | null
  username: string | null
  roles: Role[]
  activeRole: Role | null
  state: "AUTHENTICATED" | "PASSWORD_CHANGE_REQUIRED" | "MFA_REQUIRED" | "TOTP_ENROLLMENT_REQUIRED"
}
export type Row = Record<string, string | string[] | object[] | number | boolean | null>
export type Page = { items: Row[]; page: number; size: number; total: number }
type Token = { token: string; headerName: string }

const root = (import.meta.env.VITE_API_BASE_URL || "/api").replace(/\/$/, "")
export const apiUrl = (path: string) => root + path
let token: Promise<Token> | undefined

export class ApiFailure extends Error {
  readonly status: number
  readonly code: string
  constructor(status: number, code: string, message: string) {
    super(message)
    this.status = status
    this.code = code
  }
}

export function resetToken() { token = undefined }

async function response(path: string, request: RequestInit) {
  let result: Response
  try {
    result = await fetch(root + path, { ...request, credentials: "include", cache: "no-store" })
  } catch (error) {
    if (error instanceof DOMException && error.name === "AbortError") throw error
    throw new ApiFailure(0, "NETWORK", "连接不上教务服务，请确认后端已启动。")
  }
  if (!result.ok) {
    const body = await result.json().catch(() => null)
    if (result.status === 401 && path !== "/auth/login" && path !== "/auth/me") {
      window.dispatchEvent(new Event("ouc-session-expired"))
    }
    throw new ApiFailure(result.status, body?.code ?? "REQUEST_FAILED", body?.message ?? "请求失败，请稍后重试。")
  }
  if (result.status === 204) return undefined
  try {
    return await result.json()
  } catch {
    throw new ApiFailure(result.status, "INVALID_RESPONSE", "服务响应异常，请确认前后端均已启动。")
  }
}

export async function api<T>(path: string, signal?: AbortSignal): Promise<T> {
  return response(path, { signal })
}

export async function mutate<T>(path: string, method: string, data?: unknown): Promise<T> {
  const send = async () => {
    token ??= response("/auth/csrf", {}).catch(error => { resetToken(); throw error })
    const { token: value, headerName } = await token
    const headers = new Headers({ [headerName]: value })
    if (data !== undefined) headers.set("Content-Type", "application/json")
    return response(path, { method, headers, body: data === undefined ? undefined : JSON.stringify(data) })
  }
  try {
    return await send()
  } catch (error) {
    if (!(error instanceof ApiFailure) || error.code !== "CSRF_INVALID") throw error
    resetToken()
    return send()
  }
}

export function message(error: unknown) {
  return error instanceof Error ? error.message : "操作失败，请重试。"
}
