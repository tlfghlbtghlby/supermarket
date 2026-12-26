import { useEffect, useState } from 'react'
import * as api from './api'
import { Icon, Dialog, Confirm, Field, Toggle, Nav, TopBar, say } from './ui'
import { suppliersOn } from './store'
import { fmtMoney, currencyLabel, normalizeDigits } from './util'

/** الصلاحيات التي يحددها المالك لكل موظف */
const SUP_PERMS = ['supplier_tx', 'del_supplier', 'del_supplier_debt']
export const STAFF_PERMS: [string, string][] = [
  ['sale', 'البيع السريع (الكاشير)'],
  ['debt_pay', 'تسجيل دين وتسديد دفعة للزبائن'],
  ['parties', 'إضافة وتعديل الزبائن والموردين'],
  ['goods', 'المنتجات والمشتريات والصرفيات'],
  ['supplier_tx', 'حركات الموردين (فواتير وتسديد)'],
  ['del_debt', 'حذف دين زبون'],
  ['del_payment', 'حذف تسديد زبون'],
  ['del_customer', 'حذف زبون'],
  ['del_supplier', 'حذف مورد'],
  ['del_supplier_debt', 'حذف حركة مورد'],
  ['reports', 'إظهار الأرباح وسعر التكلفة'],
]

type Emp = { id: string; name: string; phone: string; manager: boolean; active: boolean; perms: string[] }
const parseEmp = (o: any): Emp => ({
  id: o.employee_id, name: o.name ?? '', phone: o.phone ?? '', manager: o.manager === true, active: o.active === true,
  perms: Object.entries(o.perms ?? {}).filter(([, v]) => v === true).map(([k]) => k),
})
const permObj = (list: string[]) => Object.fromEntries(list.map(k => [k, true]))
const groupCode = (c: string) => c.replace(/(.{4})(?=.)/g, '$1-')

// ================= دخول الموظف =================
export function EmployeeLogin({ onDone, onBack }: { onDone: () => void; onBack: () => void }) {
  const [byCode, setByCode] = useState(true)
  const [code, setCode] = useState(''); const [phone, setPhone] = useState(''); const [pw, setPw] = useState('')
  const [show, setShow] = useState(false); const [busy, setBusy] = useState(false); const [err, setErr] = useState('')
  async function submit() {
    setErr('')
    if (byCode && !code.trim()) return setErr('أدخل رمز الموظف')
    if (!byCode && (!phone.trim() || !pw)) return setErr('أدخل رقم الهاتف وكلمة المرور')
    setBusy(true)
    try {
      await api.employeeLogin(byCode ? { code: code.replace(/[\s-]/g, '').toUpperCase() } : { phone: normalizeDigits(phone).trim(), password: pw })
      { const o = api.ownerId(), u = api.userId(); if (o && u) (await import('./saved')).rememberEmployee(o, u, api.empName(), byCode ? '' : normalizeDigits(phone).trim()) }
      onDone()
    } catch (e) { setErr(api.friendlyError(e)) } finally { setBusy(false) }
  }
  return <>
    <h3 style={{ margin: '4px 0 10px' }}>دخول الموظف</h3>
    <div className="seg"><button className={byCode ? 'on' : ''} onClick={() => { setByCode(true); setErr('') }}>بالرمز</button><button className={!byCode ? 'on' : ''} onClick={() => { setByCode(false); setErr('') }}>بالهاتف وكلمة المرور</button></div>
    {byCode
      ? <Field label="رمز الموظف" value={code} onChange={setCode} />
      : <><Field label="رقم الهاتف" value={phone} onChange={setPhone} inputMode="tel" /><Field label="كلمة المرور" value={pw} onChange={setPw} type={show ? 'text' : 'password'} />
        <button className="chip" style={{ marginTop: 8 }} onClick={() => setShow(!show)}>{show ? 'إخفاء' : 'إظهار'} كلمة المرور</button></>}
    {err && <div className="err">{err}</div>}
    <button className="btn full" style={{ marginTop: 14, height: 54 }} disabled={busy} onClick={submit}>{busy ? '…' : 'دخول'}</button>
    <button className="btn out full" style={{ marginTop: 8 }} onClick={onBack}>رجوع لتسجيل دخول صاحب المحل</button>
  </>
}

