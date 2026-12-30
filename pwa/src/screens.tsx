import { useEffect, useMemo, useState } from 'react'
import * as api from './api'
import * as repo from './repo'
import * as st from './store'
import { suppliersOn, data, useVersion, debtorRows, supplierRows, curBalances, recentDebtorTx, recentSupplierTx, todayCount, DebtorRow, SupplierRow, CurBal, Debtor, Supplier, Tx } from './store'
import { useSync, useLicense, kick, syncText } from './sync'
import { usePrefs, setPref, getPref, HOME_CARDS } from './prefs'
import { Avatar, StatTile, TxCard, Icon, Sheet, Dialog, Confirm, Field, Toggle, Nav, TopBar, say, CalcDialog } from './ui'
import { CURRENCIES, currencyLabel, fmtDateTime, fmtMoney, normalizePhone, parseAmount, whatsappNumber, fmtDate } from './util'
import { TRASH_DAYS } from './config'
import { POS_ITEMS } from './pos'
import { DEF_MSG_DEBT, DEF_MSG_PAY, DEF_MSG_REMIND, fillTemplate } from './msgs'
import { loadNotes, unread, useNotes } from './notes'
import { EmployeeLogin } from './staff'

export type Route =
  | { k: 'main'; tab: number } | { k: 'debtor'; id: string } | { k: 'supplier'; id: string }
  | { k: 'txs'; sup: boolean } | { k: 'trash'; kind: number } | { k: 'settings' } | { k: 'page'; key: string } | { k: 'pos'; key: string }
export type Nav = { push: (r: Route) => void; back: () => void; tab: (i: number) => void }

const METHODS: [string, string][] = [['CASH', 'نقدي'], ['TRANSFER', 'تحويل'], ['CARD', 'بطاقة'], ['OTHER', 'أخرى']]
const methodLabel = (m: string) => METHODS.find(x => x[0] === m)?.[1] ?? ''
let staffMap: Record<string, string> = {}
let staffLoaded = false
export function loadStaffNames() { if (staffLoaded) return; staffLoaded = true; api.staffNames().then(m => { staffMap = m; st.bump() }).catch(() => { staffLoaded = false }) }
/** من سجّل الحركة: اسم الموظف، أو «المدير» إن سجّلها صاحب المحل */
function whoDid(createdBy?: string) { if (!createdBy) return ''; if (createdBy === api.ownerId()) return 'المدير'; return staffMap[createdBy] ?? 'موظف' }
const POS_PERM: Record<string, string> = { reports: 'reports', expenses: 'goods', purchases: 'goods', products: 'goods', quick: 'sale', sales: 'sale', notes: '' }
const shopCur = () => currencyLabel(data.shop?.currency ?? '')
async function run(f: () => Promise<unknown>, ok?: string) {
  try { await f(); if (ok) say(ok) } catch (e) { say(api.friendlyError(e)) }
}

// ================= الدخول =================
export function AuthScreen({ onDone, onBack }: { onDone: () => void; onBack?: () => void }) {
  const [reg, setReg] = useState(false); const [emp, setEmp] = useState(false)
  const [store, setStore] = useState(''); const [owner, setOwner] = useState('')
  const [id, setId] = useState(''); const [pw, setPw] = useState(''); const [pw2, setPw2] = useState('')
  const [show, setShow] = useState(false); const [busy, setBusy] = useState(false); const [err, setErr] = useState('')
  async function submit() {
    setErr('')
    if (!id.trim() || !pw) return setErr('أدخل رقم الهاتف وكلمة المرور')
    if (reg) {
      if (!store.trim()) return setErr('أدخل اسم المحل')
      if (pw.length < 6) return setErr('كلمة المرور قصيرة، استخدم 6 أحرف على الأقل')
      if (pw !== pw2) return setErr('كلمتا المرور غير متطابقتين')
    }
    setBusy(true)
    try {
      const { authEmail } = await import('./util')
      if (reg) await api.signUp(authEmail(id), pw, store.trim(), owner.trim())
      else {
        await api.signIn(authEmail(id), pw)
        let admin = false
        try { admin = (await api.rpc<boolean>('am_i_admin')) === true } catch { /* ignore */ }
        if (admin) { await api.signOut(); throw new api.AuthError('الحساب أو كلمة المرور غير صحيحة') }
      }
      { const u = api.userId(); if (u) (await import('./saved')).rememberOwner(u, id.trim()) }
      onDone()
    } catch (e) { setErr(api.friendlyError(e)) } finally { setBusy(false) }
  }
  return <div className="auth">
    {onBack && <button className="chip" style={{ position: 'absolute', insetInlineStart: 14, top: 'calc(var(--sat) + 12px)', background: '#ffffff26', color: '#fff' }} onClick={onBack}>‹ الحسابات المحفوظة</button>}
    <div className="hero"><img src="/icon-192.png" alt="" /><h2>VIP Market</h2><p>سجّل ديون زبائنك بسهولة، وبياناتك محفوظة وآمنة</p></div>
    <div className="panel">
      {emp ? <EmployeeLogin onDone={onDone} onBack={() => setEmp(false)} /> : <>
      <div className="seg"><button className={!reg ? 'on' : ''} onClick={() => { setReg(false); setErr('') }}>تسجيل الدخول</button><button className={reg ? 'on' : ''} onClick={() => { setReg(true); setErr('') }}>حساب جديد</button></div>
      {reg && <><Field label="اسم المحل" value={store} onChange={setStore} /><Field label="اسم صاحب المحل" value={owner} onChange={setOwner} /></>}
      <Field label="رقم الهاتف أو البريد الإلكتروني" value={id} onChange={setId} inputMode="email" />
      <Field label="كلمة المرور" value={pw} onChange={setPw} type={show ? 'text' : 'password'} />
      {reg && <Field label="تأكيد كلمة المرور" value={pw2} onChange={setPw2} type={show ? 'text' : 'password'} />}
      <button className="chip" style={{ marginTop: 8 }} onClick={() => setShow(!show)}>{show ? 'إخفاء' : 'إظهار'} كلمة المرور</button>
      {err && <div className="err">{err}</div>}
      <button className="btn full" style={{ marginTop: 14, height: 54 }} disabled={busy} onClick={submit}>{busy ? '…' : reg ? 'إنشاء الحساب' : 'دخول'}</button>
      <button className="btn out full" style={{ marginTop: 10 }} onClick={() => { setEmp(true); setErr('') }}>أنا موظف</button></>}
    </div>
  </div>
}

// ================= أدوات مشتركة =================
function StatusBanner() {
  const lic = useLicense(); useVersion()
  const expired = lic.known && !lic.active
  const soon = lic.known && lic.active && (lic.daysLeft ?? 99) <= 10
  if (!expired && !soon) return null
  const emp = api.isEmployee()
  const text = expired
    ? (emp ? 'انتهى الاشتراك، التطبيق للتصفح فقط. أخبر صاحب المحل بالتجديد' : 'انتهى الاشتراك. التطبيق للتصفح فقط، تواصل معنا لتجديد الاشتراك')
    : (emp ? `يتبقى ${lic.daysLeft} يوم على انتهاء الاشتراك، أخبر صاحب المحل` : `يتبقى ${lic.daysLeft} يوم على انتهاء الاشتراك، تواصل معنا للتسديد`)
  const code = data.shop?.shopCode ?? ''
  const msg = `السلام عليكم، أرغب بتفعيل أو تجديد اشتراك تطبيق VIP Market.\nرمز حسابي: ${code}`
  return <div className={'banner bar ' + (expired ? 'exp' : 'soon')}><Icon n="warn" /><span style={{ flex: 1 }}>{text}</span>
    {!emp && <a className="btn sm" href={`https://wa.me/9647723489319?text=${encodeURIComponent(msg)}`} target="_blank" rel="noreferrer">تواصل معنا</a>}</div>
}
function Empty({ t }: { t: string }) { return <div className="empty">{t}</div> }
function ExtraBalances({ list, pos, neg }: { list: CurBal[]; pos: string; neg: string }) {
  return <>{list.filter(c => Math.round(c.balance) !== 0).map(c => <div key={c.currency} className="small" style={{ color: c.balance > 0 ? pos : neg }}>{fmtMoney(c.balance)} {c.currency}</div>)}</>
}

