import {
  budgetProblemReasons,
  type BudgetAnswer,
  type BudgetFills,
  type BudgetFindingView,
  type BudgetLineView,
  type BudgetProblemView,
  type BudgetSourceView,
  type BudgetSumView,
  type PaysForView,
  type PreviewLineView
} from '../api/types'
import { dayText, daysText, listText, moneyText } from '../i18n/formats'
import { msg, type MessageKey } from '../i18n/messages'
import type { FundSaid, LineSaid } from '../state/useBudget'
import { reasonText } from './findingTexts'
import { programmeText } from './names'

/*
 * The words for the budget, and what a name tells of a spreadsheet or of a line.
 */

/** The columns of sums, in their order, each with its heading. */
const columns = {
  requested: 'budget-requested',
  granted: 'budget-granted',
  reported: 'budget-reported'
} as const satisfies Record<BudgetFills, MessageKey>

export const allColumns = Object.keys(columns) as BudgetFills[]

export function columnText(column: BudgetFills): string {
  return msg(columns[column])
}

export function sumText(sum: BudgetSumView | null): string {
  if (sum === null) return msg('mark-not-known')
  return sum.atLeast ? msg('budget-at-least', moneyText(sum.amount)) : moneyText(sum.amount)
}

export function amountText(amount: string | null): string {
  return amount === null ? msg('mark-not-known') : moneyText(amount)
}

/** A line by its number and its name. Two lines may have one number. */
export function lineText({ number, name }: Pick<BudgetLineView, 'number' | 'name'>): string {
  return number === null ? name : `${number} ${name}`
}

export function previewLineText(line: PreviewLineView): string {
  return line.total ? msg('budget-total') : lineText(line)
}

type Known = Pick<BudgetAnswer, 'ours' | 'activities'>

/** What a line pays for, each by its name: programmes, or a direction. */
export function paysTexts(pays: PaysForView | null, { ours }: Known): string[] {
  if (pays === null) return []
  if (pays.direction !== null) {
    const found = ours.directions.find(({ id }) => id === pays.direction)
    return [found ? msg('budget-direction', found.name) : msg('budget-lost', pays.direction)]
  }
  return pays.programmes.map((id) => {
    const found = ours.programmes.find((one) => one.id === id)
    return found ? programmeText(ours, found) : msg('budget-lost', id)
  })
}

export function activityText(id: string, { activities }: Known): string {
  const found = activities.find((one) => one.id === id)
  return found ? msg('budget-activity', found.name) : msg('budget-lost', id)
}

export function sourceText({ kind, where, sheet, readOn }: BudgetSourceView): string {
  const day = dayText(readOn)
  if (kind === 'typed') return msg('budget-source-typed', day)
  if (kind === 'address') {
    return sheet === null
      ? msg('budget-source-address-bare', day)
      : msg('budget-source-address', sheet, day)
  }
  return sheet === null
    ? msg('budget-source-file-bare', where ?? '', day)
    : msg('budget-source-file', where ?? '', sheet, day)
}

/** What does not add up; `line` is the name of the line that it is of. */
export function findingText(
  { check, column, sum, other, atLeast }: BudgetFindingView,
  line: string
): string {
  const [own, others] = [moneyText(sum), moneyText(other)]
  const least = atLeast ? msg('budget-at-least', others) : others
  switch (check) {
    case 'parts-differ':
      return msg('budget-check-parts', line, columnText(column), own, least)
    case 'total-differs':
      return msg('budget-check-total', columnText(column), own, least)
    case 'published-differs':
      return msg('budget-check-published', own, least)
    case 'spent-differs':
      return line
        ? msg('budget-check-spent', line, own, least)
        : msg('budget-check-spent-total', own, least)
    case 'over-budget':
      return line
        ? msg('budget-check-over', line, own, least)
        : msg('budget-check-over-total', own, least)
  }
}

/** Why a workbook cannot be kept, as a sentence. */
export function problemText(problem: BudgetProblemView): string {
  const text = problemReason(problem)
  const isOwn = (budgetProblemReasons as readonly string[]).includes(problem.reason)
  return isOwn ? text : msg('budget-not-read', text)
}

/** The reason alone, which stands after words such as “cannot be read”. */
export function problemReason({ reason, values, text }: BudgetProblemView): string {
  switch (reason) {
    case 'other-year':
      return msg('budget-problem-other-year', ...values.map(dayText))
    case 'other-currency':
      return msg('budget-problem-other-currency', ...values)
    case 'several-sheets':
    case 'no-such-sheet':
    case 'no-such-fund':
    case 'unknown-form':
      return msg(`budget-problem-${reason}`)
    default:
      return reasonText({ reason, values, text })
  }
}

/** Whether a workbook was found of another form: a report by the words for it, and so on. */
const forms: { fills: BudgetFills; words: RegExp }[] = [
  { fills: 'reported', words: /report|spent|expense|звіт|витра/i },
  { fills: 'requested', words: /request|application|proposal|заявк|запит/i },
  { fills: 'granted', words: /\bplan|granted|план|надан/i }
]

/** What a spreadsheet tells by one of its `names`, the first that says so. */
export function fillsBy(names: string[]): { fills: BudgetFills; name: string } | undefined {
  for (const name of names) {
    const found = forms.filter(({ words }) => words.test(name))
    // A name with words for two of them tells nothing.
    if (found.length === 1) return { fills: found[0]!.fills, name }
  }
  return undefined
}

/** The year in one of `names`, the first that has a single one, when it is among `years`. */
export function yearBy(names: string[], years: number[]): { year: number; name: string } | undefined {
  for (const name of names) {
    const found = new Set((name.match(/(?<!\d)20\d\d(?!\d)/g) ?? []).map(Number))
    const [year] = found
    if (found.size === 1 && years.includes(year!)) return { year: year!, name }
  }
  return undefined
}

/** A name in any case, by its letters and digits alone. */
function bareName(name: string): string {
  const words = name.normalize('NFC').toLowerCase().replace(/['’ʼ`]/g, '').match(/[\p{L}\p{M}\p{N}]+/gu)
  return (words ?? []).join(' ')
}

/** Those of `ours` that are called as `name` is, but for small marks. */
export function alikeOf<A extends { name: string }>(name: string, ours: A[]): A[] {
  const key = bareName(name)
  return key ? ours.filter((one) => bareName(one.name) === key) : []
}

/** What a person says of a line, or of the total, in words. */
export function lineSaidText(said: LineSaid, known: Known): string {
  const { of, programmes, direction, activity, note } = said
  const own = {
    programmes: of === 'programmes' ? programmes : [],
    direction: of === 'direction' ? direction : null,
    inherited: false
  }
  const pays = allPaysText({ pays: own, activity }, known)
  return [
    ...(pays === undefined ? [] : [msg('budget-gone-pays', pays)]),
    ...(note.trim() ? [msg('budget-gone-note', note.trim())] : [])
  ].join(' ')
}

/** What a person says of a fund, in words. */
export function fundSaidText({ name, currency, first, last, byYear }: FundSaid): string {
  const days = first && last ? [daysText(first, last)] : []
  return listText([
    msg('budget-fund-of', name, currency),
    ...days,
    msg(byYear ? 'budget-is-by-year' : 'budget-is-whole')
  ])
}

/** All that a line pays for, in one text, or `undefined` for nothing. */
export function allPaysText(
  { pays, activity }: Pick<BudgetLineView, 'pays' | 'activity'>,
  known: Known
): string | undefined {
  const all = [...paysTexts(pays, known), ...(activity === null ? [] : [activityText(activity, known)])]
  return all.length ? listText(all) : undefined
}
