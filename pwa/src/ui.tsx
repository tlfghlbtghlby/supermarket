import { ReactNode, useEffect, useState } from 'react'
import { fmtDate, fmtDateTime, fmtMoney, evalExpr } from './util'

const P: Record<string, string> = {
  user: 'M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2M12 3a4 4 0 1 0 0 8 4 4 0 0 0 0-8z',
  users: 'M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2M9 3a4 4 0 1 0 0 8 4 4 0 0 0 0-8zM23 21v-2a4 4 0 0 0-3-3.87M16 3.13a4 4 0 0 1 0 7.75',
  refresh: 'M23 4v6h-6M1 20v-6h6M3.5 9a9 9 0 0 1 14.9-3.4L23 10M1 14l4.6 4.4A9 9 0 0 0 20.5 15',
  bell: 'M18 8A6 6 0 0 0 6 8c0 7-3 9-3 9h18s-3-2-3-9M13.7 21a2 2 0 0 1-3.4 0',
  shield: 'M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z',
  settings: 'M4 21v-7M4 10V3M12 21v-9M12 8V3M20 21v-5M20 12V3M1 14h6M9 8h6M17 16h6',
  menu: 'M3 12h18M3 6h18M3 18h18',
  search: 'M11 3a8 8 0 1 0 0 16 8 8 0 0 0 0-16zM21 21l-4.35-4.35',
  plus: 'M12 5v14M5 12h14',
  back: 'M5 12h14M12 5l7 7-7 7',
  chev: 'M15 18l-6-6 6-6',
  trash: 'M3 6h18M8 6V4h8v2M19 6l-1 14H6L5 6M10 11v6M14 11v6',
  calc: 'M6 2h12a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2zM8 6h8M8 11h.01M12 11h.01M16 11h.01M8 15h.01M12 15h.01M16 15h.01M8 19h.01M12 19h.01',
  send: 'M22 2L11 13M22 2l-7 20-4-9-9-4 20-7z',
  home: 'M3 10l9-7 9 7v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM9 22V12h6v10',
  truck: 'M1 3h15v13H1zM16 8h4l3 3v5h-7zM5.5 16a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5zM18.5 16a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5z',
  down: 'M7 13l5 5 5-5M7 6l5 5 5-5',
  up: 'M17 11l-5-5-5 5M17 18l-5-5-5 5',
  wallet: 'M20 7H5a2 2 0 0 1 0-4h13v4zM3 5v14a2 2 0 0 0 2 2h15V7M16 14h.01',
  note: 'M12 20h9M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4z',
  undo: 'M3 7v6h6M3 13a9 9 0 1 0 3-6.7L3 9',
  lock: 'M5 11h14v10H5zM8 11V7a4 4 0 0 1 8 0v4',
  moon: 'M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z',
  logout: 'M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4M16 17l5-5-5-5M21 12H9',
  eye: 'M1 12s4-8 11-8 11 8 11 8-4 8-11 8S1 12 1 12zM12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6z',
  edit: 'M11 4H4a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7M18.5 2.5a2.1 2.1 0 0 1 3 3L12 15l-4 1 1-4z',
  warn: 'M10.3 3.9L1.8 18a2 2 0 0 0 1.7 3h17a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0zM12 9v4M12 17h.01',
  cloud: 'M18 10h-1.3A8 8 0 1 0 9 20h9a5 5 0 0 0 0-10z',
  bolt: 'M13 2L3 14h9l-1 8 10-12h-9z',
  box: 'M21 8l-9-5-9 5v8l9 5 9-5zM3 8l9 5 9-5M12 13v8',
  cart: 'M6 6h15l-1.5 9H8zM6 6L5 3H2M9 20.5h.01M18 20.5h.01',
  receipt: 'M5 2h14v20l-3-2-2 2-2-2-2 2-2-2-3 2zM9 7h6M9 11h6M9 15h4',
  chart: 'M3 3v18h18M7 15l4-4 3 3 5-6',
  cash: 'M2 6h20v12H2zM12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6z',
  minus: 'M5 12h14',
  scan: 'M3 7V4h3M18 4h3v3M21 17v3h-3M6 20H3v-3M7 8v8M11 8v8M15 8v8',
  hist: 'M3 12a9 9 0 1 0 3-6.7L3 8M3 3v5h5M12 7v5l3 2',
  tel: 'M22 16.9v3a2 2 0 0 1-2.2 2 19.8 19.8 0 0 1-8.6-3.1 19.5 19.5 0 0 1-6-6A19.8 19.8 0 0 1 2.1 4.2 2 2 0 0 1 4.1 2h3a2 2 0 0 1 2 1.7c.1 1 .4 1.9.7 2.8a2 2 0 0 1-.5 2.1L8.1 9.9a16 16 0 0 0 6 6l1.3-1.3a2 2 0 0 1 2.1-.4c.9.3 1.8.6 2.8.7a2 2 0 0 1 1.7 2z',
}
export function Icon({ n, size }: { n: string; size?: number }) {
  return <svg className="i" viewBox="0 0 24 24" style={size ? { width: size, height: size } : undefined}><path d={P[n] ?? ''} /></svg>
}