function CurrencyPicker({ value, onChange }: { value: string; onChange: (v: string) => void }) {
  const base = shopCur()
  const opts = [base, ...CURRENCIES.map(c => c[0]).filter(c => c !== base)]
  return <><label className="f">العملة</label><select className="input" value={value || base} onChange={e => onChange(e.target.value === base ? '' : e.target.value)}>
    {opts.map(o => <option key={o} value={o}>{o} {CURRENCIES.find(c => c[0] === o)?.[1] ?? ''}</option>)}</select></>
}

function TxDialog({ title, defaultNote, bill, onClose, onSave }: { title: string; defaultNote: string; bill?: boolean; onClose: () => void; onSave: (amount: number, method: string, desc: string, notes: string, currency: string, invoice: string) => void }) {
  const p = usePrefs()
  const [amount, setAmount] = useState(''); const [method, setMethod] = useState('CASH')
  const [desc, setDesc] = useState(''); const [notes, setNotes] = useState(defaultNote); const [cur, setCur] = useState(''); const [inv, setInv] = useState('')
  const [err, setErr] = useState(''); const [calc, setCalc] = useState(!!p.calc_on_add)
  return <Dialog title={title} onClose={onClose} actions={<><button className="btn out" onClick={onClose}>إلغاء</button><button className="btn" onClick={() => {
    const v = parseAmount(amount); if (v == null || v <= 0) return setErr('أدخل مبلغاً صحيحاً أكبر من صفر')
    onSave(v, method, desc.trim(), notes.trim(), cur, inv.trim())
  }}>حفظ</button></>}>
    <label className="f">المبلغ</label>
    <div style={{ display: 'flex', gap: 6 }}><input className="input" inputMode="decimal" value={amount} onChange={e => setAmount(e.target.value)} autoFocus /><button className="icon-btn" onClick={() => setCalc(true)} aria-label="حاسبة"><Icon n="calc" /></button></div>
    <div className="chips">{METHODS.map(([k, l]) => <button key={k} className={'chip' + (method === k ? ' on' : '')} onClick={() => setMethod(k)}>{l}</button>)}</div>
    <CurrencyPicker value={cur} onChange={setCur} />
    {bill && <Field label="رقم الفاتورة (اختياري)" value={inv} onChange={setInv} />}
    <Field label="البيان (اختياري)" value={desc} onChange={setDesc} />
    <Field label="ملاحظات (اختياري)" value={notes} onChange={setNotes} />
    {err && <div className="err">{err}</div>}
    {calc && <CalcDialog initial={amount} onClose={() => setCalc(false)} onResult={v => { setAmount(Number.isInteger(v) ? String(v) : String(Math.round(v * 100) / 100)); setCalc(false) }} />}
  </Dialog>
}

function PersonDialog({ supplier, initial, onClose, onSave }: { supplier: boolean; initial?: Debtor | Supplier; onClose: () => void; onSave: (f: Record<string, string>, credit: number | null) => void }) {
  const p = usePrefs(); const i = initial as any
  const [f, setF] = useState<Record<string, string>>({ name: i?.name ?? '', company: i?.companyName ?? '', category: i?.category ?? '', phone: i?.phone ?? '', phone2: i?.phone2 ?? '', address: i?.address ?? '', notes: i?.notes ?? '', limit: i?.creditLimit ? String(Math.round(i.creditLimit)) : '' })
  const [err, setErr] = useState(''); const set = (k: string) => (v: string) => setF(s => ({ ...s, [k]: v }))
  return <Dialog title={supplier ? (initial ? 'تعديل المورد' : 'مورد جديد') : (initial ? 'تعديل الزبون' : 'زبون جديد')} onClose={onClose} actions={<><button className="btn out" onClick={onClose}>إلغاء</button><button className="btn" onClick={() => {
    if (!f.name.trim()) return setErr(supplier ? 'أدخل اسم المورد' : 'أدخل اسم الزبون')
    const lim = f.limit.trim() ? parseAmount(f.limit) : null
    if (f.limit.trim() && (lim == null || lim < 0)) return setErr('حد الدين غير صحيح')
    onSave(f, lim && lim > 0 ? lim : null)
  }}>حفظ</button></>}>
    <Field label="الاسم" value={f.name} onChange={set('name')} />
    {supplier && <><Field label="اسم الشركة" value={f.company} onChange={set('company')} /><Field label="التصنيف" value={f.category} onChange={set('category')} /></>}
    <Field label="الهاتف" value={f.phone} onChange={set('phone')} inputMode="tel" />
    {(p.second_phone || f.phone2) && <Field label="هاتف ثانٍ" value={f.phone2} onChange={set('phone2')} inputMode="tel" />}
    {!supplier && <Field label="العنوان" value={f.address} onChange={set('address')} />}
    <Field label="حد الدين (اختياري)" value={f.limit} onChange={set('limit')} inputMode="numeric" />
    <Field label="ملاحظات" value={f.notes} onChange={set('notes')} multiline />
    {err && <div className="err">{err}</div>}
  </Dialog>
}

// ================= الرئيسية =================
function HomeTab({ nav }: { nav: Nav }) {
  const v = useVersion(); const p = usePrefs()
  const d = useMemo(() => debtorRows(), [v]); const s = useMemo(() => supplierRows(), [v])
  const recent = useMemo(() => recentDebtorTx(8), [v]); const recentS = useMemo(() => recentSupplierTx(8), [v])
  const cc = useMemo(() => curBalances(false), [v]); const sc = useMemo(() => curBalances(true), [v])
  const cur = shopCur(); const hidden = String(p.hide_home ?? '').split(',')
  const sumCur = (l: CurBal[]) => Object.entries(l.filter(x => x.balance > 0).reduce<Record<string, number>>((a, x) => ({ ...a, [x.currency]: (a[x.currency] ?? 0) + x.balance }), {})).map(([c, b]) => `${fmtMoney(b)} ${c}`).join('  •  ')
  const custDebt = d.reduce((a, x) => a + (x.balance > 0 ? x.balance : 0), 0), supDebt = s.reduce((a, x) => a + (x.balance > 0 ? x.balance : 0), 0)
  const [q, setQ] = useState('')
  const found = q.trim() ? d.filter(x => x.name.toLowerCase().includes(q.trim().toLowerCase()) || (normalizePhone(q) !== '' && normalizePhone(x.phone).includes(normalizePhone(q)))).slice(0, 8) : []
  const h = (k: string) => hidden.includes(k); const supOn = suppliersOn()
  return <div className="stack">
    <div className="row"><StatTile value={String(d.length)} label="الزبائن" icon="user" hidden={h('customers')} onClick={() => nav.tab(1)} />{supOn ? <StatTile value={String(s.length)} label="الموردين" icon="users" hidden={h('suppliers')} onClick={() => nav.tab(2)} /> : <StatTile value={String(todayCount(data.transactions))} label="حركات الزبائن اليوم" icon="user" hidden={h('cust_today')} onClick={() => nav.push({ k: 'txs', sup: false })} />}</div>
    <StatTile value={fmtMoney(custDebt)} label="ديون الزبائن" icon="down" hidden={h('cust_debt')} onClick={() => nav.tab(1)} />
    {supOn && <StatTile value={fmtMoney(supDebt)} label="ديون الموردين" icon="down" hidden={h('sup_debt')} onClick={() => nav.tab(2)} />}
    {sumCur(cc) && !h('cust_debt') && <div className="muted small">ديون الزبائن بعملات أخرى: {sumCur(cc)}</div>}
    {supOn && sumCur(sc) && !h('sup_debt') && <div className="muted small">ديون الموردين بعملات أخرى: {sumCur(sc)}</div>}
    {supOn && <div className="row"><StatTile value={String(todayCount(data.transactions))} label="حركات الزبائن اليوم" icon="user" hidden={h('cust_today')} onClick={() => nav.push({ k: 'txs', sup: false })} />{supOn && <StatTile value={String(todayCount(data.supplier_transactions))} label="حركات الموردين اليوم" icon="truck" hidden={h('sup_today')} onClick={() => nav.push({ k: 'txs', sup: true })} />}</div>}
    {p.search_customers_home && <><div className="search"><Icon n="search" /><input className="input" placeholder="ابحث عن زبون" value={q} onChange={e => setQ(e.target.value)} /></div>
      {found.map(x => <button key={x.id} className="list-item" onClick={() => nav.push({ k: 'debtor', id: x.id })}><Avatar name={x.name} /><span className="grow">{x.name}</span><span className={x.balance > 0 ? 'red' : 'green'}>{fmtMoney(x.balance)} {cur}</span></button>)}</>}
    <button className="h2" onClick={() => nav.push({ k: 'txs', sup: false })}><span>اخر حركات الزبائن</span><Icon n="chev" /></button>
    {!recent.length && <div className="muted">لا توجد حركات بعد</div>}
    {recent.map(r => { const debt = r.tx.type === 'DEBT'; return <TxCard key={r.tx.id} who={r.name} whoLabel="الزبون" positive={!debt} badge={debt ? 'دين' : 'تسديد'} amount={r.tx.amount} at={r.tx.occurredAt} balanceAfter={r.balanceAfter} notes={r.tx.notes} cur={r.tx.currency || cur} onClick={() => nav.push({ k: 'debtor', id: r.tx.debtorId })} /> })}
    {supOn && <><button className="h2" onClick={() => nav.push({ k: 'txs', sup: true })}><span>اخر حركات الموردين</span><Icon n="chev" /></button>
    {!recentS.length && <div className="muted">لا توجد حركات بعد</div>}
    {recentS.map(r => { const bill = r.tx.type === 'SUPPLY_BILL'; return <TxCard key={r.tx.id} who={r.name} whoLabel="المورد" positive={!bill} badge={bill ? 'فاتورة' : 'تسديد'} amount={r.tx.amount} at={r.tx.occurredAt} balanceAfter={r.balanceAfter} notes={r.tx.notes} cur={r.tx.currency || cur} onClick={() => nav.push({ k: 'supplier', id: r.tx.supplierId })} /> })}</>}
  </div>
}

