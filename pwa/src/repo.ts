import * as api from './api'
import * as st from './store'
import { data, Debtor, Tx, Supplier, SupplierTx } from './store'
import { getLicense, onLocalWrite } from './sync'
import { nowIso, parseTime, uuid } from './util'

const ensureWritable = () => { if (!getLicense().active) throw new Error('readonly') }
const uid = () => api.userId() ?? (() => { throw new api.AuthError('سجّل الدخول أولاً') })()
const ne = (o: Record<string, unknown>, k: string, v: string) => { if (v) o[k] = v }

export async function addDebtor(name: string, phone: string, address: string, notes: string, credit: number | null, phone2 = '') {
  ensureWritable(); const id = uuid(), owner = uid(), now = nowIso()
  const p: Record<string, unknown> = { id, owner_id: owner, name }
  ne(p, 'phone', phone); ne(p, 'phone2', phone2); ne(p, 'address', address); ne(p, 'notes', notes); if (credit != null) p.credit_limit = credit
  const row: Debtor = { id, name, phone, phone2, address, notes, creditLimit: credit, createdAt: now, updatedAt: null, deletedAt: null }
  await st.write('debtors', [row], [{ tbl: 'debtors', rowId: id, op: 'INSERT', payload: p }]); onLocalWrite(); return id
}
export async function updateDebtor(id: string, name: string, phone: string, address: string, notes: string, credit: number | null, phone2 = '') {
  ensureWritable(); const cur = data.debtors.get(id); if (!cur) return
  await st.write('debtors', [{ ...cur, name, phone, phone2, address, notes, creditLimit: credit }],
    [{ tbl: 'debtors', rowId: id, op: 'PATCH', payload: { name, phone, phone2, address, notes, credit_limit: credit } }]); onLocalWrite()
}
export async function trashDebtor(id: string) {
  ensureWritable(); const ts = nowIso(); const cur = data.debtors.get(id); if (!cur) return
  const txs = [...data.transactions.values()].filter(t => t.debtorId === id && !t.deletedAt).map(t => ({ ...t, deletedAt: ts }))
  await st.writeMany({ debtors: [{ ...cur, deletedAt: ts }], transactions: txs }, [{ tbl: 'debtors', rowId: id, op: 'PATCH', payload: { deleted_at: ts } }]); onLocalWrite()
}
export async function restoreDebtor(id: string) {
  ensureWritable(); const cur = data.debtors.get(id); if (!cur) return
  const dt = parseTime(cur.deletedAt)
  const txs = [...data.transactions.values()].filter(t => t.debtorId === id && t.deletedAt && parseTime(t.deletedAt) === dt).map(t => ({ ...t, deletedAt: null }))
  await st.writeMany({ debtors: [{ ...cur, deletedAt: null }], transactions: txs }, [{ tbl: 'debtors', rowId: id, op: 'PATCH', payload: { deleted_at: null } }]); onLocalWrite()
}
export async function addTx(debtorId: string, type: 'DEBT' | 'PAYMENT', amount: number, method: string, description: string, notes: string, currency = '') {
  ensureWritable(); if (!(amount > 0)) throw new Error('amount'); const id = uuid(), owner = uid(), now = nowIso()
  const p: Record<string, unknown> = { id, owner_id: owner, debtor_id: debtorId, type, amount, occurred_at: now }
  ne(p, 'payment_method', method); ne(p, 'description', description); ne(p, 'notes', notes); ne(p, 'currency', currency)
  const row: Tx = { id, debtorId, type, amount, occurredAt: now, description, notes, paymentMethod: method, invoiceNumber: '', currency, createdAt: now, updatedAt: null, deletedAt: null }
  await st.write('transactions', [row], [{ tbl: 'transactions', rowId: id, op: 'INSERT', payload: p }]); onLocalWrite(); return id
}
export async function trashTx(id: string) {
  ensureWritable(); const cur = data.transactions.get(id); if (!cur) return; const ts = nowIso()
  await st.write('transactions', [{ ...cur, deletedAt: ts }], [{ tbl: 'transactions', rowId: id, op: 'PATCH', payload: { deleted_at: ts } }]); onLocalWrite()
}
export async function restoreTx(id: string) {
  ensureWritable(); const cur = data.transactions.get(id); if (!cur) return
  await st.write('transactions', [{ ...cur, deletedAt: null }], [{ tbl: 'transactions', rowId: id, op: 'PATCH', payload: { deleted_at: null } }]); onLocalWrite()
}