// ================= صفحة الموظفين =================
export function StaffPage({ onBack }: { onBack: () => void }) {
  const [list, setList] = useState<Emp[]>([]); const [today, setToday] = useState<any[]>([])
  const [loading, setLoading] = useState(true); const [err, setErr] = useState('')
  const [sel, setSel] = useState(''); const [adding, setAdding] = useState(false)
  async function reload() {
    setLoading(true)
    try {
      setList((await api.listEmployees() ?? []).map(parseEmp))
      const d = new Date(); d.setHours(0, 0, 0, 0); const e = new Date(d); e.setDate(e.getDate() + 1)
      setToday((await api.employeeCollection(d.toISOString(), e.toISOString())) ?? []); setErr('')
    } catch (x) { setErr(api.friendlyError(x)) } finally { setLoading(false) }
  }
  useEffect(() => { void reload() }, [])
  const cur = list.find(e => e.id === sel)
  if (cur) return <StaffEdit e={cur} onBack={() => setSel('')} onChanged={reload} />
  return <div className="page"><TopBar title="الموظفون" onBack={onBack} /><div className="scroll stack">
    {err && <div className="err">{err}</div>}
    <button className="btn full" onClick={() => setAdding(true)}><Icon n="plus" size={18} />إضافة موظف</button>
    {today.length > 0 && <div className="card stack"><b>ما حصّله كل موظف اليوم</b>
      {today.map((r, i) => <div key={i} className="row small"><span>{r.name || 'المدير'}</span><b>{fmtMoney(Number(r.total) || 0)} {currencyLabel(r.currency ?? '')} ({Number(r.cnt) || 0})</b></div>)}</div>}
    {loading && !list.length && <div className="muted">…</div>}
    {!loading && !list.length && !err && <div className="muted">لا يوجد موظفون بعد. أضف موظفاً ليدخل بحسابه وصلاحياته.</div>}
    {list.map(e => <Nav key={e.id} icon={e.manager ? 'shield' : 'user'} title={e.name} color={e.active ? 'var(--blue)' : 'var(--gray)'}
      sub={[e.manager ? 'مدير' : `${e.perms.length} صلاحية`, e.phone, !e.active && 'موقوف'].filter(Boolean).join('  •  ')} onClick={() => setSel(e.id)} />)}
    {adding && <AddStaff onClose={() => setAdding(false)} onDone={id => { setAdding(false); void reload().then(() => setSel(id)) }} />}
  </div></div>
}

function PermRow({ label, on, onChange }: { label: string; on: boolean; onChange: (v: boolean) => void }) {
  return <div className="row" style={{ alignItems: 'center', justifyContent: 'space-between' }}><span>{label}</span><Toggle on={on} onChange={onChange} /></div>
}

function AddStaff({ onClose, onDone }: { onClose: () => void; onDone: (id: string) => void }) {
  const [name, setName] = useState(''); const [phone, setPhone] = useState(''); const [pw, setPw] = useState('')
  const [manager, setManager] = useState(false); const [perms, setPerms] = useState<string[]>([])
  const [busy, setBusy] = useState(false); const [err, setErr] = useState('')
  async function create() {
    if (!name.trim()) return setErr('أدخل اسم الموظف')
    if (!phone.trim()) return setErr('أدخل رقم الهاتف')
    if (pw.length < 8) return setErr('كلمة المرور 8 أحرف على الأقل')
    setBusy(true); setErr('')
    try {
      const r = await api.empAdmin({ action: 'create', name: name.trim(), phone: normalizeDigits(phone).trim(), password: pw, manager, perms: permObj(perms) })
      onDone(r.id)
    } catch (e) { setErr(api.friendlyError(e)) } finally { setBusy(false) }
  }
  return <Dialog title="إضافة موظف" onClose={() => !busy && onClose()}
    actions={<><button className="btn out" disabled={busy} onClick={onClose}>إلغاء</button><button className="btn" disabled={busy} onClick={create}>{busy ? '…' : 'إنشاء'}</button></>}>
    <div className="stack" style={{ maxHeight: '60vh', overflowY: 'auto' }}>
      <Field label="اسم الموظف" value={name} onChange={setName} />
      <Field label="رقم الهاتف" value={phone} onChange={setPhone} inputMode="tel" />
      <Field label="كلمة المرور (8 أحرف على الأقل)" type="password" value={pw} onChange={setPw} />
      {api.isOwnerAccount() && <PermRow label="مدير (كل الصلاحيات)" on={manager} onChange={setManager} />}
      {!manager && STAFF_PERMS.filter(([k]) => suppliersOn() || !SUP_PERMS.includes(k)).map(([k, l]) => <PermRow key={k} label={l} on={perms.includes(k)} onChange={v => setPerms(v ? [...perms, k] : perms.filter(x => x !== k))} />)}
      {err && <div className="err">{err}</div>}
    </div></Dialog>
}