export function TxListScreen({ sup, nav }: { sup: boolean; nav: Nav }) {
  const v = useVersion(); const cur = shopCur()
  const a = useMemo(() => recentDebtorTx(), [v]); const b = useMemo(() => recentSupplierTx(), [v])
  return <div className="page"><TopBar title={sup ? 'حركات الموردين' : 'حركات الزبائن'} onBack={nav.back} /><div className="scroll stack">
    {sup ? (!b.length ? <Empty t="لا توجد حركات بعد" /> : b.map(r => { const bill = r.tx.type === 'SUPPLY_BILL'; return <TxCard key={r.tx.id} who={r.name} whoLabel="المورد" positive={!bill} badge={bill ? 'فاتورة' : 'تسديد'} amount={r.tx.amount} at={r.tx.occurredAt} balanceAfter={r.balanceAfter} notes={r.tx.notes} cur={r.tx.currency || cur} onClick={() => nav.push({ k: 'supplier', id: r.tx.supplierId })} /> }))
      : (!a.length ? <Empty t="لا توجد حركات بعد" /> : a.map(r => { const debt = r.tx.type === 'DEBT'; return <TxCard key={r.tx.id} who={r.name} whoLabel="الزبون" positive={!debt} badge={debt ? 'دين' : 'تسديد'} amount={r.tx.amount} at={r.tx.occurredAt} balanceAfter={r.balanceAfter} notes={r.tx.notes} cur={r.tx.currency || cur} onClick={() => nav.push({ k: 'debtor', id: r.tx.debtorId })} /> }))}
  </div></div>
}

// ================= الزبائن / الموردون =================
function ListTab({ supplier, nav }: { supplier: boolean; nav: Nav }) {
  const v = useVersion(); const p = usePrefs(); const lic = useLicense(); const cur = shopCur()
  const rows = useMemo<(DebtorRow | SupplierRow)[]>(() => (supplier ? supplierRows() : debtorRows()), [v, supplier])
  const cb = useMemo(() => curBalances(supplier), [v, supplier])
  const [q, setQ] = useState(''); const [filter, setFilter] = useState('ALL'); const [sort, setSort] = useState('HIGHEST')
  const [adding, setAdding] = useState(false); const [quick, setQuick] = useState<DebtorRow | null>(null)
  const sorts: [string, string][] = [['HIGHEST', 'الأعلى دَيناً'], ['LOWEST', 'الأقل دَيناً'], ['RECENT', 'آخر نشاط'], ['NAME', 'الاسم']]
  const list = rows
    .filter(d => !q.trim() || d.name.toLowerCase().includes(q.trim().toLowerCase()) || (normalizePhone(q) !== '' && normalizePhone(d.phone).includes(normalizePhone(q))))
    .filter(d => filter === 'ALL' ? true : filter === 'DEBT' ? d.balance > 0 : filter === 'SETTLED' ? d.balance <= 0 : (d as DebtorRow).overLimit)
    .sort((a, b) => sort === 'HIGHEST' ? b.balance - a.balance : sort === 'LOWEST' ? a.balance - b.balance : sort === 'RECENT' ? (b.lastActivity ?? '').localeCompare(a.lastActivity ?? '') : a.name.localeCompare(b.name, 'ar'))
  const filters: [string, string][] = supplier ? [['ALL', 'الكل'], ['DEBT', 'لهم رصيد'], ['SETTLED', 'مسدّدون']] : [['ALL', 'الكل'], ['DEBT', 'عليهم دين'], ['SETTLED', 'مسدّدون'], ['OVER', 'تجاوزوا الحد']]
  return <div>
    <div className="search"><Icon n="search" /><input className="input" placeholder="بحث بالاسم أو الهاتف" value={q} onChange={e => setQ(e.target.value)} /></div>
    <div className="chips">{filters.map(([k, l]) => <button key={k} className={'chip' + (filter === k ? ' on' : '')} onClick={() => setFilter(k)}>{l}</button>)}</div>
    <div className="chips"><span className="muted small" style={{ alignSelf: 'center' }}>الترتيب:</span>{sorts.map(([k, l]) => <button key={k} className={'chip' + (sort === k ? ' on' : '')} onClick={() => setSort(k)}>{l}</button>)}</div>
    {!list.length && <Empty t={supplier ? 'لا يوجد موردون مطابقون' : 'لا يوجد زبائن مطابقون'} />}
    {list.map(d => <div key={d.id} className="list-item" onClick={() => nav.push({ k: supplier ? 'supplier' : 'debtor', id: d.id })} role="button">
      <Avatar name={d.name} /><div className="grow"><div className="name">{d.name}</div>{d.phone && <div className="muted small">{d.phone}</div>}</div>
      <div className="right"><b className={d.balance > 0 ? 'red' : 'green'}>{fmtMoney(d.balance)} {cur}</b>
        <ExtraBalances list={cb.filter(c => c.ownerKey === d.id)} pos="var(--red)" neg="var(--paid)" />
        {(d as DebtorRow).overLimit && <div className="small red">تجاوز الحد</div>}</div>
      {!supplier && p.quick_pay && api.can('debt_pay') && <button className="btn sm out" onClick={e => { e.stopPropagation(); if (lic.active) setQuick(d as DebtorRow); else say('انتهى الاشتراك، التطبيق بوضع المعاينة فقط') }}>تسديد</button>}
    </div>)}
    {api.can('parties') && <button className="fab ext" onClick={() => { if (lic.active) setAdding(true); else say('انتهى الاشتراك، التطبيق بوضع المعاينة فقط') }}><Icon n="plus" />{supplier ? 'مورد جديد' : 'زبون جديد'}</button>}
    {adding && <PersonDialog supplier={supplier} onClose={() => setAdding(false)} onSave={(f, lim) => { setAdding(false); run(async () => { const id = supplier ? await repo.addSupplier(f.name.trim(), f.company.trim(), f.phone.trim(), f.phone2.trim(), f.category.trim(), f.notes.trim(), lim) : await repo.addDebtor(f.name.trim(), f.phone.trim(), f.address.trim(), f.notes.trim(), lim, f.phone2.trim()); nav.push({ k: supplier ? 'supplier' : 'debtor', id }) }) }} />}
    {quick && <TxDialog title={`تسديد — ${quick.name}`} defaultNote={String(p.note_pay ?? '')} onClose={() => setQuick(null)} onSave={(a, m, ds, n, c) => { const id = quick.id; setQuick(null); run(() => repo.addTxNotify(id, 'PAYMENT', a, m, ds, n, c), 'تم حفظ التسديد') }} />}
  </div>
}