const COLORS = ['#0F766E', '#2563EB', '#7C3AED', '#DB2777', '#EA580C', '#0891B2', '#65A30D', '#B45309']
export function Avatar({ name, size = 44 }: { name: string; size?: number }) {
  let h = 0; for (const c of name) h = (h * 31 + c.charCodeAt(0)) | 0
  return <div className="avatar" style={{ width: size, height: size, background: COLORS[Math.abs(h) % COLORS.length], fontSize: size * 0.4 }}>{[...name.trim()][0] ?? '؟'}</div>
}

export function StatTile({ value, label, icon, hidden, onClick }: { value: string; label: string; icon: string; hidden: boolean; onClick?: () => void }) {
  return <button className="tile" onClick={onClick}><div className="t"><div className="v">{hidden ? '••••' : value}</div><div className="l">{label}</div></div><Icon n={icon} /></button>
}

export function TxCard({ who, whoLabel, positive, badge, amount, at, balanceAfter, notes, cur, onClick }: {
  who: string; whoLabel: string; positive: boolean; badge: string; amount: number; at: string; balanceAfter: number; notes: string; cur: string; onClick?: () => void }) {
  const c = positive ? 'var(--green)' : 'var(--orange)'
  return <button className="txcard" onClick={onClick}>
    <div className="top">
      <div className="circ" style={{ background: `color-mix(in srgb,${c} 20%,transparent)`, color: c }}><Icon n={positive ? 'down' : 'up'} /></div>
      <div className="grow"><div className="amt" style={{ color: c }}>{fmtMoney(amount)}</div><div className="muted small">{fmtDate(at)}</div></div>
      <div className="pill" style={{ background: `color-mix(in srgb,${c} 16%,transparent)`, color: c }}>{badge}</div>
    </div>
    <div className="inner"><div><small>{whoLabel}</small><b>{who}</b></div><div className="right"><small>وقت الإضافة</small><b>{fmtDateTime(at)}</b></div></div>
    <div className="line"><Icon n="wallet" />الرصيد بعد الحركة: {fmtMoney(balanceAfter)} {cur}</div>
    <div className="line"><Icon n="note" />الملاحظة: {notes.trim() || 'لا يوجد ملاحظات'}</div>
  </button>
}

