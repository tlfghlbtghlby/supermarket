import { useSyncExternalStore } from 'react'
import * as api from './api'
import * as st from './store'
import { data, Debtor, Tx, Supplier, SupplierTx, Rec, Shop } from './store'
import { normTs, nowIso, parseTime } from './util'
import { TRASH_DAYS } from './config'

export type SyncState = { running: boolean; lastSyncAt: number | null; offline: boolean; error: string | null }
export type License = { plan: string; expiresAt: string | null; known: boolean; active: boolean; daysLeft: number | null }

let state: SyncState = { running: false, lastSyncAt: Number(localStorage.getItem('sync_last')) || null, offline: false, error: null }
let license: License = readLicense()
const subs = new Set<() => void>()
const emit = () => subs.forEach(f => f())
const setState = (p: Partial<SyncState>) => { state = { ...state, ...p }; emit() }
export const useSync = () => useSyncExternalStore(l => { subs.add(l); return () => { subs.delete(l) } }, () => state)
export const useLicense = () => useSyncExternalStore(l => { subs.add(l); return () => { subs.delete(l) } }, () => license)
export const getLicense = () => license

function computeLicense(plan: string, exp: string | null): License {
  const t = parseTime(exp)
  if (t == null) return { plan, expiresAt: exp, known: true, active: true, daysLeft: null }
  const left = t - Date.now()
  return { plan, expiresAt: exp, known: true, active: left > 0, daysLeft: left > 0 ? Math.ceil(left / 86_400_000) : 0 }
}
function readLicense(): License {
  try { const o = JSON.parse(localStorage.getItem('license') || 'null'); if (o) return computeLicense(o.plan, o.exp) } catch { /* ignore */ }
  return { plan: '', expiresAt: null, known: false, active: true, daysLeft: null }
}
export const refreshLicenseState = () => { license = readLicense(); emit() }

const PAGE = 500
let lock = false
let again = false
let force = false

export function kick(f = false) { if (f) force = true; void runSync() }
export const onLocalWrite = () => kick()

async function runSync() {
  if (!api.userId()) return
  if (lock) { again = true; return }
  lock = true; setState({ running: true })
  try {
    do {
      again = false
      const f = force; force = false
      if (f) await st.retryFailed()
      if (api.isEmployee() && !(await api.refreshEmployee())) { sync_stopped_employee(); return }
      await push(); await pull(); await loadLicense(); await purgeOldTrash()
      const now = Date.now(); localStorage.setItem('sync_last', String(now))
      setState({ lastSyncAt: now, offline: false, error: null })
    } while (again)
  } catch (e) {
    if (e instanceof api.NetError) setState({ offline: true, error: null })
    else if (e instanceof api.AuthError || e instanceof api.ApiError) setState({ error: api.friendlyError(e) })
    else setState({ error: 'تعذرت المزامنة، ستُعاد المحاولة تلقائياً' })
  } finally { lock = false; setState({ running: false }) }
}

/** حساب الموظف أُوقف: يُغلق الجلسة ويعود لشاشة الدخول */
function sync_stopped_employee() {
  void api.signOut().then(() => { alert('تم إيقاف حسابك، تواصل مع صاحب المحل'); location.reload() })
}

async function push() {
  for (const op of [...data.outbox].filter(o => !o.failed).sort((a, b) => a.seq! - b.seq!)) {
    try {
      if (op.op === 'INSERT') {
        await api.insert(op.tbl, op.payload)
        if (op.tbl === 'transactions') void notifyTelegram(op.rowId)
      } else await api.patch(op.tbl, op.tbl === 'shops' ? 'owner_id' : 'id', op.rowId, op.payload)
      await st.removeOutbox(op.seq!)
    } catch (e) {
      if (e instanceof api.ApiError && e.permanent) await st.markFailed(op, e.pg ?? String(e.http)); else throw e
    }
  }
}
async function notifyTelegram(txId: string) {
  try { const s = data.shop; if (s?.telegramLinked && s.telegramAlerts) await api.fn('telegram', { action: 'notify', tx_id: txId }) } catch { /* ignore */ }
}

