import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import * as api from './api'
import * as idb from './idb'
import * as st from './store'
import * as sync from './sync'
import { AuthScreen, MainScreen, PartyScreen, TxListScreen, TrashScreen, SettingsScreen, SettingsPage, Route, Nav } from './screens'
import { ToastHost } from './ui'
import { PosScreen } from './pos'
import { StaffPage } from './staff'
import { SavedScreen, allSaved, setStore, setEmployees } from './saved'

export function App() {
  const [ready, setReady] = useState(false)
  const [authed, setAuthed] = useState(api.hasSession())
  const [other, setOther] = useState(false)
  const ver = st.useVersion()
  const [stack, setStack] = useState<Route[]>([{ k: 'main', tab: 0 }])
  const depth = useRef(1)

  useEffect(() => { void (async () => { await st.loadAll(); setReady(true) })() }, [])
  useEffect(() => { if (ready && authed) sync.start(); return () => sync.stop() }, [ready, authed])

  useEffect(() => {
    const pop = () => { if (depth.current > 1) depth.current--; setStack(s => (s.length > 1 ? s.slice(0, -1) : s)) }
    window.addEventListener('popstate', pop); return () => window.removeEventListener('popstate', pop)
  }, [])

  const nav = useMemo<Nav>(() => ({
    push: r => { history.pushState({ d: ++depth.current }, ''); setStack(s => [...s, r]) },
    back: () => { if (depth.current > 1) history.back() },
    tab: () => {},
  }), [])
  // الانتقال بين التبويبات يستبدل الصفحة الجذر ويُفرغ ما فوقها
  const goTab = useCallback((i: number) => { depth.current = 1; setStack([{ k: 'main', tab: i }]) }, [])
  const navFull: Nav = { ...nav, tab: goTab }

  // نحفظ اسم المحل وأسماء الموظفين على الجهاز لتظهر في شاشة الحسابات بعد تسجيل الخروج (بلا كلمات سر)
  const storeName = st.data.shop?.storeName
  useEffect(() => { const o = api.ownerId(); if (authed && o && storeName) setStore(o, storeName) }, [authed, storeName, ver])
  useEffect(() => {
    const o = api.ownerId()
    if (!authed || !o || !api.isManager()) return
    void (async () => { try { setEmployees(o, ((await api.listEmployees()) ?? []).filter((e: any) => e.active === true).map((e: any) => ({ id: e.employee_id, name: e.name ?? '', phone: e.phone ?? '' }))) } catch { /* offline */ } })()
  }, [authed])
  async function afterAuth() {
    const prev = await idb.metaGet<string>('dbOwner'); const now = api.userId()
    if (prev !== now) { await idb.clearAll(); st.resetMemory(); sync.resetForNewAccount(); await idb.metaSet('dbOwner', now) }
    setOther(false); setAuthed(true)
  }
  async function logout() {
    sync.stop(); await api.signOut(); await idb.clearAll(); st.resetMemory(); sync.resetForNewAccount()
    depth.current = 1; setStack([{ k: 'main', tab: 0 }]); setOther(false); setAuthed(false)
  }

  if (!ready) return null
  if (!authed || !api.hasSession()) {
    const hasSaved = allSaved().length > 0
    return <>{hasSaved && !other ? <SavedScreen onDone={afterAuth} onOther={() => setOther(true)} /> : <AuthScreen onDone={afterAuth} onBack={hasSaved ? () => setOther(false) : undefined} />}<ToastHost /></>
  }
  const r = stack[stack.length - 1]
  return <>
    {r.k === 'main' && <MainScreen tab={r.tab} nav={navFull} />}
    {r.k === 'debtor' && <PartyScreen key={r.id} id={r.id} supplier={false} nav={navFull} />}
    {r.k === 'supplier' && <PartyScreen key={r.id} id={r.id} supplier nav={navFull} />}
    {r.k === 'txs' && <TxListScreen sup={r.sup} nav={navFull} />}
    {r.k === 'trash' && <TrashScreen kind={r.kind} nav={navFull} />}
    {r.k === 'settings' && <SettingsScreen nav={navFull} onLogout={logout} />}
    {r.k === 'pos' && <PosScreen key={r.key} k={r.key} nav={navFull} />}
    {r.k === 'page' && r.key === 'staff' && api.isManager() && <StaffPage onBack={nav.back} />}
    {r.k === 'page' && r.key !== 'staff' && <SettingsPage pageKey={r.key} nav={navFull} onLogout={logout} />}
    <ToastHost />
  </>
}