// ================= الرئيسية بالتبويبات =================
export function MainScreen({ tab, nav }: { tab: number; nav: Nav }) {
  const sy = useSync(); useVersion(); const [menu, setMenu] = useState(false)
  const pending = data.outbox.filter(o => !o.failed).length; const failed = data.outbox.filter(o => o.failed).length
  const supOn = suppliersOn(); const title = ['الصفحة الرئيسية', 'الزبائن', 'الموردون'][supOn ? tab : Math.min(tab, 1)]
  const notes = useNotes(); const nUnread = unread(notes)
  useEffect(() => { void loadNotes(); loadStaffNames() }, [])
  return <div className="page">
    <div className="topbar"><h1>{title}</h1>
      <button className={'icon-btn' + (sy.running ? ' spin' : '')} onClick={() => kick(true)} aria-label="مزامنة الآن"><Icon n="refresh" />{pending > 0 && <span className="badge">{pending}</span>}</button>
      <button className="icon-btn" onClick={() => nav.push({ k: 'page', key: 'inbox' })} aria-label="الإشعارات"><Icon n="bell" />{nUnread > 0 && <span className="badge">{nUnread}</span>}</button>
      {api.isOwnerAccount() && <button className="icon-btn" onClick={() => nav.push({ k: 'page', key: 'plan' })} aria-label="الاشتراك"><Icon n="shield" /></button>}
      <button className="icon-btn" onClick={() => nav.push({ k: 'settings' })} aria-label="الإعدادات"><Icon n="settings" /></button></div>
    <div className="sub">{syncText(sy, pending)}{failed > 0 && ` • ${failed} تعذّر رفعها`}</div>
    <StatusBanner />
    <div className="scroll">{tab === 0 ? <HomeTab nav={nav} /> : <ListTab supplier={supOn && tab === 2} nav={nav} />}</div>
    <button className="fab" onClick={() => setMenu(true)} aria-label="القائمة"><Icon n="menu" /></button>
    {menu && <Sheet onClose={() => setMenu(false)}><div className="stack">
      <h3>الوصول السريع</h3>
      <div className="qgrid">{POS_ITEMS.filter(([key]) => (!POS_PERM[key] || api.can(POS_PERM[key]))).map(([key, title, icon, isNew]) => <button key={key} className="qitem" onClick={() => { setMenu(false); nav.push({ k: 'pos', key }) }}>
        <Icon n={icon} size={30} /><span>{title}</span>{isNew && <small className="green">جديد</small>}</button>)}
        {api.can('reports') && <button className="qitem" onClick={() => { setMenu(false); nav.push({ k: 'txs', sup: false }) }}><Icon n="hist" size={30} /><span>التقارير القديمة</span></button>}</div>
      <Nav icon="home" title="الصفحة الرئيسية" onClick={() => { setMenu(false); nav.tab(0) }} />
      <Nav icon="user" title="الزبائن" color="var(--teal)" onClick={() => { setMenu(false); nav.tab(1) }} />
      {supOn && <Nav icon="truck" title="الموردون" color="var(--purple)" onClick={() => { setMenu(false); nav.tab(2) }} />}
      {api.isManager() && <Nav icon="trash" title="الحركات والمحذوفات" sub={`استرجاع ما حُذف خلال ${TRASH_DAYS} يوماً`} color="var(--green)" onClick={() => { setMenu(false); nav.push({ k: 'trash', kind: 0 }) }} />}
      <Nav icon="refresh" title="مزامنة الآن" onClick={() => { setMenu(false); kick(true) }} />
      <Nav icon="settings" title="الإعدادات" color="var(--gray)" onClick={() => { setMenu(false); nav.push({ k: 'settings' }) }} /></div></Sheet>}
  </div>
}