function StaffEdit({ e, onBack, onChanged }: { e: Emp; onBack: () => void; onChanged: () => Promise<void> }) {
  const [name, setName] = useState(e.name); const [phone, setPhone] = useState(e.phone)
  const [perms, setPerms] = useState(e.perms); const [code, setCode] = useState('')
  const [dlg, setDlg] = useState<'' | 'pw' | 'rot'>(''); const [pw, setPw] = useState('')
  const canEditManager = api.isOwnerAccount()
  const locked = e.manager && !canEditManager && e.id !== api.userId()
  async function act(ok: string, body: object, after?: (r: any) => void) {
    try { const r = await api.empAdmin({ ...body, acc: e.id }); say(ok); after?.(r); await onChanged() } catch (x) { say(api.friendlyError(x)) }
  }
  useEffect(() => { void api.empAdmin({ action: 'ensure_code', acc: e.id }).then(r => setCode(r.code ?? '')).catch(() => { /* ignore */ }) }, [e.id])
  return <div className="page"><TopBar title={e.name} onBack={onBack} /><div className="scroll stack">
    <Field label="الاسم" value={name} onChange={setName} />
    <button className="btn" disabled={locked || !name.trim() || name.trim() === e.name} onClick={() => act('تم حفظ الاسم', { action: 'set_name', name: name.trim() })}>حفظ الاسم</button>
    <Field label="رقم الهاتف" value={phone} onChange={v => setPhone(normalizeDigits(v))} inputMode="tel" />
    <button className="btn" disabled={locked || phone === e.phone} onClick={() => act('تم حفظ الرقم', { action: 'set_phone', phone })}>حفظ الرقم</button>
    <Nav icon="lock" title="تعيين كلمة مرور جديدة" sub="يخرج الموظف من أجهزته ويدخل بالجديدة" color="var(--orange)" onClick={() => !locked && setDlg('pw')} />
    <div className="card stack"><b>رمز الدخول الدائم</b>
      <div style={{ fontSize: 20, fontWeight: 700 }} dir="ltr">{code ? groupCode(code) : '…'}</div>
      <div className="muted small">يدخل به الموظف بدل الهاتف وكلمة المرور (زر «أنا موظف» في شاشة الدخول).</div>
      <div className="row"><button className="btn out sm" onClick={() => { if (code) { void navigator.clipboard?.writeText(groupCode(code)); say('تم نسخ الرمز') } }}>نسخ</button>
        <button className="btn out sm" disabled={locked} onClick={() => setDlg('rot')}>تغيير الرمز</button></div></div>
    <Nav icon="bolt" title="الحساب مفعّل" sub="إيقافه يمنع الموظف من الدخول ويُخرجه فوراً" color="var(--green)"
      right={<Toggle on={e.active} onChange={v => { if (!locked && e.id !== api.userId()) void act(v ? 'تم تفعيل الحساب' : 'تم إيقاف الحساب', { action: 'set_active', active: v }) }} />} />
    {canEditManager && <Nav icon="shield" title="مدير" sub="كل الصلاحيات، ويدير الموظفين" color="var(--purple)"
      right={<Toggle on={e.manager} onChange={v => void act(v ? 'أصبح مديراً' : 'أصبح موظفاً عادياً', { action: 'set_perms', manager: v, perms: permObj(perms) })} />} />}
    {!e.manager && <>
      <b>الصلاحيات</b>
      {STAFF_PERMS.filter(([k]) => suppliersOn() || !SUP_PERMS.includes(k)).map(([k, l]) => <PermRow key={k} label={l} on={perms.includes(k)} onChange={v => {
        if (locked) return
        const next = v ? [...perms, k] : perms.filter(x => x !== k); setPerms(next)
        void act('تم حفظ الصلاحيات', { action: 'set_perms', perms: permObj(next) })
      }} />)}
      <div className="muted small">الحذف يذهب دائماً إلى سلة المحذوفات، ولا حذف نهائي للموظف مهما كانت صلاحياته.</div></>}
    <button className="btn out full" disabled={locked} onClick={() => act('تم تسجيل خروج الموظف من كل أجهزته', { action: 'logout' })}>تسجيل خروج الموظف من كل أجهزته</button>
    {dlg === 'pw' && <Dialog title={`كلمة مرور جديدة لـ ${e.name}`} onClose={() => setDlg('')} actions={<><button className="btn out" onClick={() => setDlg('')}>إلغاء</button>
      <button className="btn" onClick={() => { if (pw.length < 8) return say('كلمة المرور 8 أحرف على الأقل'); const p = pw; setPw(''); setDlg(''); void act('تم تعيين كلمة المرور', { action: 'set_password', password: p }) }}>حفظ</button></>}>
      <Field label="كلمة المرور الجديدة" type="password" value={pw} onChange={setPw} /></Dialog>}
    {dlg === 'rot' && <Confirm title="تغيير الرمز" text="يتوقف الرمز القديم فوراً، ويُسجَّل خروج الموظف من أجهزته الحالية." ok="تغيير وإخراجه" onClose={() => setDlg('')}
      onOk={() => void act('تم تغيير الرمز وسُجّل خروجه', { action: 'rotate_code', logout_all: true }, r => setCode(r.code ?? ''))} />}
  </div></div>
}
