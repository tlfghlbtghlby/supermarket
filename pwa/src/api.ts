import { URL_BASE, KEY } from './config'

export class ApiError extends Error {
  constructor(public http: number, public pg: string | null, msg: string) { super(msg) }
  get permanent() { return this.http >= 400 && this.http < 500 && ![401, 408, 429].includes(this.http) }
}
export class AuthError extends Error {}
export class NetError extends Error {}

type Session = { access: string; refresh: string; exp: number; uid: string; email: string; owner?: string; emp?: string; manager?: boolean; perms?: Record<string, boolean> }
const SK = 'sb_session'
let session: Session | null = (() => { try { return JSON.parse(localStorage.getItem(SK) || 'null') } catch { return null } })()
const saveSession = (s: Session | null) => { session = s; if (s) localStorage.setItem(SK, JSON.stringify(s)); else localStorage.removeItem(SK) }

export const userId = () => session?.uid ?? null
export const userEmail = () => session?.email ?? ''
export const hasSession = () => !!session
// ----- الموظف: حسابه منفصل لكن بياناته تحت حساب صاحب المحل -----
export const isEmployee = () => !!session?.emp
export const ownerId = () => session?.owner || session?.uid || null
export const empName = () => session?.emp ?? ''
export const isManager = () => !session?.emp || session?.manager === true
export const isOwnerAccount = () => !session?.emp
export const can = (key: string) => isManager() || session?.perms?.[key] === true

async function raw(path: string, init: RequestInit & { token?: string } = {}) {
  const h: Record<string, string> = { apikey: KEY, ...(init.headers as Record<string, string> | undefined) }
  if (init.token) h.Authorization = `Bearer ${init.token}`
  if (init.body) h['Content-Type'] = 'application/json'
  try {
    const r = await fetch(URL_BASE + path, { ...init, headers: h })
    return { code: r.status, text: await r.text() }
  } catch { throw new NetError('لا يوجد اتصال بالإنترنت') }
}
function errorOf(code: number, text: string) {
  let j: Record<string, unknown> | null = null
  try { j = JSON.parse(text) } catch { /* not json */ }
  const pg = (j?.code ?? j?.error_code ?? null) as string | null
  const msg = String(j?.message ?? j?.msg ?? j?.error_description ?? j?.error ?? `خطأ ${code}`)
  return new ApiError(code, pg, msg)
}
function setFrom(o: Record<string, any>) {
  saveSession({
    access: o.access_token, refresh: o.refresh_token,
    exp: o.expires_at ?? Math.floor(Date.now() / 1000) + (o.expires_in ?? 3600),
    uid: o.user?.id ?? session?.uid ?? '', email: o.user?.email ?? session?.email ?? '',
    owner: session?.owner, emp: session?.emp, manager: session?.manager, perms: session?.perms,
  })
}

export async function signIn(email: string, password: string) {
  const r = await raw('/auth/v1/token?grant_type=password', { method: 'POST', body: JSON.stringify({ email, password }) })
  if (r.code !== 200) throw errorOf(r.code, r.text)
  setFrom(JSON.parse(r.text))
}
/** دخول الموظف: بالرمز الدائم أو برقم الهاتف وكلمة المرور */
export async function employeeLogin(body: { code: string } | { phone: string; password: string }) {
  const r = await raw('/functions/v1/employee-login', { method: 'POST', body: JSON.stringify(body) })
  if (r.code !== 200) throw errorOf(r.code, r.text)
  const o = JSON.parse(r.text)
  saveSession({
    access: o.access_token, refresh: o.refresh_token,
    exp: o.expires_at ?? Math.floor(Date.now() / 1000) + (o.expires_in ?? 3600),
    uid: o.user_id, email: '', owner: o.owner_id, emp: o.name || 'موظف', manager: o.manager === true, perms: o.perms ?? {},
  })
}
/** يحدّث صلاحيات الموظف من الخادم، ويعيد false إن أُوقف حسابه */
export async function refreshEmployee(): Promise<boolean> {
  if (!session?.emp) return true
  const rows = await select('employee_links', [['select', 'name,manager,perms,active'], ['employee_id', `eq.${session.uid}`]])
  const o = rows[0]; if (!o) return false
  saveSession({ ...session, emp: o.name || session.emp, manager: o.manager === true, perms: o.perms ?? {} })
  return o.active === true
}
export const empAdmin = (payload: object) => fn('employee-admin', payload)
export const setSuppliersEnabled = (on: boolean) => rpc('set_suppliers_enabled', { p_on: on })
export const listEmployees = () => rpc<any[]>('list_employees')
export const employeeCollection = (from: string, to: string) => rpc<any[]>('employee_collection', { p_from: from, p_to: to })
export async function staffNames(): Promise<Record<string, string>> {
  const rows = await rpc<any[]>('shop_staff_names'); const m: Record<string, string> = {}
  for (const r of rows ?? []) m[r.id] = r.name
  return m
}
export async function signUp(email: string, password: string, storeName: string, ownerName: string) {
  const r = await raw('/auth/v1/signup', { method: 'POST', body: JSON.stringify({ email, password, data: { store_name: storeName, owner_name: ownerName } }) })
  if (r.code < 200 || r.code > 299) throw errorOf(r.code, r.text)
  const o = JSON.parse(r.text)
  if (!o.access_token) throw new AuthError('تعذر إكمال إنشاء الحساب، حاول مرة أخرى')
  setFrom(o)
}
export async function signOut() {
  const t = session?.access
  saveSession(null)
  if (t) { try { await raw('/auth/v1/logout', { method: 'POST', token: t, body: '{}' }) } catch { /* offline */ } }
}
export async function verifyPassword(pw: string) {
  const r = await raw('/auth/v1/token?grant_type=password', { method: 'POST', body: JSON.stringify({ email: session?.email, password: pw }) })
  if (r.code !== 200) throw new AuthError('كلمة المرور الحالية غير صحيحة')
}
export async function changePassword(current: string, next: string) {
  await verifyPassword(current)
  const r = await raw('/auth/v1/user', { method: 'PUT', token: await freshToken(), body: JSON.stringify({ password: next }) })
  if (r.code < 200 || r.code > 299) throw errorOf(r.code, r.text)
}

