import { useSyncExternalStore } from 'react'
import * as idb from './idb'
import { TABLES, TableName } from './idb'
import { nowIso, parseTime } from './util'

export type Debtor = { id: string; name: string; phone: string; phone2: string; address: string; notes: string; creditLimit: number | null; createdAt: string; updatedAt: string | null; deletedAt: string | null }
export type Tx = { id: string; debtorId: string; type: 'DEBT' | 'PAYMENT'; amount: number; occurredAt: string; description: string; notes: string; paymentMethod: string; invoiceNumber: string; currency: string; createdBy?: string; createdAt: string; updatedAt: string | null; deletedAt: string | null }
export type Supplier = { id: string; name: string; companyName: string; phone: string; phone2: string; category: string; notes: string; creditLimit: number | null; createdAt: string; updatedAt: string | null; deletedAt: string | null }
export type SupplierTx = Omit<Tx, 'debtorId' | 'type'> & { supplierId: string; type: 'SUPPLY_BILL' | 'SUPPLY_PAYMENT' }
export type Rec = { id: string; kind: string; data: Record<string, any>; createdBy?: string; createdAt: string; updatedAt: string | null; deletedAt: string | null }
export type Shop = { ownerId: string; storeName: string; ownerName: string; phone: string; address: string; currency: string; whatsappMessage: string; strictCreditLimit: boolean; shopCode: string; telegramLinked: boolean; telegramOwner: string; telegramAlerts: boolean; dailyReport: boolean; suppliersEnabled?: boolean }
export type OutboxOp = { seq?: number; tbl: string; rowId: string; op: 'INSERT' | 'PATCH'; payload: Record<string, unknown>; failed: boolean; error: string | null }

type Rows = { debtors: Debtor; transactions: Tx; suppliers: Supplier; supplier_transactions: SupplierTx; records: Rec }
export const data = {
  debtors: new Map<string, Debtor>(), transactions: new Map<string, Tx>(), suppliers: new Map<string, Supplier>(),
  supplier_transactions: new Map<string, SupplierTx>(), records: new Map<string, Rec>(),
  shop: null as Shop | null, outbox: [] as OutboxOp[],
}
let version = 0
const listeners = new Set<() => void>()
export const bump = () => { version++; listeners.forEach(l => l()) }
export const subscribe = (l: () => void) => { listeners.add(l); return () => { listeners.delete(l) } }
export const useVersion = () => useSyncExternalStore(subscribe, () => version)

export async function loadAll() {
  for (const t of TABLES) {
    const rows = await idb.getAll<any>(t)
    const m = (data as any)[t] as Map<string, any>; m.clear(); rows.forEach(r => m.set(r.id, r))
  }
  data.shop = (await idb.getAll<Shop>('shop'))[0] ?? null
  data.outbox = await idb.getAll<OutboxOp>('outbox')
  bump()
}
export function resetMemory() {
  for (const t of TABLES) ((data as any)[t] as Map<string, unknown>).clear()
  data.shop = null; data.outbox = []; bump()
}

/** كتابة محلية ذرّية: صفوف + عملية في صندوق الإرسال */
export async function write<T extends TableName>(table: T, rows: Rows[T][], ops: Omit<OutboxOp, 'seq' | 'failed' | 'error'>[] = []) {
  const items: OutboxOp[] = ops.map(o => ({ ...o, failed: false, error: null }))
  const seqs = await idb.batch({ puts: rows.map(r => [table, r] as [string, unknown]), addOutbox: items })
  const m = data[table] as Map<string, Rows[T]>
  rows.forEach(r => m.set((r as any).id, r))
  items.forEach((o, i) => { o.seq = seqs[i]; data.outbox.push(o) })
  bump()
}
export async function writeMany(puts: { [K in TableName]?: Rows[K][] }, ops: Omit<OutboxOp, 'seq' | 'failed' | 'error'>[] = []) {
  const items: OutboxOp[] = ops.map(o => ({ ...o, failed: false, error: null }))
  const list: [string, unknown][] = []
  for (const t of TABLES) (puts[t] as any[] | undefined)?.forEach(r => list.push([t, r]))
  const seqs = await idb.batch({ puts: list, addOutbox: items })
  for (const t of TABLES) (puts[t] as any[] | undefined)?.forEach(r => ((data as any)[t] as Map<string, unknown>).set(r.id, r))
  items.forEach((o, i) => { o.seq = seqs[i]; data.outbox.push(o) })
  bump()
}
export async function applyPulled<T extends TableName>(table: T, rows: Rows[T][]) {
  await idb.putMany(table, rows)
  const m = data[table] as Map<string, Rows[T]>
  rows.forEach(r => m.set((r as any).id, r))
  bump()
}
/** ميزة الموردين مفعّلة؟ (إعداد على مستوى المحل، يتبعه كل الأجهزة) */
export const suppliersOn = () => data.shop?.suppliersEnabled !== false
export async function putShop(s: Shop) { await idb.putMany('shop', [s]); data.shop = s; bump() }
export async function removeOutbox(seq: number) {
  await idb.batch({ delOutbox: [seq] })
  data.outbox = data.outbox.filter(o => o.seq !== seq); bump()
}
export async function markFailed(op: OutboxOp, err: string) {
  op.failed = true; op.error = err; await idb.putMany('outbox', [op]); bump()
}
export async function retryFailed() {
  const f = data.outbox.filter(o => o.failed)
  f.forEach(o => { o.failed = false; o.error = null })
  await idb.putMany('outbox', f); bump()
}
export async function purge(table: TableName, cutoffMs: number) {
  const m = data[table] as Map<string, { id: string; deletedAt: string | null }>
  const dead = [...m.values()].filter(r => r.deletedAt && (parseTime(r.deletedAt) ?? Infinity) < cutoffMs).map(r => r.id)
  if (!dead.length) return
  await idb.batch({ deletes: dead.map(id => [table, id] as [string, string]) })
  dead.forEach(id => m.delete(id)); bump()
}

