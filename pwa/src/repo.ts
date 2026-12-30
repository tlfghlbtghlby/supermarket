import * as api from './api'
import * as st from './store'
import { data, Debtor, Tx, Supplier, SupplierTx, Rec } from './store'
import { getLicense, onLocalWrite } from './sync'
import { nowIso, parseTime, uuid, whatsappNumber, currencyLabel } from './util'
import { fillTemplate, DEF_MSG_DEBT, DEF_MSG_PAY } from './msgs'
import { getPref } from './prefs'

const ensureWritable = () => { if (!getLicense().active) throw new Error('readonly') }
const uid = () => api.ownerId() ?? (() => { throw new api.AuthError('سجّل الدخول أولاً') })()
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
  const row: Tx = { id, debtorId, type, amount, occurredAt: now, description, notes, paymentMethod: method, invoiceNumber: '', currency, createdBy: api.userId() ?? '', createdAt: now, updatedAt: null, deletedAt: null }
  await st.write('transactions', [row], [{ tbl: 'transactions', rowId: id, op: 'INSERT', payload: p }]); onLocalWrite(); return id
}
/** يضع طلب إرسال في السحابة، فيرسله هاتف المحل (الأندرويد) تلقائياً من رقم المحل */
export async function queueWa(phone: string, text: string) {
  const num = whatsappNumber(phone); if (num.length < 8) return false
  await api.insert('wa_outbox', { id: uuid(), owner_id: uid(), phone: num, text })
  return true
}
/** يسجّل حركة للزبون ثم يطلب إرسال رسالتها للزبون عبر هاتف المحل */
export async function addTxNotify(debtorId: string, type: 'DEBT' | 'PAYMENT', amount: number, method: string, description: string, notes: string, currency = '') {
  const id = await addTx(debtorId, type, amount, method, description, notes, currency)
  try {
    const d = data.debtors.get(debtorId); const phone = d?.phone || d?.phone2 || ''
    if (d && phone && getPref('wa_cloud', true)) {
      const same = [...data.transactions.values()].filter(x => x.debtorId === debtorId && !x.deletedAt && x.currency === currency)
      const after = same.reduce((a, x) => a + (x.type === 'DEBT' ? x.amount : -x.amount), 0)
      const before = after - (type === 'DEBT' ? amount : -amount)
      const tpl = String(getPref(type === 'DEBT' ? 'msg_debt' : 'msg_pay', '')).trim() || (type === 'DEBT' ? DEF_MSG_DEBT : DEF_MSG_PAY)
      const sh = data.shop
      await queueWa(phone, fillTemplate(tpl, d.name, sh?.storeName || 'المحل', amount, currency || currencyLabel(sh?.currency ?? ''), after, before, getPref('show_prev_debt', true)))
    }
  } catch { /* تعذر طلب الرسالة: الحركة محفوظة والإرسال اليدوي متاح */ }
  return id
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
  const row: SupplierTx = { id, supplierId, type, amount, occurredAt: now, description, notes, paymentMethod: method, invoiceNumber: invoice, currency, createdBy: api.userId() ?? '', createdAt: now, updatedAt: null, deletedAt: null }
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
export async function setSuppliersEnabled(on: boolean) {
  await api.setSuppliersEnabled(on)
  if (data.shop) await st.putShop({ ...data.shop, suppliersEnabled: on })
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

// ---------- سجلات عامة (منتجات، فواتير، صرفيات، ملاحظات) ----------
export type CartLine = { pid: string; name: string; price: number; qty: number; cost: number }
type RecOp = { tbl: string; rowId: string; op: 'INSERT' | 'PATCH'; payload: Record<string, unknown> }

export async function addRec(kind: string, d: Record<string, any>): Promise<string> {
  ensureWritable(); const id = uuid(), owner = uid(), now = nowIso()
  const row: Rec = { id, kind, data: d, createdBy: api.userId() ?? '', createdAt: now, updatedAt: null, deletedAt: null }
  await st.write('records', [row], [{ tbl: 'records', rowId: id, op: 'INSERT', payload: { id, owner_id: owner, kind, data: d } }]); onLocalWrite(); return id
}
export async function updateRec(id: string, d: Record<string, any>) {
  ensureWritable(); const cur = data.records.get(id); if (!cur) return
  await st.write('records', [{ ...cur, data: d }], [{ tbl: 'records', rowId: id, op: 'PATCH', payload: { data: d } }]); onLocalWrite()
}
export async function trashRec(id: string) {
  ensureWritable(); const cur = data.records.get(id); if (!cur) return; const ts = nowIso()
  await st.write('records', [{ ...cur, deletedAt: ts }], [{ tbl: 'records', rowId: id, op: 'PATCH', payload: { deleted_at: ts } }]); onLocalWrite()
}
/** تعديل مخزون عدة منتجات (delta بالسالب = نقص) وإرجاع الصفوف والعمليات */
function stockChanges(items: { pid: string; qty: number }[], sign: number): { rows: Rec[]; ops: RecOp[] } {
  const acc = new Map<string, number>()
  for (const i of items) if (i.pid) acc.set(i.pid, (acc.get(i.pid) ?? 0) + sign * i.qty)
  const rows: Rec[] = [], ops: RecOp[] = []
  for (const [pid, delta] of acc) {
    const cur = data.records.get(pid); if (!cur || cur.deletedAt) continue
    const nd = { ...cur.data, qty: (Number(cur.data.qty) || 0) + delta }
    rows.push({ ...cur, data: nd }); ops.push({ tbl: 'records', rowId: pid, op: 'PATCH', payload: { data: nd } })
  }
  return { rows, ops }
}
const itemsOf = (r: Rec) => (Array.isArray(r.data.items) ? r.data.items : []).map((i: any) => ({ pid: String(i.pid ?? ''), qty: Number(i.qty) || 0 }))

export async function trashInvoice(id: string) {
  ensureWritable(); const cur = data.records.get(id); if (!cur) return; const ts = nowIso()
  const ch = stockChanges(itemsOf(cur), cur.kind === 'sale' ? 1 : -1)
  await st.writeMany({ records: [{ ...cur, deletedAt: ts }, ...ch.rows] }, [{ tbl: 'records', rowId: id, op: 'PATCH', payload: { deleted_at: ts } }, ...ch.ops]); onLocalWrite()
}
export async function restoreRec(id: string) {
  ensureWritable(); const cur = data.records.get(id); if (!cur) return
  const ch = cur.kind === 'sale' || cur.kind === 'purchase' ? stockChanges(itemsOf(cur), cur.kind === 'sale' ? -1 : 1) : { rows: [], ops: [] as RecOp[] }
  await st.writeMany({ records: [{ ...cur, deletedAt: null }, ...ch.rows] }, [{ tbl: 'records', rowId: id, op: 'PATCH', payload: { deleted_at: null } }, ...ch.ops]); onLocalWrite()
}
export async function finishSale(lines: CartLine[], discount: number, customerId: string | null, customerName: string, credit: boolean): Promise<string> {
  ensureWritable(); if (!lines.length) throw new Error('empty')
  const sum = lines.reduce((a, l) => a + l.price * l.qty, 0), total = Math.max(0, sum - discount)
  const d = { total, discount, credit, customerId: customerId ?? '', customerName, items: lines.map(l => ({ pid: l.pid, name: l.name, price: l.price, qty: l.qty, cost: l.cost })) }
  const id = uuid(), owner = uid(), now = nowIso()
  const ch = stockChanges(lines, -1)
  const row: Rec = { id, kind: 'sale', data: d, createdBy: api.userId() ?? '', createdAt: now, updatedAt: null, deletedAt: null }
  await st.writeMany({ records: [row, ...ch.rows] }, [{ tbl: 'records', rowId: id, op: 'INSERT', payload: { id, owner_id: owner, kind: 'sale', data: d } }, ...ch.ops])
  if (credit && customerId && total > 0) await addTxNotify(customerId, 'DEBT', total, '', 'فاتورة بيع', '')
  onLocalWrite(); return id
}
export async function finishPurchase(lines: CartLine[], supplierId: string | null, supplierName: string, paid: number): Promise<string> {
  ensureWritable(); if (!lines.length) throw new Error('empty')
  const total = lines.reduce((a, l) => a + l.price * l.qty, 0)
  const d = { total, paid, supplierId: supplierId ?? '', supplierName, items: lines.map(l => ({ pid: l.pid, name: l.name, price: l.price, qty: l.qty })) }
  const id = uuid(), owner = uid(), now = nowIso()
  const ch = stockChanges(lines, 1)
  const row: Rec = { id, kind: 'purchase', data: d, createdBy: api.userId() ?? '', createdAt: now, updatedAt: null, deletedAt: null }
  await st.writeMany({ records: [row, ...ch.rows] }, [{ tbl: 'records', rowId: id, op: 'INSERT', payload: { id, owner_id: owner, kind: 'purchase', data: d } }, ...ch.ops])
  if (supplierId && total > 0) {
    await addSupplierTx(supplierId, 'SUPPLY_BILL', total, '', 'فاتورة شراء', '')
    if (paid > 0) await addSupplierTx(supplierId, 'SUPPLY_PAYMENT', Math.min(paid, total), 'CASH', 'دفعة عند الشراء', '')
  }
  onLocalWrite(); return id
}

export async function setWhatsappTemplate(msg: string) {
  ensureWritable(); const cur = data.shop; if (!cur) return
  await st.putShop({ ...cur, whatsappMessage: msg })
  await st.write('debtors', [], [{ tbl: 'shops', rowId: cur.ownerId, op: 'PATCH', payload: { whatsapp_message: msg } }]); onLocalWrite()
}
export async function deleteAccount(password: string) {
  await api.verifyPassword(password)
  const r = await api.fn('telegram', { action: 'delete_account', confirm: 'DELETE', password })
  if (r?.error) throw new Error('delete_failed')
}

// ---------- نسخة احتياطية (نفس صيغة تطبيق الهاتف) ----------
export function exportBackup(): string {
  const a = <T,>(m: Map<string, T>) => [...m.values()]
  return JSON.stringify({
    app: 'debtbook', version: 1, owner: api.userId() ?? '', exportedAt: nowIso(),
    customers: a(data.debtors).map(d => ({ id: d.id, name: d.name, phone: d.phone, phone2: d.phone2, address: d.address, notes: d.notes, creditLimit: d.creditLimit, deleted: !!d.deletedAt })),
    customerTransactions: a(data.transactions).map(t => ({ id: t.id, customerId: t.debtorId, type: t.type, amount: t.amount, date: t.occurredAt, description: t.description, notes: t.notes, method: t.paymentMethod, deleted: !!t.deletedAt })),
    suppliers: a(data.suppliers).map(d => ({ id: d.id, name: d.name, company: d.companyName, phone: d.phone, phone2: d.phone2, category: d.category, notes: d.notes, creditLimit: d.creditLimit, deleted: !!d.deletedAt })),
    supplierTransactions: a(data.supplier_transactions).map(t => ({ id: t.id, supplierId: t.supplierId, type: t.type, amount: t.amount, date: t.occurredAt, description: t.description, notes: t.notes, method: t.paymentMethod, deleted: !!t.deletedAt })),
    records: a(data.records).map(r => ({ id: r.id, kind: r.kind, data: r.data, createdAt: r.createdAt, deleted: !!r.deletedAt })),
  })
}
/** يعيد عدد العناصر المضافة. الموجود أو المحذوف في الملف يُتجاهل */
export async function importBackup(text: string): Promise<number> {
  ensureWritable()
  let root: any; try { root = JSON.parse(text) } catch { throw new Error('الملف غير صالح') }
  if (root?.app !== 'debtbook') throw new Error('هذا الملف ليس نسخة احتياطية من التطبيق')
  const owner = uid(), map = new Map<string, string>()
  // النسخة تُسترجع فقط إلى الحساب الذي خرجت منه
  if (typeof root.owner !== 'string' || !root.owner || (root.owner !== owner && root.owner !== api.userId())) throw new Error('هذه النسخة خرجت من حساب آخر، لا يمكن استرجاعها في هذا الحساب')
  const same = true
  const nid = (o: string) => (same ? o : map.get(o) ?? (map.set(o, uuid()), map.get(o)!))
  const arr = (k: string): any[] => (Array.isArray(root[k]) ? root[k] : [])
  const str = (v: unknown) => (typeof v === 'string' ? v : '')
  const puts: { debtors: Debtor[]; transactions: Tx[]; suppliers: Supplier[]; supplier_transactions: SupplierTx[]; records: Rec[] } = { debtors: [], transactions: [], suppliers: [], supplier_transactions: [], records: [] }
  const ops: { tbl: string; rowId: string; op: 'INSERT'; payload: Record<string, unknown> }[] = []
  const now = nowIso(); const credit = (v: any) => (typeof v === 'number' ? v : null)
  const debtorIds = new Set(data.debtors.keys()), supIds = new Set(data.suppliers.keys())
  for (const o of arr('customers')) {
    if (o.deleted) continue; const id = nid(str(o.id)); if (!id || debtorIds.has(id)) continue; debtorIds.add(id)
    const p: Record<string, unknown> = { id, owner_id: owner, name: str(o.name) }
    for (const [k, v] of [['phone', o.phone], ['phone2', o.phone2], ['address', o.address], ['notes', o.notes]] as const) if (str(v)) p[k] = str(v)
    if (credit(o.creditLimit) != null) p.credit_limit = o.creditLimit
    puts.debtors.push({ id, name: str(o.name), phone: str(o.phone), phone2: str(o.phone2), address: str(o.address), notes: str(o.notes), creditLimit: credit(o.creditLimit), createdAt: now, updatedAt: null, deletedAt: null })
    ops.push({ tbl: 'debtors', rowId: id, op: 'INSERT', payload: p })
  }
  for (const o of arr('customerTransactions')) {
    if (o.deleted) continue; const id = nid(str(o.id)), did = nid(str(o.customerId)); if (!debtorIds.has(did) || typeof o.amount !== 'number' || data.transactions.has(id)) continue
    const date = str(o.date) || now; const p: Record<string, unknown> = { id, owner_id: owner, debtor_id: did, type: str(o.type), amount: o.amount, occurred_at: date }
    for (const [k, v] of [['payment_method', o.method], ['description', o.description], ['notes', o.notes]] as const) if (str(v)) p[k] = str(v)
    puts.transactions.push({ id, debtorId: did, type: str(o.type) as Tx['type'], amount: o.amount, occurredAt: date, description: str(o.description), notes: str(o.notes), paymentMethod: str(o.method), invoiceNumber: '', currency: '', createdAt: now, updatedAt: null, deletedAt: null })
    ops.push({ tbl: 'transactions', rowId: id, op: 'INSERT', payload: p })
  }
  for (const o of arr('suppliers')) {
    if (o.deleted) continue; const id = nid(str(o.id)); if (!id || supIds.has(id)) continue; supIds.add(id)
    const p: Record<string, unknown> = { id, owner_id: owner, name: str(o.name) }
    for (const [k, v] of [['company_name', o.company], ['phone', o.phone], ['phone2', o.phone2], ['category', o.category], ['notes', o.notes]] as const) if (str(v)) p[k] = str(v)
    if (credit(o.creditLimit) != null) p.credit_limit = o.creditLimit
    puts.suppliers.push({ id, name: str(o.name), companyName: str(o.company), phone: str(o.phone), phone2: str(o.phone2), category: str(o.category), notes: str(o.notes), creditLimit: credit(o.creditLimit), createdAt: now, updatedAt: null, deletedAt: null })
    ops.push({ tbl: 'suppliers', rowId: id, op: 'INSERT', payload: p })
  }
  for (const o of arr('supplierTransactions')) {
    if (o.deleted) continue; const id = nid(str(o.id)), sid = nid(str(o.supplierId)); if (!supIds.has(sid) || typeof o.amount !== 'number' || data.supplier_transactions.has(id)) continue
    const date = str(o.date) || now; const p: Record<string, unknown> = { id, owner_id: owner, supplier_id: sid, type: str(o.type), amount: o.amount, occurred_at: date }
    for (const [k, v] of [['payment_method', o.method], ['description', o.description], ['notes', o.notes]] as const) if (str(v)) p[k] = str(v)
    puts.supplier_transactions.push({ id, supplierId: sid, type: str(o.type) as SupplierTx['type'], amount: o.amount, occurredAt: date, description: str(o.description), notes: str(o.notes), paymentMethod: str(o.method), invoiceNumber: '', currency: '', createdAt: now, updatedAt: null, deletedAt: null })
    ops.push({ tbl: 'supplier_transactions', rowId: id, op: 'INSERT', payload: p })
  }
  for (const o of arr('records')) {
    if (o.deleted || !str(o.kind) || typeof o.data !== 'object' || !o.data) continue; const id = nid(str(o.id)); if (!id || data.records.has(id)) continue
    puts.records.push({ id, kind: str(o.kind), data: o.data, createdAt: str(o.createdAt) || now, updatedAt: null, deletedAt: null })
    ops.push({ tbl: 'records', rowId: id, op: 'INSERT', payload: { id, owner_id: owner, kind: str(o.kind), data: o.data } })
  }
  if (!ops.length) return 0
  await st.writeMany(puts, ops); onLocalWrite(); return ops.length
}