export async function addSupplier(name: string, company: string, phone: string, phone2: string, category: string, notes: string, credit: number | null) {
  ensureWritable(); const id = uuid(), owner = uid(), now = nowIso()
  const p: Record<string, unknown> = { id, owner_id: owner, name }
  ne(p, 'company_name', company); ne(p, 'phone', phone); ne(p, 'phone2', phone2); ne(p, 'category', category); ne(p, 'notes', notes); if (credit != null) p.credit_limit = credit
  const row: Supplier = { id, name, companyName: company, phone, phone2, category, notes, creditLimit: credit, createdAt: now, updatedAt: null, deletedAt: null }
  await st.write('suppliers', [row], [{ tbl: 'suppliers', rowId: id, op: 'INSERT', payload: p }]); onLocalWrite(); return id
}
export async function updateSupplier(id: string, name: string, company: string, phone: string, phone2: string, category: string, notes: string, credit: number | null) {
  ensureWritable(); const cur = data.suppliers.get(id); if (!cur) return
  await st.write('suppliers', [{ ...cur, name, companyName: company, phone, phone2, category, notes, creditLimit: credit }],
    [{ tbl: 'suppliers', rowId: id, op: 'PATCH', payload: { name, company_name: company, phone, phone2, category, notes, credit_limit: credit } }]); onLocalWrite()
}
export async function trashSupplier(id: string) {
  ensureWritable(); const ts = nowIso(); const cur = data.suppliers.get(id); if (!cur) return
  const txs = [...data.supplier_transactions.values()].filter(t => t.supplierId === id && !t.deletedAt).map(t => ({ ...t, deletedAt: ts }))
  await st.writeMany({ suppliers: [{ ...cur, deletedAt: ts }], supplier_transactions: txs }, [{ tbl: 'suppliers', rowId: id, op: 'PATCH', payload: { deleted_at: ts } }]); onLocalWrite()
}
export async function restoreSupplier(id: string) {
  ensureWritable(); const cur = data.suppliers.get(id); if (!cur) return
  const dt = parseTime(cur.deletedAt)
  const txs = [...data.supplier_transactions.values()].filter(t => t.supplierId === id && t.deletedAt && parseTime(t.deletedAt) === dt).map(t => ({ ...t, deletedAt: null }))
  await st.writeMany({ suppliers: [{ ...cur, deletedAt: null }], supplier_transactions: txs }, [{ tbl: 'suppliers', rowId: id, op: 'PATCH', payload: { deleted_at: null } }]); onLocalWrite()
}
export async function addSupplierTx(supplierId: string, type: 'SUPPLY_BILL' | 'SUPPLY_PAYMENT', amount: number, method: string, description: string, notes: string, invoice = '', currency = '') {
  ensureWritable(); if (!(amount > 0)) throw new Error('amount'); const id = uuid(), owner = uid(), now = nowIso()
  const p: Record<string, unknown> = { id, owner_id: owner, supplier_id: supplierId, type, amount, occurred_at: now }
  ne(p, 'payment_method', method); ne(p, 'description', description); ne(p, 'notes', notes); ne(p, 'invoice_number', invoice); ne(p, 'currency', currency)
  const row: SupplierTx = { id, supplierId, type, amount, occurredAt: now, description, notes, paymentMethod: method, invoiceNumber: invoice, currency, createdAt: now, updatedAt: null, deletedAt: null }
  await st.write('supplier_transactions', [row], [{ tbl: 'supplier_transactions', rowId: id, op: 'INSERT', payload: p }]); onLocalWrite(); return id
}
export async function trashSupplierTx(id: string) {
  ensureWritable(); const cur = data.supplier_transactions.get(id); if (!cur) return; const ts = nowIso()
  await st.write('supplier_transactions', [{ ...cur, deletedAt: ts }], [{ tbl: 'supplier_transactions', rowId: id, op: 'PATCH', payload: { deleted_at: ts } }]); onLocalWrite()
}
export async function restoreSupplierTx(id: string) {
  ensureWritable(); const cur = data.supplier_transactions.get(id); if (!cur) return
  await st.write('supplier_transactions', [{ ...cur, deletedAt: null }], [{ tbl: 'supplier_transactions', rowId: id, op: 'PATCH', payload: { deleted_at: null } }]); onLocalWrite()
}
export async function updateShop(f: { storeName: string; ownerName: string; phone: string; address: string; currency: string }) {
  ensureWritable(); const cur = data.shop; if (!cur) return
  await st.putShop({ ...cur, ...f })
  await st.write('debtors', [], [{ tbl: 'shops', rowId: cur.ownerId, op: 'PATCH', payload: { store_name: f.storeName, owner_name: f.ownerName, phone: f.phone, address: f.address, currency: f.currency } }]); onLocalWrite()
}
export async function setShopFlag(col: 'enable_daily_report', key: 'dailyReport', on: boolean) {
  ensureWritable(); const cur = data.shop; if (!cur) return
  await st.putShop({ ...cur, [key]: on })
  await st.write('debtors', [], [{ tbl: 'shops', rowId: cur.ownerId, op: 'PATCH', payload: { [col]: on } }]); onLocalWrite()
}