const s = (o: any, k: string) => (o[k] == null ? '' : String(o[k]))
const n = (o: any, k: string) => (o[k] == null ? null : Number(o[k]))
const ts = (o: any, k: string) => normTs(o[k] ?? null)
const mapDebtor = (o: any): Debtor => ({ id: o.id, name: s(o, 'name'), phone: s(o, 'phone'), phone2: s(o, 'phone2'), address: s(o, 'address'), notes: s(o, 'notes'), creditLimit: n(o, 'credit_limit'), createdAt: ts(o, 'created_at') ?? nowIso(), updatedAt: ts(o, 'updated_at'), deletedAt: ts(o, 'deleted_at') })
const mapTx = (o: any): Tx => ({ id: o.id, debtorId: s(o, 'debtor_id'), type: o.type, amount: Number(o.amount ?? 0), occurredAt: ts(o, 'occurred_at') ?? nowIso(), description: s(o, 'description'), notes: s(o, 'notes'), paymentMethod: s(o, 'payment_method'), invoiceNumber: s(o, 'invoice_number'), currency: s(o, 'currency'), createdBy: s(o, 'created_by'), createdAt: ts(o, 'created_at') ?? nowIso(), updatedAt: ts(o, 'updated_at'), deletedAt: ts(o, 'deleted_at') })
const mapSupplier = (o: any): Supplier => ({ id: o.id, name: s(o, 'name'), companyName: s(o, 'company_name'), phone: s(o, 'phone'), phone2: s(o, 'phone2'), category: s(o, 'category'), notes: s(o, 'notes'), creditLimit: n(o, 'credit_limit'), createdAt: ts(o, 'created_at') ?? nowIso(), updatedAt: ts(o, 'updated_at'), deletedAt: ts(o, 'deleted_at') })
const mapSTx = (o: any): SupplierTx => ({ id: o.id, supplierId: s(o, 'supplier_id'), type: o.type, amount: Number(o.amount ?? 0), occurredAt: ts(o, 'occurred_at') ?? nowIso(), description: s(o, 'description'), notes: s(o, 'notes'), paymentMethod: s(o, 'payment_method'), invoiceNumber: s(o, 'invoice_number'), currency: s(o, 'currency'), createdBy: s(o, 'created_by'), createdAt: ts(o, 'created_at') ?? nowIso(), updatedAt: ts(o, 'updated_at'), deletedAt: ts(o, 'deleted_at') })
const mapRec = (o: any): Rec => ({ id: o.id, kind: s(o, 'kind'), createdBy: s(o, 'created_by'), data: (o.data && typeof o.data === 'object' ? o.data : {}) as Record<string, any>, createdAt: ts(o, 'created_at') ?? nowIso(), updatedAt: ts(o, 'updated_at'), deletedAt: ts(o, 'deleted_at') })

async function pull() {
  await pullShop()
  await pullTable('debtors', mapDebtor)
  await pullTable('suppliers', mapSupplier)
  await pullTable('supplier_transactions', mapSTx)
  await pullTable('records', mapRec)
  await pullTable('transactions', mapTx)
}
async function pullShop() {
  const uid = api.ownerId(); if (!uid) return
  const r = (await api.select('shops', [['select', '*'], ['owner_id', `eq.${uid}`]]))[0]
  if (!r || data.outbox.some(o => o.tbl === 'shops')) return
  const shop: Shop = {
    ownerId: uid, storeName: s(r, 'store_name'), ownerName: s(r, 'owner_name'), phone: s(r, 'phone'), address: s(r, 'address'),
    currency: s(r, 'currency') || 'دينار عراقي', whatsappMessage: s(r, 'whatsapp_message'), strictCreditLimit: r.strict_credit_limit === true,
    shopCode: s(r, 'shop_code'), telegramLinked: s(r, 'telegram_chat_id') !== '', telegramOwner: s(r, 'telegram_owner_name'),
    telegramAlerts: r.enable_telegram_alerts === true, dailyReport: r.enable_daily_report == null ? true : r.enable_daily_report === true,
    suppliersEnabled: r.suppliers_enabled !== false,
  }
  await st.putShop(shop)
}
async function pullTable<T extends 'debtors' | 'transactions' | 'suppliers' | 'supplier_transactions' | 'records'>(table: T, map: (o: any) => any) {
  const ck = 'cur_' + table
  const cursor = localStorage.getItem(ck)
  const cur = parseTime(cursor)
  const overlap = cur != null ? new Date(cur - 120_000).toISOString() : null
  let lastTs: string | null = null, lastId: string | null = null, maxMs = cur, maxTs = cursor
  for (;;) {
    const q: [string, string][] = [['select', '*'], ['order', 'updated_at.asc,id.asc'], ['limit', String(PAGE)]]
    if (lastTs) q.push(['or', `(updated_at.gt.${lastTs},and(updated_at.eq.${lastTs},id.gt.${lastId}))`])
    else if (overlap) q.push(['updated_at', `gte.${overlap}`])
    const rows = await api.select(table, q)
    if (!rows.length) break
    const skip = new Set(data.outbox.filter(o => o.tbl === table).map(o => o.rowId))
    await st.applyPulled(table, rows.filter(r => !skip.has(r.id)).map(map))
    const last = rows[rows.length - 1]
    lastTs = last.updated_at; lastId = last.id
    const ms = parseTime(lastTs)
    if (ms != null && (maxMs == null || ms > maxMs)) { maxMs = ms; maxTs = normTs(lastTs) }
    if (rows.length < PAGE) break
  }
  if (maxTs) localStorage.setItem(ck, maxTs)
}
async function loadLicense() {
  const rows = await api.select('licenses', [['select', 'plan,expires_at']])
  const r = rows[0]; if (!r) return
  localStorage.setItem('license', JSON.stringify({ plan: r.plan ?? '', exp: normTs(r.expires_at) }))
  refreshLicenseState()
}
async function purgeOldTrash() {
  const cutoff = Date.now() - TRASH_DAYS * 86_400_000
  for (const t of ['transactions', 'debtors', 'supplier_transactions', 'suppliers', 'records'] as const) await st.purge(t, cutoff)
}
export function resetForNewAccount() {
  Object.keys(localStorage).filter(k => k.startsWith('cur_') || k === 'sync_last' || k === 'license').forEach(k => localStorage.removeItem(k))
  state = { running: false, lastSyncAt: null, offline: false, error: null }; license = readLicense(); emit()
}