let refreshing: Promise<boolean> | null = null
function refresh(): Promise<boolean> {
  if (refreshing) return refreshing
  refreshing = (async () => {
    if (!session) return false
    const r = await raw('/auth/v1/token?grant_type=refresh_token', { method: 'POST', body: JSON.stringify({ refresh_token: session.refresh }) })
    if (r.code === 200) { setFrom(JSON.parse(r.text)); return true }
    if (r.code === 400 || r.code === 401 || r.code === 403) saveSession(null)
    return false
  })().finally(() => { refreshing = null })
  return refreshing
}
async function freshToken() {
  if (!session) throw new AuthError('سجّل الدخول أولاً')
  if (session.exp - 60 < Date.now() / 1000) { if (!(await refresh())) throw new AuthError('انتهت الجلسة، سجّل الدخول من جديد') }
  return session!.access
}
export const accessTokenOrNull = async () => { try { return await freshToken() } catch { return null } }

async function authed(path: string, init: RequestInit = {}) {
  let r = await raw(path, { ...init, token: await freshToken() })
  if (r.code === 401) {
    if (!(await refresh())) throw new AuthError('انتهت الجلسة، سجّل الدخول من جديد')
    r = await raw(path, { ...init, token: await freshToken() })
  }
  if (r.code < 200 || r.code > 299) throw errorOf(r.code, r.text)
  return r
}

export async function select(table: string, params: [string, string][]) {
  const q = new URLSearchParams(); params.forEach(([k, v]) => q.append(k, v))
  const r = await authed(`/rest/v1/${table}?${q}`)
  return JSON.parse(r.text) as Record<string, any>[]
}
export async function insert(table: string, row: object) {
  await authed(`/rest/v1/${table}?on_conflict=id`, { method: 'POST', headers: { Prefer: 'resolution=ignore-duplicates,return=minimal' }, body: JSON.stringify(row) })
}
export async function patch(table: string, keyCol: string, key: string, changes: object) {
  const r = await authed(`/rest/v1/${table}?${keyCol}=eq.${encodeURIComponent(key)}`, { method: 'PATCH', headers: { Prefer: 'return=representation' }, body: JSON.stringify(changes) })
  if (!JSON.parse(r.text).length) throw new ApiError(403, '42501', 'تعذر حفظ التعديل')
}
export async function rpc<T = any>(name: string, args: object = {}): Promise<T> {
  const r = await authed(`/rest/v1/rpc/${name}`, { method: 'POST', body: JSON.stringify(args) })
  return r.text ? JSON.parse(r.text) : (null as T)
}
export async function fn(name: string, payload: object) {
  const r = await authed(`/functions/v1/${name}`, { method: 'POST', body: JSON.stringify(payload) })
  return JSON.parse(r.text)
}
export const realtimeUrl = () => URL_BASE.replace('https://', 'wss://') + `/realtime/v1/websocket?apikey=${KEY}&vsn=1.0.0`

export function friendlyError(e: unknown): string {
  if (e instanceof NetError) return 'لا يوجد اتصال بالإنترنت'
  if (e instanceof AuthError) return e.message
  if (e instanceof ApiError) {
    const m = e.message.toLowerCase()
    if (m === 'wrong') return 'الرمز أو بيانات الدخول غير صحيحة'
    if (m === 'too_many' || e.http === 429) return 'محاولات كثيرة، انتظر قليلاً ثم أعد المحاولة'
    if (m === 'phone_taken') return 'رقم الهاتف مستخدم لموظف أو حساب آخر'
    if (m === 'weak_password') return 'كلمة المرور 8 أحرف على الأقل'
    if (m === 'forbidden') return 'ليس لديك صلاحية لهذا الإجراء'
    if (m === 'not_found') return 'الموظف غير موجود'
    if (e.pg === 'invalid_credentials' || m.includes('invalid login')) return 'رقم الهاتف أو كلمة المرور غير صحيحة'
    if (e.pg === 'user_already_exists' || m.includes('already')) return 'هذا الرقم مسجل مسبقاً، سجّل الدخول بدلاً من ذلك'
    if (e.pg === 'weak_password' || m.includes('at least')) return 'كلمة المرور قصيرة، استخدم 6 أحرف على الأقل'
    if (e.pg === 'over_request_rate_limit' || e.http === 429) return 'محاولات كثيرة، انتظر قليلاً ثم أعد المحاولة'
    if (e.pg === '42501' || e.http === 403) return 'لا يمكن الحفظ حالياً، تأكد أن الاشتراك فعّال'
  }
  if (e instanceof Error && e.message === 'readonly') return 'انتهت فترة الاشتراك، التطبيق بوضع المعاينة فقط حتى يتم التجديد'
  return 'حدث خطأ غير متوقع، حاول مرة أخرى'
}
