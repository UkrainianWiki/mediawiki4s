import type {
  ExpenseColumn,
  ExpenseNoteView,
  ExpenseProblemView,
  RateView,
  TallyView
} from '../api/types'
import { daysText, listText, moneyText, numberText, rateText } from '../i18n/formats'
import { language, msg } from '../i18n/messages'
import type { MoveSaid } from '../state/spending'

/*
 * The words for payments and for the tables that have them.
 */

export function columnName(column: ExpenseColumn): string {
  return msg(`expense-${column}`)
}

/** How many payments these are, and of what sums, each in its currency. */
export function tallyText({ rows, sums, unsummed }: TallyView): string {
  const known = sums.map(({ currency, amount }) => moneyOf(amount, currency))
  // A few of many: of none of them a sum is known where there is no other.
  const all = known.length && unsummed ? [...known, msg('tally-unsummed', unsummed)] : known
  return all.length ? msg('tally', rows, listText(all)) : msg('tally-bare', rows)
}

export function moneyOf(amount: string, currency: string): string {
  return msg('tally-sum', moneyText(amount), currency)
}

/** Two days, or the first alone where the other is not after it. */
export function reachText(first: string, last: string): string {
  return daysText(first, last < first ? first : last)
}

/** A month as `2026-03`, or a year. */
export function periodText(period: string): string {
  if (!period.includes('-')) return period
  const format = new Intl.DateTimeFormat(language.value, {
    month: 'long',
    year: 'numeric',
    timeZone: 'UTC'
  })
  return format.format(new Date(`${period}-01`))
}

/** Two currencies, for a screen reader to tell one rate from another. */
export function pairText({ currency, local }: Pick<RateView, 'currency' | 'local'>): string {
  return `${currency} / ${local}`
}

export function rateIsText({ currency, local, period, rate }: RateView): string {
  return msg('rate-is', currency, rateText(rate), local, periodText(period))
}

/** What a person should know of a table; `undefined` for a note that has no words here. */
export function noteText({ note, heading, rows, first, marks }: ExpenseNoteView): string {
  const name = heading ?? ''
  const numbers = listText(first.map((row) => numberText(row)))
  const which = rows > first.length ? msg('rows-more', numbers) : numbers
  switch (note) {
    case 'windows-1251':
    case 'marks-as-written':
    case 'no-payments':
    case 'only-received':
    case 'mostly-received':
      return msg(`expense-note-${note}`)
    case 'other-forms':
    case 'several-funds':
      return msg(`expense-note-${note}`, name)
    case 'marks-in-fund':
      return msg('expense-note-marks-in-fund', name, listText(marks))
    default:
      return msg(`expense-note-${note}`, name, rows, which)
  }
}

/** Why a table gives nothing; `undefined` where only the bot's own words tell it. */
export function expenseProblemText({ problem, values }: ExpenseProblemView): string | undefined {
  return problem === 'not-opened' ? undefined : msg(`expense-problem-${problem}`, ...values)
}

/** What a person typed of a move, in words; `line` is the name of the line that it is to. */
export function moveSaidText({ amount, date, reason }: MoveSaid, line: string): string {
  const day = date ? daysText(date, date) : ''
  return msg('move-typed', amount.trim(), line, day, reason.trim())
}