// ---------- إشارة التغييرات الحية ----------
let ws: WebSocket | null = null, wsTimer: number | null = null, hb: number | null = null, backoff = 3000, started = false, debounce: number | null = null
async function connect() {
  if (!started) return
  const tok = await api.accessTokenOrNull()
  if (!tok) { wsTimer = window.setTimeout(connect, 15_000); return }
  try {
    ws = new WebSocket(api.realtimeUrl())
  } catch { wsTimer = window.setTimeout(connect, backoff); return }
  ws.onopen = () => {
    backoff = 3000
    const tables = ['debtors', 'transactions', 'shops', 'suppliers', 'supplier_transactions', 'records']
    ws!.send(JSON.stringify({ topic: 'realtime:public', event: 'phx_join', ref: '1', payload: { access_token: tok, config: { postgres_changes: tables.map(t => ({ event: '*', schema: 'public', table: t })) } } }))
    hb = window.setInterval(() => ws?.readyState === 1 && ws.send('{"topic":"phoenix","event":"heartbeat","payload":{},"ref":"hb"}'), 25_000)
  }
  ws.onmessage = e => {
    const t = String(e.data)
    if (t.includes('"postgres_changes"') && !t.includes('phx_reply')) { if (debounce) clearTimeout(debounce); debounce = window.setTimeout(() => kick(), 400) }
  }
  const lost = () => {
    if (hb) clearInterval(hb); hb = null; ws = null
    if (started) { wsTimer = window.setTimeout(connect, backoff); backoff = Math.min(backoff * 2, 60_000) }
  }
  ws.onclose = lost; ws.onerror = () => { try { ws?.close() } catch { /* ignore */ } }
}
export function start() {
  if (started) return; started = true
  void connect(); kick(true)
}
export function stop() {
  started = false
  if (wsTimer) clearTimeout(wsTimer); if (hb) clearInterval(hb)
  try { ws?.close() } catch { /* ignore */ }
  ws = null
}
window.addEventListener('online', () => kick())
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') { refreshLicenseState(); kick() } })
setInterval(() => { refreshLicenseState(); if (started) kick() }, 60_000)

export function syncText(sy: SyncState, pending: number) {
  if (sy.running) return 'جارٍ المزامنة…'
  if (sy.offline) return pending > 0 ? `لا يوجد إنترنت • ${pending} بانتظار الرفع` : 'لا يوجد إنترنت • يعمل التطبيق محلياً'
  if (sy.error) return sy.error
  if (pending > 0) return `${pending} بانتظار الرفع`
  if (sy.lastSyncAt) { const d = new Date(sy.lastSyncAt); return `آخر مزامنة ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}` }
  return ''
}
