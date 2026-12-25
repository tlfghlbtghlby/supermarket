import { useSyncExternalStore } from 'react'
const KEY = 'prefs'
let p: Record<string, any> = (() => { try { return JSON.parse(localStorage.getItem(KEY) || '{}') } catch { return {} } })()
const subs = new Set<() => void>()
export const setPref = (k: string, v: any) => { p = { ...p, [k]: v }; localStorage.setItem(KEY, JSON.stringify(p)); applyTheme(); subs.forEach(f => f()) }
export const usePrefs = () => useSyncExternalStore(l => { subs.add(l); return () => { subs.delete(l) } }, () => p)
export const getPref = <T,>(k: string, d: T): T => (p[k] === undefined ? d : p[k])
export function applyTheme() {
  const dark = getPref('dark', true)
  document.documentElement.classList.toggle('dark', dark)
  document.querySelector('meta[name=theme-color]')?.setAttribute('content', dark ? '#0B0D14' : '#F4F6FB')
}
export const HOME_CARDS: [string, string][] = [
  ['suppliers', 'الموردين'], ['customers', 'الزبائن'], ['cust_debt', 'ديون الزبائن'],
  ['sup_debt', 'ديون الموردين'], ['sup_today', 'حركات الموردين اليوم'], ['cust_today', 'حركات الزبائن اليوم'],
]
