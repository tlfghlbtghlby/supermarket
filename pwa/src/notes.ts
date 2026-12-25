import { useSyncExternalStore } from 'react'
import * as api from './api'
import { getPref } from './prefs'

export type Note = { id: string; title: string; body: string; at: string }
let list: Note[] = []
const subs = new Set<() => void>()
export const useNotes = () => useSyncExternalStore(l => { subs.add(l); return () => { subs.delete(l) } }, () => list)
export async function loadNotes() {
  try {
    const r = await api.rpc<any[]>('my_notifications')
    list = (Array.isArray(r) ? r : []).map(o => ({ id: String(o.id), title: String(o.title ?? ''), body: String(o.body ?? ''), at: String(o.created_at ?? '') }))
    subs.forEach(f => f())
  } catch { /* بلا إنترنت */ }
}
export const unread = (l: Note[]) => { const seen = getPref<string>('notes_seen', ''); return l.filter(n => n.at > seen).length }
