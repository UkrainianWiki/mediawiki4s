import type { BudgetAnswer, BudgetLineView, LineAt, PaymentName, PaymentView } from '../api/types'
import { dayText, listText, orText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import {
  isPayable,
  knownCategories,
  lineAtId,
  lineAtOf,
  noCategory,
  type PartSaid,
  sameCategory
} from '../state/payments'
import { allLines } from '../state/useBudget'
import { amountText, lineText } from './budgetTexts'
import { moneyOf } from './expenseTexts'

/*
 * The words for a single payment: what it is called, where it is and of which category.
 */

/** A line that can be chosen; its `key` is a `lineAtId`, since each fund has keys of its own. */
export type LineToChoose = Pick<BudgetLineView, 'key' | 'number' | 'name'>

/** The lines of all funds of the year, each with its fund where there are several. */
export function linesToChoose({ shown, funds }: BudgetAnswer): LineToChoose[] {
  const withLines = shown.filter(({ lines }) => lines.length)
  return withLines.flatMap(({ fund, year, lines }) => {
    const of = withLines.length > 1 ? funds.find(({ id }) => id === fund)?.name : undefined
    return allLines(lines).map(({ key, number, name }) => ({
      key: lineAtId({ fund, year, key }),
      number,
      name: of === undefined ? name : `${name} (${of})`
    }))
  })
}

/** By its number and name, or by the key that is left of it. */
export function lineAtText(line: LineAt, view: BudgetAnswer): string {
  const found = linesToChoose(view).find(({ key }) => key === lineAtId(line))
  return found ? lineText(found) : msg('budget-lost', line.key)
}

export function categoryText(key: string | null, view: BudgetAnswer): string {
  if (key === null) return msg('payment-without-category')
  const found = knownCategories(view.categories).find((one) => one.key === key)
  return found?.name ?? msg('category-unknown', key)
}

/** A payment by its day and its sum; whom it was paid to only where a person looks at the list. */
export function bareName({ day, amount, currency }: Partial<PaymentName> | PaymentView): string {
  return msg(
    'payment-name-bare',
    day ? dayText(day) : msg('payment-no-day'),
    amount && currency ? moneyOf(amount, currency) : msg('payment-no-sum')
  )
}

/** The same with the number of its document, by which it is found in its file. */
export function numberedName(payment: Partial<PaymentName> | PaymentView): string {
  const name = bareName(payment)
  return payment.document ? msg('payment-name-number', name, payment.document) : name
}

export function paymentText(payment: PaymentView): string {
  const { day, amount, currency, payee } = payment
  const name = payee.trim()
    ? msg(
        'payment-name',
        day ? dayText(day) : msg('payment-no-day'),
        amount && currency ? moneyOf(amount, currency) : msg('payment-no-sum'),
        payee
      )
    : bareName(payment)
  return isPayable(payment) && payment.of > 1
    ? msg('payment-name-nth', name, payment.nth, payment.of)
    : name
}

/** A line with a category, or that the money was not from a grant; none where nothing is said. */
export function saidText(
  { line, noGrant, words, category }: PartSaid,
  view: BudgetAnswer
): string | undefined {
  const isOf = category !== noCategory && category !== sameCategory
  const where = noGrant
    ? msg('payment-no-grant')
    : line === null
      ? words.trim() ? msg('quoted', words.trim()) : undefined
      : lineAtText(lineAtOf(line), view)
  if (where === undefined) {
    return isOf ? msg('payment-suggested-category', categoryText(category, view)) : undefined
  }
  return isOf ? msg('payment-with-category', where, categoryText(category, view)) : where
}

/** What is suggested for a payment: one line, or several of which a person has to choose. */
export function suggestedText(
  { suggested, suggestedCategories }: PaymentView,
  view: BudgetAnswer
): string {
  const lines = orText(suggested.map((line) => lineAtText(line, view)))
  const categories = orText(suggestedCategories.map((key) => categoryText(key, view)))
  if (!suggested.length) return msg('payment-suggested-category', categories)
  return suggestedCategories.length ? msg('payment-with-category', lines, categories) : lines
}

/** All that a person said of a payment, its parts too. */
export function allSaidText(said: PartSaid[], currency: string, view: BudgetAnswer): string {
  const texts = said.flatMap((part) => {
    const text = saidText(part, view)
    const sum = part.amount.trim()
    if (!sum) return text === undefined ? [] : [text]
    const amount = msg('tally-sum', sum, currency)
    return [text === undefined ? amount : msg('payment-part-of', amount, text)]
  })
  return texts.length ? listText(texts) : msg('payment-lost-nothing')
}

/** What is left of a line now, of whichever fund it is, or by how much it is `over` its budget. */
export function leftOnLine(
  line: LineAt,
  { shown, funds }: BudgetAnswer
): { text: string; over?: 'over' | 'over-least' } | undefined {
  const fund = shown.find((one) => one.fund === line.fund && one.year === line.year)
  const left = allLines(fund?.lines ?? []).find(({ key }) => key === line.key)?.left
  const currency = funds.find(({ id }) => id === line.fund)?.currency
  if (!left || currency === undefined) return undefined
  const isOver = left.amount.startsWith('-')
  const sum = msg('tally-sum', amountText(left.amount.replace(/^-/, '')), currency)
  if (isOver) return { text: sum, over: left.atMost ? 'over-least' : 'over' }
  return { text: left.atMost ? msg('budget-at-most', sum) : sum }
}
