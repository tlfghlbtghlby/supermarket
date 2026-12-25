// طبقة صغيرة فوق IndexedDB: التخزين المحلي الخاص بالتطبيق على الجهاز
const NAME = 'debtbook'
const VER = 1
export const TABLES = ['debtors', 'transactions', 'suppliers', 'supplier_transactions', 'records'] as const
export type TableName = (typeof TABLES)[number]

let dbp: Promise<IDBDatabase> | null = null
export function open(): Promise<IDBDatabase> {
  if (dbp) return dbp
  dbp = new Promise((res, rej) => {
    const r = indexedDB.open(NAME, VER)
    r.onupgradeneeded = () => {
      const d = r.result
      for (const t of TABLES) d.createObjectStore(t, { keyPath: 'id' })
      d.createObjectStore('shop', { keyPath: 'ownerId' })
      d.createObjectStore('outbox', { keyPath: 'seq', autoIncrement: true })
      d.createObjectStore('meta')
    }
    r.onsuccess = () => res(r.result)
    r.onerror = () => rej(r.error)
  })
  return dbp
}
const done = (t: IDBTransaction) => new Promise<void>((res, rej) => { t.oncomplete = () => res(); t.onerror = () => rej(t.error); t.onabort = () => rej(t.error) })
const req = <T,>(r: IDBRequest<T>) => new Promise<T>((res, rej) => { r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error) })

export async function getAll<T>(store: string): Promise<T[]> {
  const d = await open()
  return req(d.transaction(store).objectStore(store).getAll()) as Promise<T[]>
}
export async function putMany(store: string, rows: unknown[]) {
  if (!rows.length) return
  const d = await open(); const t = d.transaction(store, 'readwrite')
  const s = t.objectStore(store); rows.forEach(r => s.put(r)); await done(t)
}
export type Batch = { puts?: [string, unknown][]; addOutbox?: unknown[]; delOutbox?: number[]; deletes?: [string, string][] }
export async function batch(b: Batch): Promise<number[]> {
  const d = await open()
  const names = new Set<string>()
  b.puts?.forEach(([s]) => names.add(s)); b.deletes?.forEach(([s]) => names.add(s))
  if (b.addOutbox?.length || b.delOutbox?.length) names.add('outbox')
  if (!names.size) return []
  const t = d.transaction([...names], 'readwrite')
  b.puts?.forEach(([s, r]) => t.objectStore(s).put(r))
  b.deletes?.forEach(([s, k]) => t.objectStore(s).delete(k))
  b.delOutbox?.forEach(k => t.objectStore('outbox').delete(k))
  const seqs: number[] = []
  b.addOutbox?.forEach(o => { const r = t.objectStore('outbox').add(o); r.onsuccess = () => seqs.push(r.result as number) })
  await done(t)
  return seqs
}
export async function clearAll() {
  const d = await open()
  const names = [...TABLES, 'shop', 'outbox', 'meta']
  const t = d.transaction(names, 'readwrite'); names.forEach(n => t.objectStore(n).clear()); await done(t)
}
export async function metaGet<T>(k: string): Promise<T | undefined> {
  const d = await open(); return req(d.transaction('meta').objectStore('meta').get(k)) as Promise<T | undefined>
}
export async function metaSet(k: string, v: unknown) {
  const d = await open(); const t = d.transaction('meta', 'readwrite'); t.objectStore('meta').put(v, k); await done(t)
}