// ================= صفحة الزبون / المورد =================
/** إن كان الإرسال التلقائي مفعّلاً يُطلب من هاتف المحل، وإلا يُفتح واتساب والنص جاهزاً */
function sendWa(phone: string, msg: string) {
  const open = () => window.open(`https://wa.me/${whatsappNumber(phone)}?text=${encodeURIComponent(msg)}`, '_blank')
  if (!getPref('wa_cloud', true)) { open(); return }
  repo.queueWa(phone, msg).then(ok => { if (ok) say('تم إرسال الطلب، سيصل الزبون من هاتف المحل'); else open() }).catch(() => open())
}
function remind(name: string, phone: string, balance: number) {
  const s = data.shop; const msg = fillTemplate(s?.whatsappMessage?.trim() || DEF_MSG_REMIND, name, s?.storeName || 'المحل', 0, shopCur(), balance, null, false)
  sendWa(phone, msg)
}
function sendTxMsg(name: string, phone: string, t: Tx, all: Tx[]) {
  const s = data.shop; const p = getPref('', '') as string; void p
  const same = all.filter(x => x.currency === t.currency)
  const after = same.filter(x => x.occurredAt <= t.occurredAt).reduce((a, x) => a + (x.type === 'DEBT' ? x.amount : -x.amount), 0)
  const before = after - (t.type === 'DEBT' ? t.amount : -t.amount)
  const tpl = String(getPref(t.type === 'DEBT' ? 'msg_debt' : 'msg_pay', '')).trim() || (t.type === 'DEBT' ? DEF_MSG_DEBT : DEF_MSG_PAY)
  const msg = fillTemplate(tpl, name, s?.storeName || 'المحل', t.amount, t.currency || shopCur(), after, before, getPref('show_prev_debt', true))
  sendWa(phone, msg)
}
export function PartyScreen({ id, supplier, nav }: { id: string; supplier: boolean; nav: Nav }) {
  const v = useVersion(); const p = usePrefs(); const lic = useLicense(); const cur = shopCur()
  const e = (supplier ? data.suppliers.get(id) : data.debtors.get(id)) as (Debtor & Supplier) | undefined
  const row = useMemo(() => (supplier ? supplierRows() : debtorRows()).find(r => r.id === id), [v, id, supplier])
  const cb = useMemo(() => curBalances(supplier).filter(c => c.ownerKey === id), [v, id, supplier])
  const txs = useMemo(() => [...(supplier ? data.supplier_transactions : data.transactions).values()].filter((t: any) => !t.deletedAt && (supplier ? t.supplierId : t.debtorId) === id).sort((a, b) => (a.occurredAt < b.occurredAt ? 1 : -1)), [v, id, supplier])
  const [dlg, setDlg] = useState<'' | 'plus' | 'minus' | 'edit' | 'del'>(''); const [delTx, setDelTx] = useState('')
  if (!e || e.deletedAt) return <div className="page"><TopBar title="" onBack={nav.back} /><Empty t="غير موجود" /></div>
  const bal = row?.balance ?? 0
  const guard = (f: () => void) => lic.active ? f() : say('انتهى الاشتراك، التطبيق بوضع المعاينة فقط')
  const showDel = supplier ? p.show_del_sup_tx : p.show_del_tx
  return <div className="page"><TopBar title={e.name} onBack={nav.back}>
    {api.can('parties') && <button className="icon-btn" onClick={() => guard(() => setDlg('edit'))} aria-label="تعديل"><Icon n="edit" /></button>}
    {api.can(supplier ? 'del_supplier' : 'del_customer') && <button className="icon-btn" onClick={() => guard(() => setDlg('del'))} aria-label="حذف"><Icon n="trash" /></button>}</TopBar>
    <div className="scroll stack">
      <div className="card"><div className="muted small">الرصيد المستحق</div>
        <div className={'bal ' + (bal > 0 ? 'red' : 'green')}>{fmtMoney(bal)} {cur}</div>
        {cb.filter(c => Math.round(c.balance) !== 0).map(c => <div key={c.currency} className={'small ' + (c.balance > 0 ? 'red' : 'green')}>الرصيد المستحق: {fmtMoney(c.balance)} {c.currency}</div>)}
        <div className="row small" style={{ marginTop: 6 }}><span>{supplier ? 'إجمالي الفواتير' : 'إجمالي الديون'}: {fmtMoney(supplier ? (row as SupplierRow)?.totalBills ?? 0 : (row as DebtorRow)?.totalDebt ?? 0)}</span><span>المسدّد: {fmtMoney(row?.totalPaid ?? 0)}</span></div>
        {e.phone && <div className="small" style={{ marginTop: 6 }}>الهاتف: <span dir="ltr">{e.phone}</span></div>}
        {e.phone2 && <div className="small">هاتف ثانٍ: <span dir="ltr">{e.phone2}</span></div>}
        {supplier && e.companyName && <div className="small">الشركة: {e.companyName}</div>}
        {e.creditLimit != null && <div className={'small ' + ((row as DebtorRow)?.overLimit ? 'red' : '')}>حد الدين: {fmtMoney(e.creditLimit)} {cur}</div>}
        {e.notes && <div className="small" style={{ marginTop: 4 }}>{e.notes}</div>}</div>
      {api.can(supplier ? 'supplier_tx' : 'debt_pay') && <div className="row"><button className="btn" onClick={() => guard(() => setDlg('plus'))}>{supplier ? '+ فاتورة' : '+ دين'}</button><button className="btn" onClick={() => guard(() => setDlg('minus'))}>{supplier ? '+ تسديد' : '+ دفعة'}</button></div>}
      {e.phone && <button className="btn out full" onClick={() => remind(e.name, e.phone, bal)}><Icon n="send" size={18} />تذكير عبر واتساب</button>}
      <div className="h2"><span>كشف الحساب</span></div>
      {!txs.length && <div className="muted">لا توجد حركات</div>}
      {txs.map((t: any) => { const plus = supplier ? t.type === 'SUPPLY_BILL' : t.type === 'DEBT'; return <div key={t.id} className="list-item" style={{ alignItems: 'flex-start' }}>
        <div className="grow"><div className="name">{[plus ? (supplier ? 'فاتورة' : 'دين') : (supplier ? 'تسديد' : 'دفعة'), methodLabel(t.paymentMethod), t.invoiceNumber && `#${t.invoiceNumber}`, t.description].filter(Boolean).join(' • ')}</div>
          <div className="muted small">{fmtDateTime(t.occurredAt)}{whoDid(t.createdBy) && ` • ${whoDid(t.createdBy)}`}</div>{t.notes && <div className="muted small">{t.notes}</div>}</div>
        <b className={plus ? 'red' : 'green'}>{plus ? '+' : '-'}{fmtMoney(t.amount)} {t.currency || cur}</b>
        {!supplier && e.phone && <button className="icon-btn" onClick={() => sendTxMsg(e.name, e.phone, t, txs as Tx[])} aria-label="إرسال عبر واتساب"><Icon n="send" size={20} /></button>}
        {showDel && api.can(supplier ? (plus ? 'del_supplier_debt' : 'del_payment') : (plus ? 'del_debt' : 'del_payment')) && <button className="icon-btn" onClick={() => guard(() => setDelTx(t.id))} aria-label="حذف الحركة"><Icon n="trash" size={20} /></button>}</div> })}
    </div>
    {dlg === 'edit' && <PersonDialog supplier={supplier} initial={e} onClose={() => setDlg('')} onSave={(f, lim) => { setDlg(''); run(() => supplier ? repo.updateSupplier(id, f.name.trim(), f.company.trim(), f.phone.trim(), f.phone2.trim(), f.category.trim(), f.notes.trim(), lim) : repo.updateDebtor(id, f.name.trim(), f.phone.trim(), f.address.trim(), f.notes.trim(), lim, f.phone2.trim())) }} />}
    {(dlg === 'plus' || dlg === 'minus') && <TxDialog bill={supplier && dlg === 'plus'} title={supplier ? (dlg === 'plus' ? 'فاتورة جديدة' : 'تسديد للمورد') : (dlg === 'plus' ? 'إضافة دين' : 'إضافة دفعة')}
      defaultNote={String(p[supplier ? (dlg === 'plus' ? 'note_sup_bill' : 'note_sup_pay') : (dlg === 'plus' ? 'note_debt' : 'note_pay')] ?? '')} onClose={() => setDlg('')}
      onSave={(a, m, ds, n, c, inv) => { const k = dlg; setDlg(''); run(async () => { if (supplier) await repo.addSupplierTx(id, k === 'plus' ? 'SUPPLY_BILL' : 'SUPPLY_PAYMENT', a, m, ds, n, inv, c); else await repo.addTxNotify(id, k === 'plus' ? 'DEBT' : 'PAYMENT', a, m, ds, n, c); if (p.back_after_add !== false) nav.back() }, 'تم الحفظ') }} />}
    {dlg === 'del' && <Confirm danger title={supplier ? 'حذف المورد' : 'حذف الزبون'} text={`سيُنقل ${e.name} وحركاته إلى سلة المحذوفات ويمكنك استرجاعه خلال ${TRASH_DAYS} يوماً.`} ok="حذف" onClose={() => setDlg('')} onOk={() => run(async () => { await (supplier ? repo.trashSupplier(id) : repo.trashDebtor(id)); nav.back() })} />}
    {delTx && <Confirm danger title="حذف الحركة" text="ستنتقل الحركة إلى سلة المحذوفات ويمكن استرجاعها." ok="حذف" onClose={() => setDelTx('')} onOk={() => run(() => supplier ? repo.trashSupplierTx(delTx) : repo.trashTx(delTx))} />}
  </div>
}

