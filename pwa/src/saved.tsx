import { useState } from 'react'
import * as api from './api'
import { Dialog, Field } from './ui'

export type SavedEmp = { id: string; name: string; phone: string }
export type SavedShop = { owner: string; store: string; login: string; emps: SavedEmp[] }

/**
 * الحسابات المحفوظة على هذا الجهاز ليظهر بعد تسجيل الخروج «من أنت؟».
 * تُحفظ الأسماء والمعرّفات فقط: كل حساب يُطلب منه كلمة سره، ولا تُحفظ أي كلمة سر أبداً.
 */
const KEY = 'vm_saved'
export function allSaved(): SavedShop[] {
  try { const a = JSON.parse(localStorage.getItem(KEY) || '[]'); return Array.isArray(a) ? a : [] } catch { return [] }
}
function put(l: SavedShop[]) { try { localStorage.setItem(KEY, JSON.stringify(l)) } catch { /* full */ } }
function upsert(owner: string, f: (o?: SavedShop) => SavedShop) {
  const l = allSaved(); const i = l.findIndex(s => s.owner === owner)
  const n = f(l[i]); if (i >= 0) l[i] = n; else l.push(n); put(l)
}
export const rememberOwner = (owner: string, login: string) => upsert(owner, o => ({ owner, store: o?.store ?? '', login: login || o?.login || '', emps: o?.emps ?? [] }))
export function setStore(owner: string, store: string) {
  if (!store || allSaved().find(s => s.owner === owner)?.store === store) return
  upsert(owner, o => ({ owner, store, login: o?.login ?? '', emps: o?.emps ?? [] }))
}
export const setEmployees = (owner: string, emps: SavedEmp[]) => upsert(owner, o => ({
  owner, store: o?.store ?? '', login: o?.login ?? '',
  emps: emps.map(e => e.phone ? e : { ...e, phone: o?.emps.find(x => x.id === e.id)?.phone ?? '' }),
}))
export const rememberEmployee = (owner: string, id: string, name: string, phone: string) => upsert(owner, o => {
  const cur = o?.emps.find(e => e.id === id)
  return { owner, store: o?.store ?? '', login: o?.login ?? '', emps: [...(o?.emps ?? []).filter(e => e.id !== id), { id, name: name || cur?.name || '', phone: phone || cur?.phone || '' }] }
})
const removeShop = (owner: string) => put(allSaved().filter(s => s.owner !== owner))
const removeEmp = (owner: string, id: string) => put(allSaved().map(s => s.owner === owner ? { ...s, emps: s.emps.filter(e => e.id !== id) } : s))

function Person({ label, size, onClick, onLong }: { label: string; size: number; onClick: () => void; onLong: () => void }) {
  let timer: any
  return <button className="pcirc" onClick={onClick} onContextMenu={e => { e.preventDefault(); onLong() }}
    onTouchStart={() => { timer = setTimeout(onLong, 600) }} onTouchEnd={() => clearTimeout(timer)} onTouchMove={() => clearTimeout(timer)}>
    <span className="ring" style={{ width: size, height: size }}>
      <svg viewBox="0 0 48 48" width={size * 0.5} height={size * 0.5}><circle cx="24" cy="13" r="11.5" fill="#fff" /><path d="M2 48C2 30 46 30 46 48Z" fill="#fff" /></svg>
    </span>
    <span className="nm" style={{ maxWidth: size + 24 }}>{label}</span>
  </button>
}