export function Sheet({ onClose, children }: { onClose: () => void; children: ReactNode }) {
  return <div className="overlay" onClick={onClose}><div className="sheet" onClick={e => e.stopPropagation()}>{children}</div></div>
}
export function Dialog({ title, onClose, children, actions }: { title: string; onClose: () => void; children: ReactNode; actions?: ReactNode }) {
  return <div className="overlay mid" onClick={onClose}><div className="dialog" onClick={e => e.stopPropagation()}><h3>{title}</h3>{children}{actions && <div className="actions">{actions}</div>}</div></div>
}
export function Confirm({ title, text, ok, danger, onClose, onOk }: { title: string; text: string; ok: string; danger?: boolean; onClose: () => void; onOk: () => void }) {
  return <Dialog title={title} onClose={onClose} actions={<><button className="btn out" onClick={onClose}>إلغاء</button><button className={'btn ' + (danger ? 'danger' : '')} onClick={() => { onClose(); onOk() }}>{ok}</button></>}><div className="muted">{text}</div></Dialog>
}
export function Field({ label, value, onChange, type = 'text', inputMode, placeholder, multiline }: { label: string; value: string; onChange: (v: string) => void; type?: string; inputMode?: 'numeric' | 'tel' | 'decimal' | 'text' | 'email'; placeholder?: string; multiline?: boolean }) {
  return <><label className="f">{label}</label>{multiline
    ? <textarea className="input" rows={3} value={value} placeholder={placeholder} onChange={e => onChange(e.target.value)} />
    : <input className="input" type={type} inputMode={inputMode} value={value} placeholder={placeholder} onChange={e => onChange(e.target.value)} />}</>
}
export function Toggle({ on, onChange }: { on: boolean; onChange: (v: boolean) => void }) {
  return <span className={'toggle' + (on ? ' on' : '')} role="switch" aria-checked={on} onClick={e => { e.stopPropagation(); onChange(!on) }} />
}
export function Nav({ icon, title, sub, color = 'var(--blue)', onClick, right }: { icon: string; title: string; sub?: string; color?: string; onClick?: () => void; right?: ReactNode }) {
  return <button className="nav" onClick={onClick}>
    <div className="ibox" style={{ background: `color-mix(in srgb,${color} 16%,transparent)`, color }}><Icon n={icon} /></div>
    <div className="grow right" style={{ textAlign: 'start' }}><div className="name">{title}</div>{sub && <div className="muted small">{sub}</div>}</div>
    {right ?? <Icon n="chev" />}
  </button>
}
export function TopBar({ title, onBack, children }: { title: string; onBack?: () => void; children?: ReactNode }) {
  return <div className="topbar">{onBack && <button className="icon-btn" onClick={onBack} aria-label="رجوع"><Icon n="back" /></button>}<h1>{title}</h1>{children}</div>
}

let toastSet: ((s: string) => void) | null = null
export const say = (s: string) => toastSet?.(s)
export function ToastHost() {
  const [t, setT] = useState('')
  useEffect(() => { toastSet = setT; return () => { toastSet = null } }, [])
  useEffect(() => { if (!t) return; const x = setTimeout(() => setT(''), 3500); return () => clearTimeout(x) }, [t])
  return t ? <div className="toast">{t}</div> : null
}

export function CalcDialog({ initial, onClose, onResult }: { initial: string; onClose: () => void; onResult: (v: number) => void }) {
  const [x, setX] = useState(initial)
  const v = evalExpr(x)
  const keys = ['7', '8', '9', '÷', '4', '5', '6', '×', '1', '2', '3', '-', '0', '.', '⌫', '+']
  const press = (k: string) => setX(s => (k === '⌫' ? s.slice(0, -1) : s + (k === '÷' ? '/' : k === '×' ? '*' : k)))
  return <Dialog title="الحاسبة" onClose={onClose} actions={<><button className="btn out" onClick={onClose}>إلغاء</button><button className="btn" disabled={v == null} onClick={() => v != null && onResult(v)}>موافق</button></>}>
    <input className="input" dir="ltr" inputMode="none" value={x} onChange={e => setX(e.target.value)} style={{ fontSize: 22, textAlign: 'end' }} />
    <div className="muted" dir="ltr" style={{ textAlign: 'end', minHeight: 22, marginTop: 4 }}>{v != null ? '= ' + fmtMoney(v) : ''}</div>
    <div className="calc">{keys.map(k => <button key={k} onClick={() => press(k)}>{k}</button>)}</div>
    <button className="btn out full" style={{ marginTop: 8 }} onClick={() => setX('')}>مسح</button>
  </Dialog>
}
