import { useEffect, useMemo, useRef, useState } from 'react'
import * as api from './api'
import * as repo from './repo'
import { suppliersOn, data, useVersion, debtorRows, supplierRows, Rec } from './store'
import { getLicense } from './sync'
import { Icon, Dialog, Confirm, Field, TopBar, StatTile, say } from './ui'
import { currencyLabel, fmtDateTime, fmtMoney, fmtQty, parseAmount } from './util'
import type { Nav } from './screens'

const cur = () => currencyLabel(data.shop?.currency ?? '')
async function run(f: () => Promise<unknown>, ok?: string) {
  try { await f(); if (ok) say(ok) } catch (e) { say(api.friendlyError(e)) }
}
const guard = (f: () => void) => { if (getLicense().active) f(); else say('انتهى الاشتراك، التطبيق بوضع المعاينة فقط') }
const recsOf = (kind: string): Rec[] => [...data.records.values()].filter(r => r.kind === kind && !r.deletedAt).sort((a, b) => b.createdAt.localeCompare(a.createdAt))
export type Prod = { id: string; name: string; buy: number; sell: number; qty: number; barcode: string; expiry: string; notes: string }
const prodOf = (r: Rec): Prod => ({ id: r.id, name: String(r.data.name ?? ''), buy: Number(r.data.buy) || 0, sell: Number(r.data.sell) || 0, qty: Number(r.data.qty) || 0, barcode: String(r.data.barcode ?? ''), expiry: String(r.data.expiry ?? ''), notes: String(r.data.notes ?? '') })
const products = () => recsOf('product').map(prodOf).sort((a, b) => a.name.localeCompare(b.name, 'ar'))
const num = (n: number) => (n === 0 ? '' : String(Math.round(n * 1000) / 1000))

function periodStart(p: string): number | null {
  const d = new Date()
  if (p === 'DAY') { d.setHours(0, 0, 0, 0); return d.getTime() }
  if (p === 'WEEK') return Date.now() - 7 * 864e5
  if (p === 'MONTH') return Date.now() - 30 * 864e5
  return null
}
const inPeriod = (r: Rec, s: number | null) => s == null || Date.parse(r.createdAt) >= s

function ean13() {
  let base = '20'; for (let i = 0; i < 10; i++) base += Math.floor(Math.random() * 10)
  let sum = 0; for (let i = 0; i < base.length; i++) sum += Number(base[i]) * (i % 2 === 0 ? 1 : 3)
  return base + ((10 - (sum % 10)) % 10)
}
function beep() {
  try {
    const C = window.AudioContext || (window as any).webkitAudioContext; const c = new C(); const o = c.createOscillator()
    o.frequency.value = 1100; o.connect(c.destination); o.start(); setTimeout(() => { o.stop(); void c.close() }, 110)
  } catch { /* لا صوت */ }
}