// ---------- مشتقات (أرصدة وحركات) ----------
export type DebtorRow = Debtor & { totalDebt: number; totalPaid: number; lastActivity: string | null; balance: number; overLimit: boolean }
export type SupplierRow = Supplier & { totalBills: number; totalPaid: number; lastActivity: string | null; balance: number }
const live = <T extends { deletedAt: string | null }>(m: Map<string, T>) => [...m.values()].filter(r => !r.deletedAt)

export function debtorRows(): DebtorRow[] {
  const agg = new Map<string, { d: number; p: number; last: string | null }>()
  for (const t of data.transactions.values()) {
    if (t.deletedAt || t.currency !== '') continue
    const a = agg.get(t.debtorId) ?? { d: 0, p: 0, last: null }
    if (t.type === 'DEBT') a.d += t.amount; else if (t.type === 'PAYMENT') a.p += t.amount
    if (!a.last || t.occurredAt > a.last) a.last = t.occurredAt
    agg.set(t.debtorId, a)
  }
  return live(data.debtors).map(d => {
    const a = agg.get(d.id); const bal = (a?.d ?? 0) - (a?.p ?? 0)
    return { ...d, totalDebt: a?.d ?? 0, totalPaid: a?.p ?? 0, lastActivity: a?.last ?? null, balance: bal, overLimit: d.creditLimit != null && d.creditLimit > 0 && bal > d.creditLimit }
  })
}
export function supplierRows(): SupplierRow[] {
  const agg = new Map<string, { b: number; p: number; last: string | null }>()
  for (const t of data.supplier_transactions.values()) {
    if (t.deletedAt || t.currency !== '') continue
    const a = agg.get(t.supplierId) ?? { b: 0, p: 0, last: null }
    if (t.type === 'SUPPLY_BILL') a.b += t.amount; else if (t.type === 'SUPPLY_PAYMENT') a.p += t.amount
    if (!a.last || t.occurredAt > a.last) a.last = t.occurredAt
    agg.set(t.supplierId, a)
  }
  return live(data.suppliers).map(s => {
    const a = agg.get(s.id)
    return { ...s, totalBills: a?.b ?? 0, totalPaid: a?.p ?? 0, lastActivity: a?.last ?? null, balance: (a?.b ?? 0) - (a?.p ?? 0) }
  })
}
export type CurBal = { ownerKey: string; currency: string; balance: number }
export function curBalances(suppliers: boolean): CurBal[] {
  const m = new Map<string, CurBal>()
  const txs = suppliers ? data.supplier_transactions : data.transactions
  const owners = suppliers ? data.suppliers : data.debtors
  for (const t of txs.values() as Iterable<any>) {
    const key = suppliers ? t.supplierId : t.debtorId
    if (t.deletedAt || !t.currency || owners.get(key)?.deletedAt || !owners.get(key)) continue
    const plus = suppliers ? t.type === 'SUPPLY_BILL' : t.type === 'DEBT'
    const k = key + '|' + t.currency
    const c = m.get(k) ?? { ownerKey: key, currency: t.currency, balance: 0 }
    c.balance += plus ? t.amount : -t.amount; m.set(k, c)
  }
  return [...m.values()]
}
export type TxRow<T> = { tx: T; name: string; balanceAfter: number }
function withBalance<T extends { occurredAt: string; currency: string; amount: number; type: string; deletedAt: string | null }>(
  list: T[], all: T[], key: (t: T) => string, plusType: string, nameOf: (t: T) => string): TxRow<T>[] {
  return list.map(tx => {
    let b = 0
    for (const x of all) if (!x.deletedAt && key(x) === key(tx) && x.currency === tx.currency && x.occurredAt <= tx.occurredAt) b += x.type === plusType ? x.amount : -x.amount
    return { tx, name: nameOf(tx), balanceAfter: b }
  })
}
export function recentDebtorTx(limit = 200): TxRow<Tx>[] {
  const all = [...data.transactions.values()]
  const list = all.filter(t => !t.deletedAt && data.debtors.get(t.debtorId) && !data.debtors.get(t.debtorId)!.deletedAt)
    .sort((a, b) => (a.occurredAt < b.occurredAt ? 1 : -1)).slice(0, limit)
  return withBalance(list, all, t => t.debtorId, 'DEBT', t => data.debtors.get(t.debtorId)?.name ?? '')
}
export function recentSupplierTx(limit = 200): TxRow<SupplierTx>[] {
  const all = [...data.supplier_transactions.values()]
  const list = all.filter(t => !t.deletedAt && data.suppliers.get(t.supplierId) && !data.suppliers.get(t.supplierId)!.deletedAt)
    .sort((a, b) => (a.occurredAt < b.occurredAt ? 1 : -1)).slice(0, limit)
  return withBalance(list, all, t => t.supplierId, 'SUPPLY_BILL', t => data.suppliers.get(t.supplierId)?.name ?? '')
}
export function todayCount<T extends { occurredAt: string; deletedAt: string | null }>(m: Map<string, T>) {
  const d = new Date(); d.setHours(0, 0, 0, 0); const s = d.getTime()
  let n = 0; for (const t of m.values()) if (!t.deletedAt && (parseTime(t.occurredAt) ?? 0) >= s) n++
  return n
}
export { nowIso }
