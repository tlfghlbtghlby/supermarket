import { fmtDate, fmtMoney, nowIso } from './util'

export const DEF_MSG_DEBT = 'السلام عليكم {NAME}، تم تسجيل دين بمبلغ {AMOUNT} {CURRENCY} في {STORE}.\n{PREVIOUS_LINE}إجمالي المستحق: {BALANCE} {CURRENCY}'
export const DEF_MSG_PAY = 'السلام عليكم {NAME}، شكراً لكم، تم استلام دفعة بمبلغ {AMOUNT} {CURRENCY} في {STORE}.\n{PREVIOUS_LINE}المتبقي عليكم: {BALANCE} {CURRENCY}'
export const DEF_MSG_REMIND = 'السلام عليكم {NAME}، نذكّركم بأن المبلغ المستحق عليكم في {STORE} هو {BALANCE} {CURRENCY}. شكراً لكم.'

export function fillTemplate(tpl: string, name: string, store: string, amount: number, cur: string, balance: number, previous: number | null, showPrev = true) {
  const prevLine = showPrev && previous != null ? `الدين السابق: ${fmtMoney(previous)} ${cur}\n` : ''
  return tpl.split('{PREVIOUS_LINE}').join(prevLine).split('{NAME}').join(name).split('{STORE}').join(store)
    .split('{AMOUNT}').join(fmtMoney(amount)).split('{CURRENCY}').join(cur).split('{BALANCE}').join(fmtMoney(balance))
    .split('{PREVIOUS}').join(fmtMoney(previous ?? 0)).split('{DATE}').join(fmtDate(nowIso()))
}