/** شاشة «من أنت؟» بعد تسجيل الخروج: المدير والموظفون بدوائر مصغّرة، وكلٌّ يدخل بكلمة سره. */
export function SavedScreen({ onDone, onOther }: { onDone: () => void; onOther: () => void }) {
  const [tick, setTick] = useState(0)
  const shops = allSaved(); void tick
  const [sel, setSel] = useState<string | null>(shops.length === 1 ? shops[0].owner : null)
  const [ask, setAsk] = useState<{ s: SavedShop; e?: SavedEmp } | null>(null)
  const [drop, setDrop] = useState<{ s: SavedShop; e?: SavedEmp } | null>(null)
  const cur = shops.find(s => s.owner === sel)
  return <div className="auth saved">
    <div style={{ padding: 'calc(var(--sat) + 18px) 20px 24px', color: '#fff', display: 'flex', flexDirection: 'column', alignItems: 'center', minHeight: '100%' }}>
      <div style={{ display: 'flex', width: '100%', alignItems: 'center', gap: 10 }}>
        <div style={{ flex: 1 }}>
          <div style={{ fontSize: 26, fontWeight: 800 }}>{cur ? (cur.store || 'المحل') : 'الحسابات المحفوظة'}</div>
          {cur && shops.length > 1 && <button style={{ color: '#ffffffd9', padding: 0 }} onClick={() => setSel(null)}>‹ كل المحلات</button>}
        </div>
        <div style={{ textAlign: 'center' }}><img src="/icon-192.png" alt="" style={{ width: 54, height: 54, borderRadius: '50%', background: '#ffffff26', padding: 3 }} /><div style={{ fontSize: 12, fontWeight: 700 }}>VIP Market</div></div>
      </div>
      <div style={{ height: 18 }} />
      {!cur ? shops.map(s => <button key={s.owner} className="card" style={{ width: '100%', textAlign: 'start', margin: '5px 0', padding: 16, color: 'var(--text)' }} onClick={() => setSel(s.owner)}>
        <div style={{ fontWeight: 700, fontSize: 18 }}>{s.store || 'محل'}</div><div className="small" style={{ color: 'var(--text2)' }}>{s.emps.length} موظف</div></button>)
        : <>
          <div style={{ fontSize: 18, fontWeight: 700, marginBottom: 8 }}>تسجيل دخول المدير</div>
          <Person label="المدير" size={110} onClick={() => setAsk({ s: cur })} onLong={() => setDrop({ s: cur })} />
          {cur.emps.length > 0 && <>
            <div style={{ fontSize: 18, fontWeight: 700, margin: '22px 0 8px' }}>الموظفون</div>
            <div style={{ display: 'flex', flexWrap: 'wrap', justifyContent: 'center', gap: 6, width: '100%' }}>
              {cur.emps.map(e => <Person key={e.id} label={e.name || 'موظف'} size={84} onClick={() => setAsk({ s: cur, e })} onLong={() => setDrop({ s: cur, e })} />)}
            </div></>}
          <div style={{ fontSize: 12, opacity: .75, marginTop: 14 }}>اضغط مطولاً على دائرة لإزالتها من هذا الجهاز</div>
        </>}
      <div style={{ flex: 1, minHeight: 24 }} />
      <button className="btn out full" style={{ color: '#fff', borderColor: '#ffffffcc', height: 50 }} onClick={onOther}>خروج</button>
    </div>
    {ask && <AskDialog s={ask.s} e={ask.e} onClose={() => setAsk(null)} onDone={() => { setAsk(null); onDone() }} />}
    {drop && <Dialog title="إزالة من هذا الجهاز" onClose={() => setDrop(null)} actions={<><button className="btn out" onClick={() => setDrop(null)}>إلغاء</button>
      <button className="btn" style={{ background: 'var(--red)' }} onClick={() => { if (drop.e) removeEmp(drop.s.owner, drop.e.id); else { removeShop(drop.s.owner); setSel(null) } setDrop(null); setTick(t => t + 1) }}>إزالة</button></>}>
      <p>{drop.e ? `يُزال «${drop.e.name}» من هذا الجهاز فقط، ولا يتأثر حسابه.` : `يُزال المحل «${drop.s.store}» بكل موظفيه من هذا الجهاز فقط، ولا يتأثر الحساب نفسه.`}</p></Dialog>}
  </div>
}

function AskDialog({ s, e, onClose, onDone }: { s: SavedShop; e?: SavedEmp; onClose: () => void; onDone: () => void }) {
  const [pw, setPw] = useState(''); const [byCode, setByCode] = useState(!!e && !e.phone)
  const [err, setErr] = useState(''); const [busy, setBusy] = useState(false)
  const cannot = !e && !s.login
  async function go() {
    setErr(''); setBusy(true)
    try {
      const { authEmail, normalizeDigits } = await import('./util')
      if (!e) {
        await api.signIn(authEmail(s.login), pw)
        let admin = false
        try { admin = (await api.rpc<boolean>('am_i_admin')) === true } catch { /* ignore */ }
        if (admin) { await api.signOut(); throw new api.AuthError('الحساب أو كلمة المرور غير صحيحة') }
        const u = api.userId(); if (u) rememberOwner(u, s.login)
      } else {
        await api.employeeLogin(byCode ? { code: pw.replace(/[\s-]/g, '').toUpperCase() } : { phone: normalizeDigits(e.phone).trim(), password: pw })
        const o = api.ownerId(), u = api.userId()
        if (o && u) rememberEmployee(o, u, api.empName(), byCode ? '' : e.phone)
      }
      onDone()
    } catch (x) { setErr(api.friendlyError(x)) } finally { setBusy(false) }
  }
  return <Dialog title={e ? `دخول ${e.name || 'الموظف'}` : 'دخول المدير'} onClose={() => { if (!busy) onClose() }}
    actions={<><button className="btn out" disabled={busy} onClick={onClose}>{cannot ? 'حسناً' : 'إلغاء'}</button>
      {!cannot && <button className="btn" disabled={busy || !pw} onClick={go}>{busy ? '…' : 'دخول'}</button>}</>}>
    {cannot ? <p>لا يوجد حساب محفوظ للمدير على هذا الجهاز. اضغط «خروج» ثم ادخل بحسابك.</p> : <>
      <Field label={byCode ? 'رمز الموظف' : 'كلمة المرور'} value={pw} onChange={setPw} type={byCode ? 'text' : 'password'} />
      {e && <button className="chip" style={{ marginTop: 8 }} onClick={() => { setByCode(!byCode); setPw(''); setErr('') }}>{byCode ? 'الدخول بكلمة المرور' : 'الدخول بالرمز'}</button>}
      {err && <div className="err">{err}</div>}</>}
  </Dialog>
}