// ================= السلة =================
export function TrashScreen({ kind: k0, nav }: { kind: number; nav: Nav }) {
  const v = useVersion(); const [kind, setKind] = useState(k0); const cur = shopCur()
  const titles = ['الحركات المحذوفة', 'الزبائن المحذوفون', 'الموردون المحذوفون', 'المنتجات والفواتير']
  const byDel = (a: { deletedAt: string | null }, b: { deletedAt: string | null }) => (b.deletedAt ?? '').localeCompare(a.deletedAt ?? '')
  const items = useMemo(() => {
    if (kind === 1) return [...data.debtors.values()].filter(d => d.deletedAt).sort(byDel).map(d => ({ id: d.id, title: d.name, sub: `حُذف ${fmtDateTime(d.deletedAt)}`, restore: () => repo.restoreDebtor(d.id) }))
    if (kind === 2) return [...data.suppliers.values()].filter(d => d.deletedAt).sort(byDel).map(d => ({ id: d.id, title: d.name, sub: `حُذف ${fmtDateTime(d.deletedAt)}`, restore: () => repo.restoreSupplier(d.id) }))
    if (kind === 3) {
      const nm: Record<string, string> = { product: 'منتج', sale: 'فاتورة بيع', purchase: 'فاتورة شراء', expense: 'صرفية', note: 'ملاحظة' }
      return [...data.records.values()].filter(r => r.deletedAt && nm[r.kind]).sort(byDel).map(r => {
        const d = r.data; const t = r.kind === 'product' ? String(d.name ?? '') : r.kind === 'note' ? String(d.title || 'ملاحظة') : r.kind === 'expense' ? `${d.title || d.category || ''} ${fmtMoney(Number(d.amount) || 0)}` : `${fmtMoney(Number(d.total) || 0)} ${cur}`
        return { id: r.id, title: `${nm[r.kind]}: ${t}`, sub: `حُذف ${fmtDateTime(r.deletedAt)}`, restore: () => repo.restoreRec(r.id) } })
    }
    const a = [...data.transactions.values()].filter(t => t.deletedAt && data.debtors.get(t.debtorId) && !data.debtors.get(t.debtorId)!.deletedAt).map(t => ({ at: t.deletedAt!, id: t.id, title: `${t.type === 'DEBT' ? 'دين' : 'دفعة'} ${fmtMoney(t.amount)} ${t.currency || cur} — ${data.debtors.get(t.debtorId)!.name}`, sub: `حُذفت ${fmtDateTime(t.deletedAt)}`, restore: () => repo.restoreTx(t.id) }))
    const b = [...data.supplier_transactions.values()].filter(t => t.deletedAt && data.suppliers.get(t.supplierId) && !data.suppliers.get(t.supplierId)!.deletedAt).map(t => ({ at: t.deletedAt!, id: t.id, title: `${t.type === 'SUPPLY_BILL' ? 'فاتورة' : 'تسديد'} ${fmtMoney(t.amount)} ${t.currency || cur} — ${data.suppliers.get(t.supplierId)!.name}`, sub: `حُذفت ${fmtDateTime(t.deletedAt)}`, restore: () => repo.restoreSupplierTx(t.id) }))
    return [...a, ...b].sort((x, y) => y.at.localeCompare(x.at))
  }, [v, kind])
  return <div className="page"><TopBar title="سلة المحذوفات" onBack={nav.back} />
    <div className="tabs">{titles.map((t, i) => <button key={t} className={'tab' + (kind === i ? ' on' : '')} onClick={() => setKind(i)}>{t}</button>)}</div>
    <div className="scroll stack">{!items.length && <Empty t="لا توجد عناصر محذوفة" />}
      {items.map(it => <div key={it.id} className="list-item"><div className="grow"><div className="name">{it.title}</div><div className="muted small">{it.sub}</div></div><button className="btn sm" onClick={() => run(it.restore, 'تم الاسترجاع')}><Icon n="undo" size={18} />استرجاع</button></div>)}</div></div>
}

// ================= الإعدادات =================
function Section({ title, sub, icon, color, children, open, setOpen }: { title: string; sub: string; icon: string; color: string; children: React.ReactNode; open: boolean; setOpen: () => void }) {
  return <div className="sec"><button className="nav" style={{ border: 0, borderRadius: 0 }} onClick={setOpen}>
    <div className="ibox" style={{ background: `color-mix(in srgb,${color} 16%,transparent)`, color }}><Icon n={icon} /></div>
    <div className="grow" style={{ textAlign: 'start' }}><div className="name">{title}</div><div className="muted small">{sub}</div></div></button>
    {open && <div className="stack" style={{ padding: 12 }}>{children}</div>}</div>
}
function ToggleRow({ icon, title, sub, k, def = false }: { icon: string; title: string; sub: string; k: string; def?: boolean }) {
  const p = usePrefs(); const on = p[k] === undefined ? def : !!p[k]
  return <Nav icon={icon} title={title} sub={sub} color="var(--purple)" onClick={() => setPref(k, !on)} right={<Toggle on={on} onChange={v => setPref(k, v)} />} />
}
async function toggleSup(on: boolean) { try { await repo.setSuppliersEnabled(on); say(on ? 'تم تفعيل الموردين' : 'تم إيقاف الموردين') } catch (e) { say(api.friendlyError(e)) } }
export function SettingsScreen({ nav, onLogout }: { nav: Nav; onLogout: () => void }) {
  useVersion(); const p = usePrefs(); const [open, setOpen] = useState(''); const [out, setOut] = useState(false)
  const sec = (k: string) => () => setOpen(open === k ? '' : k); const shop = data.shop
  const owner = api.isOwnerAccount()
  return <div className="page"><TopBar title="الإعدادات" onBack={nav.back} /><div className="scroll stack">
    {api.isManager() && <Nav icon="users" title="الموظفون" sub="إضافة موظفين وتحديد صلاحياتهم ورموز دخولهم" color="var(--teal)" onClick={() => nav.push({ k: 'page', key: 'staff' })} />}
    {owner && <Section title="الحساب والبيانات" sub="بيانات المحل، كلمة المرور والمحذوفات" icon="user" color="var(--blue)" open={open === 'acc'} setOpen={sec('acc')}>
      <Nav icon="edit" title="تعديل بيانات الحساب" sub="اسم المحل، صاحب المحل، الهاتف، العنوان، العملة" onClick={() => nav.push({ k: 'page', key: 'account' })} />
      <Nav icon="lock" title="تغيير كلمة المرور" sub="تحديث كلمة مرور الحساب" color="var(--orange)" onClick={() => nav.push({ k: 'page', key: 'password' })} />
      {api.isManager() && <Nav icon="down" title="النسخ الاحتياطي والاستعادة" sub="حفظ نسخة من كل بياناتك واستعادتها" color="var(--teal)" onClick={() => nav.push({ k: 'page', key: 'backup' })} />}
      <Nav icon="cloud" title="الاستخدام بدون إنترنت" sub="كيف يعمل التطبيق عند انقطاع الإنترنت" color="var(--purple)" onClick={() => nav.push({ k: 'page', key: 'offline' })} />
      <Nav icon="trash" title="الحركات المحذوفة" sub={`استرجاع المحذوفات خلال ${TRASH_DAYS} يوماً`} color="var(--green)" onClick={() => nav.push({ k: 'trash', kind: 0 })} />
      <Nav icon="user" title="الزبائن المحذوفون" color="var(--teal)" onClick={() => nav.push({ k: 'trash', kind: 1 })} />
      {suppliersOn() && <Nav icon="truck" title="الموردون المحذوفون" color="var(--teal)" onClick={() => nav.push({ k: 'trash', kind: 2 })} />}
      <Nav icon="box" title="المنتجات والفواتير المحذوفة" color="var(--teal)" onClick={() => nav.push({ k: 'trash', kind: 3 })} /></Section>}
    {!owner && <Section title="الحساب" sub={`أنت تعمل كموظف: ${api.empName()}`} icon="user" color="var(--blue)" open={open === 'acc'} setOpen={sec('acc')}>
      {api.isManager() && <><Nav icon="trash" title="الحركات المحذوفة" sub={`استرجاع المحذوفات خلال ${TRASH_DAYS} يوماً`} color="var(--green)" onClick={() => nav.push({ k: 'trash', kind: 0 })} />
      <Nav icon="user" title="الزبائن المحذوفون" color="var(--teal)" onClick={() => nav.push({ k: 'trash', kind: 1 })} />
      {suppliersOn() && <Nav icon="truck" title="الموردون المحذوفون" color="var(--teal)" onClick={() => nav.push({ k: 'trash', kind: 2 })} />}</>}
      <Nav icon="logout" title="تسجيل الخروج" color="var(--orange)" onClick={() => setOut(true)} /></Section>}
    <Section title="طريقة استخدام التطبيق" sub="خصص الإضافة والبحث وما يظهر في الصفحات" icon="settings" color="var(--purple)" open={open === 'use'} setOpen={sec('use')}>
      <ToggleRow icon="calc" title="استخدام الحاسبة عند الإضافة" sub="فتح الحاسبة تلقائياً عند إضافة المبلغ" k="calc_on_add" />
      <Nav icon="note" title="ملاحظات الحركات الافتراضية" sub="نص يظهر تلقائياً عند تسجيل كل حركة" color="var(--purple)" onClick={() => nav.push({ k: 'page', key: 'notes' })} />
      <ToggleRow icon="search" title="بحث الزبائن في الرئيسية" sub="إظهار شريط بحث الزبائن في الصفحة الرئيسية" k="search_customers_home" />
      <ToggleRow icon="send" title="إرسال رسائل الزبائن تلقائياً" sub="يرسلها هاتف المحل عبر واتساب عند الدين أو التسديد أو البيع الآجل" k="wa_cloud" def />
      <ToggleRow icon="undo" title="العودة بعد إضافة المبلغ" sub="الرجوع تلقائياً بعد حفظ الحركة" k="back_after_add" def />
      <Nav icon="eye" title="إخفاء أرقام الرئيسية" sub="اختر البطاقات التي تُخفى أرقامها" color="var(--purple)" onClick={() => nav.push({ k: 'page', key: 'hide_home' })} />
      <ToggleRow icon="bolt" title="زر التسديد السريع" sub="التسديد مباشرة من قائمة الزبائن" k="quick_pay" />
      {api.isManager() && <Nav icon="truck" title="استخدام الموردين" sub="عند الإيقاف تختفي كل ميزات الموردين على كل أجهزة المحل" color="var(--purple)" onClick={() => void toggleSup(!suppliersOn())} right={<Toggle on={suppliersOn()} onChange={v => void toggleSup(v)} />} />}
      <ToggleRow icon="tel" title="رقم هاتف ثانٍ للزبون" sub="إظهار حقل رقم إضافي عند إضافة الزبون أو المورد" k="second_phone" /></Section>
    <Section title="المظهر والحماية" sub="الوضع الداكن وصلاحيات الحذف" icon="moon" color="var(--orange)" open={open === 'look'} setOpen={sec('look')}>
      <ToggleRow icon="moon" title="الوضع الداكن" sub="تبديل بين المظهر الداكن والفاتح" k="dark" def />
      <ToggleRow icon="trash" title="إظهار حذف الحركات" sub="إظهار خيار حذف الحركة داخل صفحة الزبون" k="show_del_tx" />
      {suppliersOn() && <ToggleRow icon="trash" title="إظهار حذف حركات المورد" sub="إظهار خيار حذف حركة المورد" k="show_del_sup_tx" />}</Section>
    {owner && <Section title="الرسائل والربط" sub="نصوص الواتساب، تقرير يومي وتنبيهات تلغرام" icon="send" color="var(--green)" open={open === 'msg'} setOpen={sec('msg')}>
      <Nav icon="note" title="تخصيص رسائل الواتساب" sub="نص رسالة الدين والتسديد والتذكير" color="var(--green)" onClick={() => nav.push({ k: 'page', key: 'templates' })} />
      <ToggleRow icon="eye" title="إظهار الدين السابق في الرسالة" sub="سطر الدين السابق في رسائل الدين والتسديد" k="show_prev_debt" def />
      {shop?.telegramLinked ? <Nav icon="bell" title="تقرير يومي في الساعة 9 مساءً" sub={'مربوط' + (shop.telegramOwner ? ' بحساب ' + shop.telegramOwner : '')} color="var(--blue)" onClick={() => run(() => repo.setShopFlag('enable_daily_report', 'dailyReport', !shop.dailyReport))} right={<Toggle on={shop.dailyReport} onChange={v => run(() => repo.setShopFlag('enable_daily_report', 'dailyReport', v))} />} />
        : <div className="muted small">لربط تلغرام افتح تطبيق الأندرويد من الإعدادات ← ربط بوت التليكرام.</div>}</Section>}
    {owner && <Section title="المساعدة والحساب" sub="تثبيت التطبيق وإدارة الحساب" icon="shield" color="var(--gray)" open={open === 'help'} setOpen={sec('help')}>
      <Nav icon="home" title="تثبيت التطبيق على الشاشة الرئيسية" sub="خطوات لآيفون وأندرويد" color="var(--teal)" onClick={() => nav.push({ k: 'page', key: 'install' })} />
      <Nav icon="trash" title="حذف الحساب" sub="حذف الحساب وكل بياناته نهائياً" color="var(--err)" onClick={() => nav.push({ k: 'page', key: 'delete_account' })} />
      <Nav icon="logout" title="تسجيل الخروج" color="var(--orange)" onClick={() => setOut(true)} /></Section>}
    <div className="muted small" style={{ textAlign: 'center' }}>{api.userEmail().endsWith('@supermarket.app') ? '' : api.userEmail()}</div>
    {out && <Confirm title="تسجيل الخروج" text="سيُحذف ما على هذا الجهاز من بيانات، وتبقى بياناتك محفوظة في حسابك. تأكد من أن كل التغييرات رُفعت (لا يوجد شيء بانتظار الرفع)." ok="خروج" danger onClose={() => setOut(false)} onOk={onLogout} />}
  </div></div>
}

