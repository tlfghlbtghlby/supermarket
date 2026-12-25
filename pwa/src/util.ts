export const nowIso = () => new Date().toISOString()

export const normTs = (s?: string | null) => (s ? (s.endsWith('+00:00') ? s.slice(0, -6) + 'Z' : s) : null)

export const parseTime = (s?: string | null): number | null => {
  const n = normTs(s)
  if (!n) return null
  const t = Date.parse(n)
  return Number.isNaN(t) ? null : t
}

const p2 = (n: number) => String(n).padStart(2, '0')
export function fmtDate(s?: string | null) {
  const t = parseTime(s); if (t == null) return ''
  const d = new Date(t)
  return `${d.getFullYear()}-${p2(d.getMonth() + 1)}-${p2(d.getDate())}`
}
export function fmtDateTime(s?: string | null) {
  const t = parseTime(s); if (t == null) return ''
  const d = new Date(t)
  return `${fmtDate(s)} ${p2(d.getHours())}:${p2(d.getMinutes())}`
}
export const fmtMoney = (v: number) => Math.round(v).toString().replace(/\B(?=(\d{3})+(?!\d))/g, ',').replace(/^-,/, '-')
export const fmtQty = (v: number) => (Math.round(v * 1000) / 1000).toString()

export const CURRENCIES: [string, string][] = [
  ['د.ع', 'دينار عراقي'], ['$', 'دولار أمريكي'], ['€', 'يورو'], ['£', 'جنيه إسترليني'],
  ['ر.س', 'ريال سعودي'], ['د.إ', 'درهم إماراتي'], ['د.ك', 'دينار كويتي'], ['ر.ق', 'ريال قطري'],
  ['د.ب', 'دينار بحريني'], ['ر.ع', 'ريال عماني'], ['د.أ', 'دينار أردني'], ['ج.م', 'جنيه مصري'],
  ['ل.ل', 'ليرة لبنانية'], ['ل.س', 'ليرة سورية'], ['ر.ي', 'ريال يمني'], ['د.ل', 'دينار ليبي'],
  ['د.ت', 'دينار تونسي'], ['د.ج', 'دينار جزائري'], ['د.م', 'درهم مغربي'], ['ج.س', 'جنيه سوداني'],
  ['ل.ت', 'ليرة تركية'], ['ر.إ', 'ريال إيراني'], ['₹', 'روبية هندية'], ['¥', 'ين / يوان'],
  ['₽', 'روبل روسي'], ['CHF', 'فرنك سويسري'], ['CAD', 'دولار كندي'], ['AUD', 'دولار أسترالي'],
]
export const currencyLabel = (c: string) => (!c.trim() || c.trim() === 'دينار عراقي' ? 'د.ع' : c.trim())

export function normalizeDigits(s: string) {
  let o = ''
  for (const ch of s) {
    const c = ch.charCodeAt(0)
    if (c >= 0x660 && c <= 0x669) o += String(c - 0x660)
    else if (c >= 0x6f0 && c <= 0x6f9) o += String(c - 0x6f0)
    else if (ch === '٬' || ch === '،') o += ','
    else if (ch === '٫') o += '.'
    else o += ch
  }
  return o
}
export function parseAmount(s: string): number | null {
  const t = normalizeDigits(s).replace(/[, ]/g, '').trim()
  if (!t) return null
  const n = Number(t)
  return Number.isFinite(n) ? n : null
}
export function normalizePhone(input: string) {
  let d = normalizeDigits(input).replace(/\D/g, '')
  if (d.startsWith('00964')) d = d.slice(5); else if (d.startsWith('964')) d = d.slice(3)
  if (d.startsWith('0')) d = d.slice(1)
  return d
}
export function whatsappNumber(input: string) {
  let d = normalizeDigits(input).replace(/\D/g, '')
  if (d.startsWith('00')) d = d.slice(2)
  if (d.startsWith('0')) d = '964' + d.slice(1)
  else if (d.length === 10 && d.startsWith('7')) d = '964' + d
  return d
}
export function authEmail(input: string) {
  const t = normalizeDigits(input.trim())
  if (t.includes('@')) return t.toLowerCase()
  const digits = normalizePhone(t)
  if (digits.length >= 6) return `phone_${digits}@supermarket.app`
  const base = t.replace(/[^\p{L}\p{N}]/gu, '').toLowerCase() || 'user'
  return `${base}@supermarket.app`
}
export const uuid = () => crypto.randomUUID()

/** حاسبة بسيطة: + - * / وأقواس */
export function evalExpr(src: string): number | null {
  const s = normalizeDigits(src).replace(/[×x]/g, '*').replace(/÷/g, '/').replace(/[, ]/g, '')
  let i = 0
  const peek = () => s[i]
  function num(): number {
    const st = i
    while (i < s.length && /[0-9.]/.test(s[i])) i++
    if (st === i) throw new Error('x')
    return Number(s.slice(st, i))
  }
  function atom(): number {
    if (peek() === '(') { i++; const v = expr(); if (peek() !== ')') throw new Error('x'); i++; return v }
    if (peek() === '-') { i++; return -atom() }
    return num()
  }
  function term(): number {
    let v = atom()
    while (peek() === '*' || peek() === '/') { const o = s[i++]; const r = atom(); v = o === '*' ? v * r : v / r }
    return v
  }
  function expr(): number {
    let v = term()
    while (peek() === '+' || peek() === '-') { const o = s[i++]; const r = term(); v = o === '+' ? v + r : v - r }
    return v
  }
  try { const v = expr(); return i === s.length && Number.isFinite(v) ? v : null } catch { return null }
}