/** طباعة وصل عبر نافذة الطباعة في المتصفح (طابعة الشبكة أو حفظ PDF) */
function printReceipt(r: { items: { name: string; price: number; qty: number }[]; discount: number; total: number; who: string; at: string; title: string }) {
  const c = cur(); const shop = data.shop?.storeName || ''
  const rows = r.items.map(i => `<tr><td>${esc(i.name)}</td><td>${fmtQty(i.qty)}</td><td>${fmtMoney(i.price * i.qty)}</td></tr>`).join('')
  const html = `<html dir="rtl"><head><meta charset="utf-8"><style>body{font-family:Tahoma,Arial,sans-serif;width:72mm;margin:0 auto;font-size:13px}h2,p{text-align:center;margin:4px 0}table{width:100%;border-collapse:collapse}td{padding:3px 0;border-bottom:1px dashed #999}td:nth-child(n+2){text-align:center}.t{font-weight:700;font-size:16px;margin-top:8px}</style></head><body>
    <h2>${esc(shop)}</h2><p>${esc(r.title)}</p><p>${esc(fmtDateTime(r.at))}</p>${r.who ? `<p>${esc(r.who)}</p>` : ''}
    <table><tr><th align="right">الصنف</th><th>الكمية</th><th>المبلغ</th></tr>${rows}</table>
    ${r.discount > 0 ? `<p>الخصم: ${fmtMoney(r.discount)} ${esc(c)}</p>` : ''}<p class="t">الإجمالي: ${fmtMoney(r.total)} ${esc(c)}</p><p>شكراً لزيارتكم</p></body></html>`
  const f = document.createElement('iframe'); f.style.cssText = 'position:fixed;width:0;height:0;border:0;right:0;bottom:0'; document.body.appendChild(f)
  f.contentDocument!.open(); f.contentDocument!.write(html); f.contentDocument!.close()
  setTimeout(() => { f.contentWindow?.focus(); f.contentWindow?.print(); setTimeout(() => f.remove(), 2000) }, 250)
}
const esc = (s: string) => s.replace(/[&<>"']/g, ch => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[ch]!))

// قراءة الباركود بالكاميرا عند دعم المتصفح (أندرويد/كروم). في سفاري الآيفون استخدم جهاز باركود أو اكتب الرقم.
const camOk = typeof window !== 'undefined' && 'BarcodeDetector' in window
function CamScan({ onCode, onClose }: { onCode: (c: string) => void; onClose: () => void }) {
  const vid = useRef<HTMLVideoElement>(null)
  useEffect(() => {
    let stop = false; let stream: MediaStream | null = null
    void (async () => {
      try {
        stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' } })
        if (!vid.current) return; vid.current.srcObject = stream; await vid.current.play()
        const det = new (window as any).BarcodeDetector()
        const tick = async () => {
          if (stop || !vid.current) return
          try { const r = await det.detect(vid.current); if (r[0]?.rawValue) { onCode(r[0].rawValue); return } } catch { /* تجاهل */ }
          setTimeout(tick, 250)
        }
        void tick()
      } catch { say('تعذّر تشغيل الكاميرا، اسمح للموقع باستخدامها'); onClose() }
    })()
    return () => { stop = true; stream?.getTracks().forEach(t => t.stop()) }
  }, [])
  return <Dialog title="وجّه الكاميرا نحو الباركود" onClose={onClose} actions={<button className="btn out" onClick={onClose}>إغلاق</button>}>
    <video ref={vid} playsInline muted style={{ width: '100%', borderRadius: 14, background: '#000' }} /></Dialog>
}

export const POS_ITEMS: [string, string, string, boolean][] = [
  ['reports', 'مركز التقارير', 'chart', true], ['expenses', 'الصرفيات', 'cash', true], ['notes', 'الملاحظات', 'note', false],
  ['quick', 'بيع سريع', 'cart', false], ['purchases', 'المشتريات', 'truck', false], ['products', 'المنتجات', 'box', false],
  ['sales', 'المبيعات', 'receipt', false],
]

export function PosScreen({ k, nav }: { k: string; nav: Nav }) {
  useVersion()
  switch (k) {
    case 'products': return <ProductsScreen nav={nav} />
    case 'quick': return <CartScreen mode="sale" nav={nav} />
    case 'purchase_new': return <CartScreen mode="purchase" nav={nav} />
    case 'sales': return <InvoicesScreen kind="sale" nav={nav} />
    case 'purchases': return <InvoicesScreen kind="purchase" nav={nav} />
    case 'expenses': return <ExpensesScreen nav={nav} />
    case 'notes': return <NotesScreen nav={nav} />
    case 'reports': return <ReportsScreen nav={nav} />
    default: return null
  }
}

// ---------------- المنتجات ----------------
function ProductsScreen({ nav }: { nav: Nav }) {
  const list0 = products(); const c = cur()
  const [q, setQ] = useState(''); const [filter, setFilter] = useState('ALL')
  const [edit, setEdit] = useState<Prod | 'new' | null>(null); const [del, setDel] = useState<Prod | null>(null)
  const soon = new Date(Date.now() + 30 * 864e5).toISOString().slice(0, 10)
  const list = list0.filter(p => (!q.trim() || p.name.toLowerCase().includes(q.trim().toLowerCase()) || p.barcode.includes(q.trim())) &&
    (filter === 'OUT' ? p.qty <= 0 : filter === 'EXP' ? !!p.expiry && p.expiry <= soon : true))
  return <div className="page"><TopBar title={`المنتجات (${list0.length})`} onBack={nav.back} />
    <div style={{ padding: '0 16px' }}><div className="search"><Icon n="search" /><input className="input" placeholder="ابحث بالاسم أو الباركود" value={q} onChange={e => setQ(e.target.value)} /></div>
      <div className="chips">{([['ALL', 'الكل'], ['OUT', 'نافد'], ['EXP', 'قارب الانتهاء']] as const).map(([k, l]) => <button key={k} className={'chip' + (filter === k ? ' on' : '')} onClick={() => setFilter(k)}>{l}</button>)}</div></div>
    <div className="scroll stack">{!list.length && <div className="empty">لا توجد منتجات</div>}
      {list.map(p => <div key={p.id} className="card" style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
        <div className="grow"><div className="name">{p.name}</div>
          <div className="muted small">البيع: {fmtMoney(p.sell)} {c}{api.can('reports') && ` • الشراء: ${fmtMoney(p.buy)} ${c}`}</div>
          <div className={'small ' + (p.qty <= 0 ? 'red' : 'green')}>الكمية: {fmtQty(p.qty)}</div>
          {p.barcode && <div className="muted small">الباركود: {p.barcode}</div>}
          {p.expiry && <div className={'small ' + (p.expiry <= soon ? 'red' : 'muted')}>الانتهاء: {p.expiry}</div>}</div>
        <button className="icon-btn" onClick={() => guard(() => setEdit(p))} aria-label="تعديل"><Icon n="edit" /></button>
        <button className="icon-btn" onClick={() => guard(() => setDel(p))} aria-label="حذف"><Icon n="trash" /></button></div>)}</div>
    <button className="fab ext" onClick={() => guard(() => setEdit('new'))}><Icon n="plus" />منتج جديد</button>
    {edit && <ProductDialog init={edit === 'new' ? null : edit} all={list0} onClose={() => setEdit(null)} />}
    {del && <Confirm danger title="حذف المنتج" text={`سيُحذف المنتج «${del.name}» من القائمة.`} ok="حذف" onClose={() => setDel(null)} onOk={() => run(() => repo.trashRec(del.id))} />}
  </div>
}

function ProductDialog({ init, all, onClose }: { init: Prod | null; all: Prod[]; onClose: () => void }) {
  const [name, setName] = useState(init?.name ?? ''); const [buy, setBuy] = useState(num(init?.buy ?? 0)); const [sell, setSell] = useState(num(init?.sell ?? 0))
  const [qty, setQty] = useState(init ? String(init.qty) : ''); const [barcode, setBarcode] = useState(init?.barcode ?? '')
  const [expiry, setExpiry] = useState(init?.expiry ?? ''); const [notes, setNotes] = useState(init?.notes ?? '')
  const [again, setAgain] = useState(false); const [err, setErr] = useState(''); const [cam, setCam] = useState(false)
  const addFrac = (f: number) => setQty(String(Math.round(Math.max(0, (parseAmount(qty) ?? 0) + f) * 1000) / 1000))
  async function save() {
    if (!name.trim()) { setErr('اكتب اسم المنتج'); return }
    const code = barcode.trim()
    if (code && all.some(p => p.barcode === code && p.id !== init?.id)) { setErr('هذا الباركود مستخدم لمنتج آخر'); return }
    if (expiry.trim() && !/^\d{4}-\d{2}-\d{2}$/.test(expiry.trim())) { setErr('اكتب التاريخ هكذا: 2026-12-31'); return }
    const d = { name: name.trim(), buy: parseAmount(buy) ?? 0, sell: parseAmount(sell) ?? 0, qty: parseAmount(qty) ?? 0, barcode: code, expiry: expiry.trim(), notes: notes.trim() }
    try {
      if (init) await repo.updateRec(init.id, d); else await repo.addRec('product', d)
      say(init ? 'تم الحفظ' : 'تمت إضافة المنتج')
      if (!init && again) { setName(''); setBuy(''); setSell(''); setQty(''); setBarcode(''); setExpiry(''); setNotes(''); setErr('') } else onClose()
    } catch (e) { setErr(api.friendlyError(e)) }
  }
  return <Dialog title={init ? 'تعديل المنتج' : 'إضافة منتج'} onClose={onClose} actions={<><button className="btn out" onClick={onClose}>إلغاء</button><button className="btn" onClick={save}>حفظ</button></>}>
    <Field label="اسم المنتج" value={name} onChange={setName} />
    <div className="row">{api.can('reports') && <div><Field label="سعر الشراء" value={buy} onChange={setBuy} inputMode="decimal" /></div>}<div><Field label="سعر البيع" value={sell} onChange={setSell} inputMode="decimal" /></div></div>
    <Field label="الكمية" value={qty} onChange={setQty} inputMode="decimal" />
    <div className="chips">{([['½', .5], ['⅓', 1 / 3], ['¼', .25], ['¾', .75]] as const).map(([l, v]) => <button key={l} className="chip" onClick={() => addFrac(v)}>{l}</button>)}</div>
    <Field label="الباركود" value={barcode} onChange={setBarcode} inputMode="numeric" />
    <div className="chips"><button className="chip" onClick={() => setBarcode(ean13())}>توليد باركود</button>{camOk && <button className="chip" onClick={() => setCam(true)}>قراءة بالكاميرا</button>}</div>
    <Field label="تاريخ الانتهاء (2026-12-31)" value={expiry} onChange={setExpiry} inputMode="numeric" />
    <Field label="ملاحظات" value={notes} onChange={setNotes} />
    {!init && <label className="list-item" style={{ padding: '10px 0' }}><span className="grow">إضافة منتج آخر بعد الحفظ</span><input type="checkbox" checked={again} onChange={e => setAgain(e.target.checked)} /></label>}
    {err && <div className="err">{err}</div>}
    {cam && <CamScan onCode={c => { setBarcode(c); setCam(false) }} onClose={() => setCam(false)} />}
  </Dialog>
}

// ---------------- البيع السريع / فاتورة الشراء ----------------
function CartScreen({ mode, nav }: { mode: 'sale' | 'purchase'; nav: Nav }) {
  const sale = mode === 'sale'; const c = cur()
  const prods = products(); const debtors = debtorRows().sort((a, b) => a.name.localeCompare(b.name, 'ar')); const sups = supplierRows().sort((a, b) => a.name.localeCompare(b.name, 'ar'))
  const [q, setQ] = useState(''); const [scan, setScan] = useState(false); const [cam, setCam] = useState(false)
  const [cart, setCart] = useState<repo.CartLine[]>([]); const [discount, setDiscount] = useState(''); const [credit, setCredit] = useState(false)
  const [customer, setCustomer] = useState(''); const [supplier, setSupplier] = useState(''); const [paid, setPaid] = useState(''); const [busy, setBusy] = useState(false)
  const list = prods.filter(p => !q.trim() || p.name.toLowerCase().includes(q.trim().toLowerCase()) || p.barcode.includes(q.trim())).slice(0, 60)
  function add(p: Prod) {
    setCart(cs => cs.some(l => l.pid === p.id) ? cs.map(l => l.pid === p.id ? { ...l, qty: l.qty + 1 } : l) : [...cs, { pid: p.id, name: p.name, price: sale ? p.sell : p.buy, qty: 1, cost: p.buy }])
  }
  function tryCode(t: string) {
    const code = t.trim(); if (code.length < 6) return false
    const p = prods.find(x => x.barcode === code); if (!p) return false
    add(p); beep(); return true
  }
  const step = (pid: string, d: number) => setCart(cs => cs.flatMap(l => l.pid !== pid ? [l] : l.qty + d <= 0 ? [] : [{ ...l, qty: l.qty + d }]))
  const sum = cart.reduce((a, l) => a + l.price * l.qty, 0)
  const disc = sale ? Math.min(Math.max(parseAmount(discount) ?? 0, 0), sum) : 0
  const total = sum - disc
  async function finish(print: boolean) {
    if (!getLicense().active) { say('انتهى الاشتراك، التطبيق بوضع المعاينة فقط'); return }
    if (!cart.length) { say('أضف منتجات للفاتورة أولاً'); return }
    if (sale && credit && !customer) { say('اختر الزبون للبيع بالدين'); return }
    setBusy(true)
    try {
      const lines = cart
      if (sale) {
        const cu = debtors.find(d => d.id === customer)
        await repo.finishSale(lines, disc, credit ? cu?.id ?? null : null, credit ? cu?.name ?? '' : '', credit)
        if (print) printReceipt({ items: lines, discount: disc, total, who: credit ? cu?.name ?? '' : '', at: new Date().toISOString(), title: 'فاتورة بيع' })
        say('تم حفظ الفاتورة')
      } else {
        const s = sups.find(x => x.id === supplier)
        await repo.finishPurchase(lines, s?.id ?? null, s?.name ?? '', parseAmount(paid) ?? 0); say('تم حفظ فاتورة الشراء')
      }
      setCart([]); setDiscount(''); setCredit(false); setCustomer(''); setSupplier(''); setPaid(''); setQ('')
    } catch (e) { say(api.friendlyError(e)) } finally { setBusy(false) }
  }
  return <div className="page"><TopBar title={sale ? (scan ? 'بيع بجهاز الباركود' : 'بيع سريع') : 'فاتورة شراء'} onBack={nav.back}>
    {camOk && <button className="icon-btn" onClick={() => setCam(true)} aria-label="قراءة بالكاميرا"><Icon n="scan" /></button>}
    {sale && <button className="icon-btn" style={{ color: scan ? 'var(--green)' : undefined }} onClick={() => { setScan(s => !s); setQ('') }} aria-label="وضع الباركود"><Icon n="scan" /></button>}</TopBar>
    <div style={{ padding: '0 16px' }}><div className="search"><Icon n={scan ? 'scan' : 'search'} />
      <input className="input" autoFocus={scan} inputMode={scan ? 'none' : 'text'} placeholder={scan ? 'امسح الباركود بالجهاز...' : 'ابحث عن منتج بالاسم أو الباركود'} value={q}
        onChange={e => { const v = e.target.value; setQ(v); if (v.length >= 8 && tryCode(v)) setQ('') }}
        onKeyDown={e => { if (e.key === 'Enter' && tryCode(q)) setQ('') }} /></div></div>
    <div className="scroll stack" style={{ paddingBottom: 12 }}>
      {!prods.length && <div className="empty">لا توجد منتجات بعد، أضفها من واجهة المنتجات</div>}
      {list.map(p => <button key={p.id} className="nav" onClick={() => add(p)}><div className="grow right" style={{ textAlign: 'start' }}><div className="name">{p.name}</div>
        <div className={'small ' + (p.qty <= 0 ? 'red' : 'muted')}>المتوفر: {fmtQty(p.qty)}</div></div><b style={{ color: 'var(--blue)' }}>{fmtMoney(sale ? p.sell : p.buy)} {c}</b></button>)}</div>
    <div className="cartbar">
      <b>الفاتورة ({cart.length})</b>
      <div style={{ maxHeight: 150, overflowY: 'auto' }}>{cart.map(l => <div key={l.pid} className="list-item" style={{ padding: '2px 0' }}>
        <span className="grow" style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>{l.name}</span>
        <button className="icon-btn sm" onClick={() => step(l.pid, -1)} aria-label="نقص"><Icon n="minus" size={18} /></button><span>{fmtQty(l.qty)}</span>
        <button className="icon-btn sm" onClick={() => step(l.pid, 1)} aria-label="زيادة"><Icon n="plus" size={18} /></button>
        <b style={{ minWidth: 64, textAlign: 'end' }}>{fmtMoney(l.price * l.qty)}</b></div>)}</div>
      {sale ? <>
        <div className="row" style={{ alignItems: 'center' }}><input className="input" placeholder="خصم" inputMode="decimal" value={discount} onChange={e => setDiscount(e.target.value)} />
          <div className="chips" style={{ margin: 0, flex: 'none' }}><button className={'chip' + (!credit ? ' on' : '')} onClick={() => setCredit(false)}>نقدي</button><button className={'chip' + (credit ? ' on' : '')} onClick={() => setCredit(true)}>آجل</button></div></div>
        {credit && <select className="input" value={customer} onChange={e => setCustomer(e.target.value)}><option value="">اختر الزبون</option>{debtors.map(d => <option key={d.id} value={d.id}>{d.name}</option>)}</select>}
      </> : <>
        {suppliersOn() && <><select className="input" value={supplier} onChange={e => setSupplier(e.target.value)}><option value="">المورد (اختياري)</option>{sups.map(s => <option key={s.id} value={s.id}>{s.name}</option>)}</select>
        {supplier && <input className="input" placeholder="المدفوع للمورد الآن" inputMode="decimal" value={paid} onChange={e => setPaid(e.target.value)} />}</>}</>}
      <div style={{ fontSize: 22, fontWeight: 700, color: 'var(--blue)' }}>الإجمالي: {fmtMoney(total)} {c}</div>
      <div className="row"><button className="btn" disabled={busy} onClick={() => finish(false)}>{sale ? 'إنهاء فقط' : 'حفظ الفاتورة'}</button>
        {sale && <button className="btn out" disabled={busy} onClick={() => finish(true)}>إنهاء وطباعة</button>}</div></div>
    {cam && <CamScan onCode={code => { if (!tryCode(code)) say('لا يوجد منتج بهذا الباركود'); setCam(false) }} onClose={() => setCam(false)} />}
  </div>
}

// ---------------- الفواتير ----------------
function InvoicesScreen({ kind, nav }: { kind: 'sale' | 'purchase'; nav: Nav }) {
  const sale = kind === 'sale'; const c = cur(); const recs = recsOf(kind)
  const [show, setShow] = useState<Rec | null>(null); const [del, setDel] = useState<Rec | null>(null)
  const ds = periodStart('DAY'); const today = recs.filter(r => inPeriod(r, ds)).reduce((a, r) => a + (Number(r.data.total) || 0), 0)
  return <div className="page"><TopBar title={sale ? 'المبيعات' : 'المشتريات'} onBack={nav.back} />
    <div className="scroll stack"><StatTile value={`${fmtMoney(today)} ${c}`} label={sale ? 'مبيعات اليوم' : 'مشتريات اليوم'} icon={sale ? 'receipt' : 'cart'} hidden={false} />
      {!recs.length && <div className="empty">لا توجد فواتير بعد</div>}
      {recs.map(r => { const who = String(sale ? r.data.customerName ?? '' : r.data.supplierName ?? ''); const sub = [who, sale && r.data.credit ? 'آجل' : ''].filter(Boolean).join(' • ')
        return <div key={r.id} className="card" style={{ display: 'flex', alignItems: 'center' }} onClick={() => setShow(r)}>
          <div className="grow"><b style={{ color: 'var(--blue)' }}>{fmtMoney(Number(r.data.total) || 0)} {c}</b><div className="muted small">{fmtDateTime(r.createdAt)}</div>{sub && <div className="small">{sub}</div>}</div>
          <button className="icon-btn" onClick={e => { e.stopPropagation(); guard(() => setDel(r)) }} aria-label="حذف"><Icon n="trash" /></button></div> })}</div>
    <button className="fab ext" onClick={() => nav.push({ k: 'pos', key: sale ? 'quick' : 'purchase_new' })}><Icon n="plus" />{sale ? 'بيع جديد' : 'فاتورة شراء'}</button>
    {show && <Dialog title={fmtDateTime(show.createdAt)} onClose={() => setShow(null)} actions={<>
      {sale && <button className="btn out" onClick={() => printReceipt({ items: (show.data.items ?? []) as any, discount: Number(show.data.discount) || 0, total: Number(show.data.total) || 0, who: String(show.data.customerName ?? ''), at: show.createdAt, title: 'فاتورة بيع' })}>طباعة</button>}
      <button className="btn" onClick={() => setShow(null)}>إغلاق</button></>}>
      <div className="stack">{(show.data.items ?? []).map((i: any, n: number) => <div key={n}>{i.name} × {fmtQty(Number(i.qty) || 0)} = {fmtMoney((Number(i.price) || 0) * (Number(i.qty) || 0))} {c}</div>)}
        {Number(show.data.discount) > 0 && <div>الخصم: {fmtMoney(Number(show.data.discount))} {c}</div>}
        <b>الإجمالي: {fmtMoney(Number(show.data.total) || 0)} {c}</b></div></Dialog>}
    {del && <Confirm danger title="حذف الفاتورة" text="ستُحذف الفاتورة ويُعاد المخزون كما كان. أما دين الزبون أو فاتورة المورد فاحذفهما من صفحته إن لزم." ok="حذف" onClose={() => setDel(null)} onOk={() => run(() => repo.trashInvoice(del.id))} />}
  </div>
}

// ---------------- الصرفيات ----------------
const CATS = ['إيجار', 'كهرباء', 'رواتب', 'نقل', 'صيانة', 'أخرى']
function ExpensesScreen({ nav }: { nav: Nav }) {
  const c = cur(); const recs = recsOf('expense'); const [add, setAdd] = useState(false); const [del, setDel] = useState<Rec | null>(null)
  const tot = (s: number | null) => recs.filter(r => inPeriod(r, s)).reduce((a, r) => a + (Number(r.data.amount) || 0), 0)
  const [title, setTitle] = useState(''); const [amount, setAmount] = useState(''); const [cat, setCat] = useState('أخرى')
  return <div className="page"><TopBar title="الصرفيات" onBack={nav.back} />
    <div className="scroll stack"><div className="row"><StatTile value={fmtMoney(tot(periodStart('DAY')))} label="اليوم" icon="cash" hidden={false} /><StatTile value={fmtMoney(tot(periodStart('MONTH')))} label="آخر 30 يوم" icon="cash" hidden={false} /></div>
      {!recs.length && <div className="empty">لا توجد صرفيات</div>}
      {recs.map(r => <div key={r.id} className="card" style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
        <div className="grow"><div className="name">{String(r.data.title || r.data.category || '')}</div><div className="muted small">{[r.data.category, fmtDateTime(r.createdAt)].filter(Boolean).join(' • ')}</div></div>
        <b className="red">{fmtMoney(Number(r.data.amount) || 0)} {c}</b>
        <button className="icon-btn" onClick={() => guard(() => setDel(r))} aria-label="حذف"><Icon n="trash" /></button></div>)}</div>
    <button className="fab ext" onClick={() => guard(() => { setTitle(''); setAmount(''); setCat('أخرى'); setAdd(true) })}><Icon n="plus" />صرفية جديدة</button>
    {add && <Dialog title="صرفية جديدة" onClose={() => setAdd(false)} actions={<><button className="btn out" onClick={() => setAdd(false)}>إلغاء</button><button className="btn" onClick={() => {
      const v = parseAmount(amount); if (v == null || v <= 0) { say('أدخل مبلغاً صحيحاً'); return }
      setAdd(false); void run(() => repo.addRec('expense', { title: title.trim(), amount: v, category: cat }), 'تمت إضافة الصرفية') }}>حفظ</button></>}>
      <Field label="المبلغ" value={amount} onChange={setAmount} inputMode="decimal" /><Field label="البيان" value={title} onChange={setTitle} />
      <div className="chips">{CATS.map(x => <button key={x} className={'chip' + (cat === x ? ' on' : '')} onClick={() => setCat(x)}>{x}</button>)}</div></Dialog>}
    {del && <Confirm danger title="حذف الصرفية" text="ستُحذف هذه الصرفية." ok="حذف" onClose={() => setDel(null)} onOk={() => run(() => repo.trashRec(del.id))} />}
  </div>
}

// ---------------- الملاحظات ----------------
function NotesScreen({ nav }: { nav: Nav }) {
  const recs = recsOf('note'); const [edit, setEdit] = useState<Rec | 'new' | null>(null); const [del, setDel] = useState<Rec | null>(null)
  const [title, setTitle] = useState(''); const [body, setBody] = useState('')
  const open = (r: Rec | 'new') => guard(() => { setTitle(r === 'new' ? '' : String(r.data.title ?? '')); setBody(r === 'new' ? '' : String(r.data.body ?? '')); setEdit(r) })
  return <div className="page"><TopBar title="الملاحظات" onBack={nav.back} />
    <div className="scroll stack">{!recs.length && <div className="empty">لا توجد ملاحظات</div>}
      {recs.map(r => <div key={r.id} className="card" style={{ display: 'flex', alignItems: 'center' }} onClick={() => open(r)}>
        <div className="grow"><b>{String(r.data.title || 'بدون عنوان')}</b>{r.data.body && <div style={{ whiteSpace: 'pre-wrap', maxHeight: 90, overflow: 'hidden' }}>{String(r.data.body)}</div>}<div className="muted small">{fmtDateTime(r.createdAt)}</div></div>
        <button className="icon-btn" onClick={e => { e.stopPropagation(); guard(() => setDel(r)) }} aria-label="حذف"><Icon n="trash" /></button></div>)}</div>
    <button className="fab ext" onClick={() => open('new')}><Icon n="plus" />ملاحظة جديدة</button>
    {edit && <Dialog title={edit === 'new' ? 'ملاحظة جديدة' : 'تعديل الملاحظة'} onClose={() => setEdit(null)} actions={<><button className="btn out" onClick={() => setEdit(null)}>إلغاء</button><button className="btn" onClick={() => {
      if (!title.trim() && !body.trim()) { say('اكتب شيئاً أولاً'); return }
      const d = { title: title.trim(), body: body.trim() }; const e = edit; setEdit(null)
      void run(() => e === 'new' ? repo.addRec('note', d) : repo.updateRec(e.id, d)) }}>حفظ</button></>}>
      <Field label="العنوان" value={title} onChange={setTitle} /><Field label="النص" value={body} onChange={setBody} multiline /></Dialog>}
    {del && <Confirm danger title="حذف الملاحظة" text="ستُحذف هذه الملاحظة." ok="حذف" onClose={() => setDel(null)} onOk={() => run(() => repo.trashRec(del.id))} />}
  </div>
}

// ---------------- مركز التقارير ----------------
function ReportsScreen({ nav }: { nav: Nav }) {
  const c = cur(); const [period, setPeriod] = useState('DAY'); const s = periodStart(period)
  const m = useMemo(() => {
    const sales = recsOf('sale').filter(r => inPeriod(r, s)); const revenue = sales.reduce((a, r) => a + (Number(r.data.total) || 0), 0)
    const cost = sales.reduce((a, r) => a + (r.data.items ?? []).reduce((b: number, i: any) => b + (Number(i.cost) || 0) * (Number(i.qty) || 0), 0), 0)
    const spent = recsOf('expense').filter(r => inPeriod(r, s)).reduce((a, r) => a + (Number(r.data.amount) || 0), 0)
    const bought = recsOf('purchase').filter(r => inPeriod(r, s)).reduce((a, r) => a + (Number(r.data.total) || 0), 0)
    const cnt = new Map<string, number>(); sales.forEach(r => (r.data.items ?? []).forEach((i: any) => cnt.set(String(i.name), (cnt.get(String(i.name)) ?? 0) + (Number(i.qty) || 0))))
    return { n: sales.length, revenue, profit: revenue - cost - spent, spent, bought, top: [...cnt].sort((a, b) => b[1] - a[1]).slice(0, 5),
      low: products().filter(p => p.qty <= 0).slice(0, 10),
      cd: debtorRows().reduce((a, d) => a + Math.max(d.balance, 0), 0), sd: supplierRows().reduce((a, d) => a + Math.max(d.balance, 0), 0) }
  }, [s, useVersion()])
  return <div className="page"><TopBar title="مركز التقارير" onBack={nav.back} />
    <div className="scroll stack"><div className="chips">{([['DAY', 'اليوم'], ['WEEK', '7 أيام'], ['MONTH', '30 يوم'], ['ALL', 'الكل']] as const).map(([k, l]) => <button key={k} className={'chip' + (period === k ? ' on' : '')} onClick={() => setPeriod(k)}>{l}</button>)}</div>
      <StatTile value={`${fmtMoney(m.revenue)} ${c}`} label={`المبيعات (${m.n} فاتورة)`} icon="receipt" hidden={false} />
      <StatTile value={`${fmtMoney(m.profit)} ${c}`} label="صافي الربح التقريبي" icon="chart" hidden={false} />
      <div className="row"><StatTile value={fmtMoney(m.bought)} label="المشتريات" icon="cart" hidden={false} /><StatTile value={fmtMoney(m.spent)} label="الصرفيات" icon="cash" hidden={false} /></div>
      <div className="row"><StatTile value={fmtMoney(m.cd)} label="ديون الزبائن" icon="user" hidden={false} />{suppliersOn() && <StatTile value={fmtMoney(m.sd)} label="ديون الموردين" icon="truck" hidden={false} />}</div>
      <h3 style={{ margin: '8px 0 0' }}>الأكثر مبيعاً</h3>{!m.top.length && <div className="muted">لا توجد مبيعات في هذه الفترة</div>}
      {m.top.map(([n, q]) => <div key={n}>{n} — {fmtQty(q)}</div>)}
      <h3 style={{ margin: '8px 0 0' }}>منتجات نافدة</h3>{!m.low.length && <div className="muted">لا توجد منتجات نافدة</div>}
      {m.low.map(p => <div key={p.id} className="red">{p.name}</div>)}</div></div>
}