export function PlanCard() {
  const lic = useLicense(); const shop = data.shop
  const plan = lic.plan === 'trial' ? 'تجربة مجانية' : lic.plan ? 'مشترك' : '—'
  return <div className="card stack"><div className="name">{shop?.storeName || 'المحل'}</div>
    <div className="row small"><span>الباقة: {plan}</span><span>{lic.known ? (lic.active ? `متبقي ${lic.daysLeft ?? '∞'} يوم` : 'منتهي') : ''}</span></div>
    {lic.expiresAt && <div className="muted small">ينتهي في {fmtDate(lic.expiresAt)}</div>}
    {shop?.shopCode && <div className="muted small">رمز المحل: <b dir="ltr">{shop.shopCode}</b></div>}</div>
}

export function SettingsPage({ pageKey, nav, onLogout }: { pageKey: string; nav: Nav; onLogout: () => void }) {
  useVersion(); const p = usePrefs(); const shop = data.shop
  const [f, setF] = useState({ storeName: shop?.storeName ?? '', ownerName: shop?.ownerName ?? '', phone: shop?.phone ?? '', address: shop?.address ?? '', currency: shop?.currency ?? 'دينار عراقي' })
  const [pw, setPw] = useState({ a: '', b: '', c: '' }); const [err, setErr] = useState('')
  const [nt, setNt] = useState({ note_debt: String(p.note_debt ?? ''), note_pay: String(p.note_pay ?? ''), note_sup_bill: String(p.note_sup_bill ?? ''), note_sup_pay: String(p.note_sup_pay ?? '') })
  const titles: Record<string, string> = { account: 'تعديل بيانات الحساب', password: 'تغيير كلمة المرور', offline: 'الاستخدام بدون إنترنت', notes: 'ملاحظات الحركات الافتراضية', hide_home: 'إخفاء أرقام الرئيسية', templates: 'تخصيص رسائل الواتساب', backup: 'النسخ الاحتياطي والاستعادة', delete_account: 'حذف الحساب', inbox: 'الإشعارات', install: 'تثبيت التطبيق', plan: 'الاشتراك والحساب' }
  const hidden = String(p.hide_home ?? '').split(',').filter(Boolean)
  return <div className="page"><TopBar title={titles[pageKey] ?? ''} onBack={nav.back} /><div className="scroll">
    {pageKey === 'plan' && api.isOwnerAccount() && <PlanCard />}
    {pageKey === 'account' && <>
      <Field label="اسم المحل" value={f.storeName} onChange={v => setF({ ...f, storeName: v })} /><Field label="اسم صاحب المحل" value={f.ownerName} onChange={v => setF({ ...f, ownerName: v })} />
      <Field label="الهاتف" value={f.phone} onChange={v => setF({ ...f, phone: v })} inputMode="tel" /><Field label="العنوان" value={f.address} onChange={v => setF({ ...f, address: v })} />
      <label className="f">العملة الأساسية</label><select className="input" value={f.currency} onChange={e => setF({ ...f, currency: e.target.value })}>{CURRENCIES.map(([, n]) => <option key={n} value={n}>{n}</option>)}</select>
      <button className="btn full" style={{ marginTop: 16 }} onClick={() => run(async () => { await repo.updateShop({ ...f, storeName: f.storeName.trim() }); nav.back() }, 'تم الحفظ')}>حفظ</button></>}
    {pageKey === 'password' && <>
      <Field label="كلمة المرور الحالية" type="password" value={pw.a} onChange={v => setPw({ ...pw, a: v })} /><Field label="كلمة المرور الجديدة" type="password" value={pw.b} onChange={v => setPw({ ...pw, b: v })} /><Field label="تأكيد الجديدة" type="password" value={pw.c} onChange={v => setPw({ ...pw, c: v })} />
      {err && <div className="err">{err}</div>}
      <button className="btn full" style={{ marginTop: 16 }} onClick={async () => { setErr(''); if (pw.b.length < 6) return setErr('كلمة المرور قصيرة، استخدم 6 أحرف على الأقل'); if (pw.b !== pw.c) return setErr('كلمتا المرور غير متطابقتين'); try { await api.changePassword(pw.a, pw.b); say('تم تغيير كلمة المرور'); nav.back() } catch (e) { setErr(api.friendlyError(e)) } }}>تغيير</button></>}
    {pageKey === 'offline' && <div className="card stack"><div>يعمل التطبيق دون إنترنت: تُحفظ كل حركة في ذاكرة جهازك فوراً، وتُرفع تلقائياً عند عودة الإنترنت.</div><div className="muted">تظهر في أعلى الصفحة حالة المزامنة وعدد الحركات المنتظرة للرفع. لا تمسح بيانات المتصفح قبل أن تُرفع كل الحركات.</div></div>}
    {pageKey === 'notes' && <>{([['note_debt', 'ملاحظة الدين'], ['note_pay', 'ملاحظة الدفعة'], ...(suppliersOn() ? [['note_sup_bill', 'ملاحظة فاتورة المورد'], ['note_sup_pay', 'ملاحظة تسديد المورد']] : [])] as ['note_debt' | 'note_pay' | 'note_sup_bill' | 'note_sup_pay', string][]).map(([k, l]) => <Field key={k} label={l} value={nt[k]} onChange={v => { setNt({ ...nt, [k]: v }); setPref(k, v) }} />)}</>}
    {pageKey === 'hide_home' && <div className="stack">{HOME_CARDS.map(([k, l]) => <Nav key={k} icon="eye" title={l} color="var(--purple)" right={<Toggle on={hidden.includes(k)} onChange={v => setPref('hide_home', (v ? [...hidden, k] : hidden.filter(x => x !== k)).join(','))} />} onClick={() => setPref('hide_home', (hidden.includes(k) ? hidden.filter(x => x !== k) : [...hidden, k]).join(','))} />)}</div>}
    {pageKey === 'inbox' && <Inbox />}
    {pageKey === 'templates' && <Templates />}
    {pageKey === 'backup' && api.isManager() && <BackupPage />}
    {pageKey === 'delete_account' && <DeleteAccount onLogout={onLogout} />}
    {pageKey === 'install' && <div className="stack">
      <div className="install"><b>آيفون (سفاري):</b><br />1. افتح الرابط في سفاري.<br />2. اضغط زر المشاركة (مربع وسهم للأعلى).<br />3. اختر «إضافة إلى الشاشة الرئيسية» ثم «إضافة».<br />يعمل التطبيق بعدها بملء الشاشة وبتخزين خاص به على جهازك.</div>
      <div className="install"><b>أندرويد (كروم):</b><br />اضغط قائمة المتصفح ⋮ ثم «تثبيت التطبيق» أو «إضافة إلى الشاشة الرئيسية».</div></div>}
  </div></div>
}

