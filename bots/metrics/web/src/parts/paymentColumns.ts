import type { BudgetLineView, BudgetTotalView } from '../api/types'
import { moneyText } from '../i18n/formats'
import { msg } from '../i18n/messages'

/*
 * The columns of a budget that single payments and moves of money make. The bot reckons all of it:
 * here is only how it is written.
 */

type Sums = Pick<BudgetLineView | BudgetTotalView, 'moved' | 'spent' | 'left'>

export interface PaymentColumn {
  key: keyof Sums
  /** No sum in it is certain, so that its name says so once in place of each cell. */
  isUnsure: boolean
}

const keys = ['moved', 'spent', 'left'] as const

/** Those in which one of `all` has something. */
export function paymentColumns(all: Sums[]): PaymentColumn[] {
  return keys
    .filter((key) => all.some((one) => one[key] !== null))
    .map((key) => ({ key, isUnsure: all.every((one) => isUnsure(one, key) ?? true) && key !== 'moved' }))
}

/** `undefined` where nothing is known. */
function isUnsure({ spent, left }: Sums, key: keyof Sums): boolean | undefined {
  if (key === 'spent') return spent?.atLeast
  return key === 'left' ? left?.atMost : false
}

export function paymentHeading({ key, isUnsure }: PaymentColumn): string {
  if (key === 'moved') return msg('spent-moved')
  if (key === 'spent') return msg(isUnsure ? 'spent-column-least' : 'spent-column')
  return msg(isUnsure ? 'spent-left-most' : 'spent-left')
}

export function paymentText({ moved, spent, left }: Sums, { key, isUnsure }: PaymentColumn): string {
  if (key === 'moved') return moved === null ? msg('mark-not-known') : movedText(moved)
  if (key === 'spent') {
    if (spent === null) return msg('mark-not-known')
    const text = moneyText(spent.amount)
    return spent.atLeast && !isUnsure ? msg('budget-at-least', text) : text
  }
  if (left === null) return msg('mark-not-known')
  const text = moneyText(left.amount)
  return left.atMost && !isUnsure ? msg('budget-at-most', text) : text
}

/** With a sign, since it is from a line or to it. */
function movedText(amount: string): string {
  return amount.startsWith('-') || /^[0.]*$/.test(amount) ? moneyText(amount) : `+${moneyText(amount)}`
}