// ================= صفحات إضافية =================
function Inbox() {
  const list = useNotes()
  useEffect(() => { void loadNotes().then(() => { const m = [...list].map(n => n.at).sort().pop(); if (m) setPref('notes_seen', m) }) }, [])
  useEffect(() => { const m = list.map(n => n.at).sort().pop(); if (m) setPref('notes_seen', m) }, [list])
  return <div className="stack">{!list.length && <Empty t="لا توجد إشعارات" />}
    {list.map(n => <div key={n.id} className="card"><b>{n.title}</b><div style={{ whiteSpace: 'pre-wrap', marginTop: 4 }}>{n.body}</div><div className="muted small" style={{ marginTop: 6 }}>{fmtDateTime(n.at)}</div></div>)}</div>
}
function Templates() {
  const shop = data.shop
  const [debt, setDebt] = useState(String(getPref('msg_debt', '')) || DEF_MSG_DEBT)
  const [pay, setPay] = useState(String(getPref('msg_pay', '')) || DEF_MSG_PAY)
  const [rem, setRem] = useState(shop?.whatsappMessage?.trim() || DEF_MSG_REMIND)
  return <div className="stack"><div className="muted small">يمكنك استخدام: {'{NAME}'} اسم الزبون، {'{STORE}'} اسم المحل، {'{AMOUNT}'} المبلغ، {'{CURRENCY}'} العملة، {'{BALANCE}'} الرصيد، {'{PREVIOUS}'} الدين السابق، {'{DATE}'} التاريخ</div>
    <Field label="رسالة تسجيل دين" value={debt} onChange={setDebt} multiline /><Field label="رسالة تسجيل تسديد" value={pay} onChange={setPay} multiline /><Field label="رسالة التذكير" value={rem} onChange={setRem} multiline />
    <button className="btn full" onClick={() => run(async () => { setPref('msg_debt', debt.trim()); setPref('msg_pay', pay.trim()); await repo.setWhatsappTemplate(rem.trim()) }, 'تم الحفظ')}>حفظ</button>
    <button className="btn out full" onClick={() => { setDebt(DEF_MSG_DEBT); setPay(DEF_MSG_PAY); setRem(DEF_MSG_REMIND) }}>استعادة النصوص الافتراضية</button></div>
}
function BackupPage() {
  function save() {
    const blob = new Blob([repo.exportBackup()], { type: 'application/json' }); const a = document.createElement('a')
    a.href = URL.createObjectURL(blob); a.download = `debtbook-backup-${new Date().toISOString().slice(0, 10)}.json`; document.body.appendChild(a); a.click(); a.remove()
    setTimeout(() => URL.revokeObjectURL(a.href), 4000); say('تم حفظ النسخة الاحتياطية')
  }
  async function load(f?: File | null) {
    if (!f) return
    try { const n = await repo.importBackup(await f.text()); say(n === 0 ? 'لا توجد عناصر جديدة للاستعادة' : `تمت استعادة ${n} عنصراً`) } catch (e) { say(e instanceof Error && !(e instanceof api.ApiError) && e.message.length < 60 && /[\u0600-\u06FF]/.test(e.message) ? e.message : api.friendlyError(e)) }
  }
  return <div className="stack"><div className="muted">بياناتك محفوظة تلقائياً وآمنة على حسابك. يمكنك أيضاً حفظ نسخة كاملة كملف على جهازك.</div>
    <button className="btn full" onClick={save}>حفظ نسخة احتياطية</button>
    <label className="btn out full" style={{ cursor: 'pointer' }}>استعادة من ملف<input type="file" accept=".json,application/json" hidden onChange={e => { void load(e.target.files?.[0]); e.target.value = '' }} /></label>
    <div className="muted small">الاستعادة تضيف العناصر غير الموجودة فقط ولا تحذف شيئاً. والدخول من أي جهاز يسترجع كل بياناتك تلقائياً.</div></div>
}
function DeleteAccount({ onLogout }: { onLogout: () => void }) {
  const [pw, setPw] = useState(''); const [busy, setBusy] = useState(false); const [ask, setAsk] = useState(false)
  return <div className="stack"><div className="red">سيُحذف حسابك وكل زبائنك وموردينك وحركاتك نهائياً من كل الأجهزة ولا يمكن التراجع. احفظ نسخة احتياطية أولاً إن أردت.</div>
    <Field label="كلمة المرور للتأكيد" type="password" value={pw} onChange={setPw} />
    <button className="btn danger full" disabled={!pw || busy} onClick={() => setAsk(true)}>حذف الحساب نهائياً</button>
    {ask && <Confirm danger title="حذف الحساب نهائياً" text="هل أنت متأكد؟ لن تستطيع استرجاع أي شيء." ok="حذف نهائياً" onClose={() => setAsk(false)} onOk={async () => {
      setBusy(true); try { await repo.deleteAccount(pw); say('تم حذف الحساب'); onLogout() } catch (e) { say(e instanceof api.AuthError ? e.message : 'تعذر حذف الحساب، حاول لاحقاً') } finally { setBusy(false) } }} />}</div>
}
