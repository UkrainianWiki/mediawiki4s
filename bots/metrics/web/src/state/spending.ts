import { computed, reactive, ref, shallowRef, type Ref } from 'vue'

import {
  getHeadings,
  postMove,
  putExpenses,
  putLinePairs,
  putRates,
  removeMove,
  tryMove
} from '../api/client'
import type {
  BudgetAnswer,
  ExpenseColumn,
  ExpenseColumns,
  ExpenseHeadingsAnswer,
  ExpenseHeadingsRequest,
  ExpenseTableAsked,
  MoveTriedView,
  MoveView,
  RateNeededView,
  RateView
} from '../api/types'
import type { Asked, Bot } from './bot'
import type { BudgetNotSaved, Change } from './useBudget'

/*
 * What a person says of the money that was spent: the tables of payments, the lines that these name
 * otherwise, the rates and what was moved. It is part of the state of the budget.
 */

/** What a person types of a move from a line. */
export interface MoveSaid {
  to: string | null
  amount: string
  date: string
  reason: string
}

/** The rates of one currency in the local one as they are typed, by their periods. */
export type RateSaid = Record<string, string>

/** The form for a table: a new one, or that of the name `of`. */
export interface TableForm {
  of?: string
  asked: ExpenseTableAsked
  /** Whether a person who meant to add it is told that it is there already. */
  isKnown?: boolean
  /** What it was when the form was opened. */
  basis?: ExpenseTableAsked
  /** The sheets of the workbook, once it was told that it has several. */
  sheets: string[]
  /** What the bot saw in the file the last time. */
  seen?: ExpenseHeadingsAnswer
  isLooking: boolean
  /** Why it did not look: in English, or that it did not answer. */
  notSeen?: { why: string } | 'no-answer'
  isSaving: boolean
  problem?: BudgetNotSaved
}

/** What became of the last change of the tables. */
export interface TablesNews {
  of: 'saved' | 'removed'
  name: string
}

export interface Spending {
  /** The open form for a table. It is of all years, as the tables are. */
  table: Ref<TableForm | undefined>
  news: Readonly<Ref<TablesNews | undefined>>
  /** What a person typed of moves and did not save, by the `lineId` of the line that they are from. */
  moves: Map<string, Change<MoveSaid>>
  /** The lines chosen for what the tables write, and not saved, by `wayId`. */
  ways: Map<string, Change<string | null>>
  /** Rates that are typed and not saved, by `ratesId`. */
  rates: Map<string, Change<RateSaid>>
  /** Opens the form, for the table of the name `of` or for a new one. */
  openTable(of?: string, isKnown?: boolean): Promise<void>
  /**
   * Has the bot look at the columns of what the form names, and proposes what they are. A table that
   * is chosen already is opened in place of a new one, with all that was said of it.
   */
  look(asked: ExpenseHeadingsRequest): Promise<void>
  saveTable(): Promise<BudgetNotSaved | undefined>
  removeTable(name: string): Promise<BudgetNotSaved | undefined>
  /** Has the table `name` stand in the place of `other`, or not any more. */
  replace(name: string, other: string, isIn: boolean): Promise<BudgetNotSaved | undefined>
  /** Says which lines are meant, `null` for taking back what was said. */
  pair(fund: string, pairs: LinePair[]): Promise<BudgetNotSaved | undefined>
  setRates(of: RatePair, said: RateSaid, basis: RateSaid): Promise<BudgetNotSaved | undefined>
  addMove(fund: string, from: string, said: MoveSaid): Promise<BudgetNotSaved | undefined>
  tryMove(fund: string, from: string, said: MoveSaid): Promise<Asked<MoveTriedView>>
  takeBack(fund: string, move: MoveView): Promise<BudgetNotSaved | undefined>
  /** Whether something is typed that would be lost. */
  isTyped: Readonly<Ref<boolean>>
}

export type LinePair = { written: string; key: string | null }
export type RatePair = Pick<RateNeededView, 'currency' | 'local'>

/** `save` of the budget, see there. */
type Save = (
  ask: (now: BudgetAnswer) => Promise<BudgetAnswer>,
  isOther: (now: BudgetAnswer) => boolean,
  isDone: (found: BudgetAnswer) => boolean,
  isThere: (found: BudgetAnswer) => boolean
) => Promise<BudgetNotSaved | undefined>

export function wayId(year: number, fund: string, written: string): string {
  return JSON.stringify([year, fund, 'way', written])
}

export function ratesId(year: number, { currency, local }: RatePair): string {
  return JSON.stringify([year, 'rates', currency, local])
}

/** How many of the ways of writing a line are shown first. */
export const shownWays = 10

/** Whether the ways of writing lines are open, in the tree. */
export function waysId(year: number): string {
  return `ways ${year}`
}

/** Whether all of them are shown. */
export function allWaysId(year: number): string {
  return `all ways ${year}`
}

/** Whether those are open of which a person said which line they are. */
export function pairedWaysId(year: number): string {
  return `paired ways ${year}`
}

/** Whether the columns made of payments are shown for a year that has a report, in the tree. */
export function paymentsId(year: number, fund: string): string {
  return `payments ${JSON.stringify([year, fund])}`
}

export const noMove: MoveSaid = { to: null, amount: '', date: '', reason: '' }

export const noColumns: ExpenseColumns = {
  head: null,
  separator: null,
  date: '',
  amount: '',
  line: null,
  currency: null,
  inFund: null,
  fund: null,
  year: null,
  payments: null,
  received: null,
  dates: null,
  trueDates: null,
  decimal: null,
  payee: null,
  purpose: null,
  taxNumber: null,
  document: null,
  ownAccount: null,
  otherAccount: null
}

export function newSpending(
  bot: Bot,
  view: Readonly<Ref<BudgetAnswer | undefined>>,
  save: Save
): Spending {
  const table = ref<TableForm>()
  const news = shallowRef<TablesNews>()
  const moves = reactive(new Map<string, Change<MoveSaid>>())
  const ways = reactive(new Map<string, Change<string | null>>())
  const rates = reactive(new Map<string, Change<RateSaid>>())
  /** Which of the looks is the last, since a person may choose another file meanwhile. */
  let latest = 0

  function chosen(now: BudgetAnswer | undefined): ExpenseTableAsked[] {
    return (now?.tables.chosen ?? []).map(({ asked }) => asked)
  }

  function named(now: BudgetAnswer | undefined, name: string): ExpenseTableAsked | undefined {
    return now?.tables.chosen.find((one) => one.name === name)?.asked
  }

  async function openTable(of?: string, isKnown = false): Promise<void> {
    latest += 1
    news.value = undefined
    const basis = of === undefined ? undefined : named(view.value, of)
    const asked = basis ?? newTable(view.value)
    table.value = { of, isKnown, asked, basis, sheets: [], isLooking: false, isSaving: false }
    if (basis) await look(headingsOf(basis))
  }

  async function look(asked: ExpenseHeadingsRequest): Promise<void> {
    const form = table.value
    if (!form || form.isSaving) return
    if (form.of === undefined && named(view.value, nameOf(asked))) {
      await openTable(nameOf(asked), true)
      return
    }
    const mine = ++latest
    const isSame = form.asked.file === asked.file && form.asked.sheet === asked.sheet
    const own = isSame ? form.asked : { ...form.asked, columns: noColumns }
    table.value = {
      ...form,
      asked: { ...own, file: asked.file, sheet: asked.sheet },
      sheets: form.asked.file === asked.file ? form.sheets : [],
      seen: undefined,
      isLooking: true,
      notSeen: undefined,
      problem: undefined
    }
    const { answer, why } = await bot.ask(() => getHeadings(asked))
    const now = table.value
    if (mine !== latest || !now) return
    const { problem, values = [] } = answer?.problem ?? {}
    if (problem === 'no-sheet' && asked.sheet !== null) {
      // The workbook has other sheets now: the bot tells which.
      await look({ ...asked, sheet: null })
    } else if (answer) {
      const isKnown = answer.problem === null
      const proposed = isKnown ? withProposals(now.asked, answer) : now.asked
      const sheets = problem === 'which-sheet' ? values : now.sheets
      table.value = { ...now, asked: proposed, sheets, seen: answer, isLooking: false }
    } else {
      const notSeen = why === undefined ? 'no-answer' : { why }
      table.value = { ...now, isLooking: false, notSeen }
    }
  }

  /** Puts `tables` in place of those that are chosen, unless `isOther` than the person saw. */
  function saveTables(
    tables: (now: ExpenseTableAsked[]) => ExpenseTableAsked[],
    isOther: (now: BudgetAnswer) => boolean
  ): Promise<BudgetNotSaved | undefined> {
    return save(
      (now) =>
        putExpenses({ version: now.tables.version, year: now.year, tables: tables(chosen(now)) }),
      isOther,
      (found) => isEqual(tables(chosen(found)), chosen(found)),
      () => true
    )
  }

  async function saveTable(): Promise<BudgetNotSaved | undefined> {
    const form = table.value
    if (!form || form.isSaving) return undefined
    const { of, asked, basis } = form
    table.value = { ...form, isSaving: true, problem: undefined }
    const problem = await saveTables(
      (now) => {
        const [before, name] = [of ?? nameOf(asked), nameOf(asked)]
        const at = now.findIndex((one) => nameOf(one) === before)
        // One that is there already is not added again.
        if (at < 0) return [...now, asked]
        return now.map((one, place) => {
          if (place === at) return asked
          const replaces = one.replaces.map((other) => (other === before ? name : other))
          return { ...one, replaces }
        })
      },
      (now) => {
        const has = named(now, of ?? nameOf(asked))
        // One that was added elsewhere meanwhile is not lost under a new one.
        if (of === undefined) return has !== undefined && !isEqual(has, asked)
        return basis !== undefined && !isEqual(has, basis)
      }
    )
    if (problem === undefined) {
      table.value = undefined
      news.value = { of: 'saved', name: nameOf(asked) }
    } else {
      // Another save goes on from what is there now.
      const name = of ?? nameOf(asked)
      const now = named(view.value, name)
      const isKnown = of === undefined && now !== undefined
      const own = isKnown
        ? { of: name, isKnown, asked: { ...asked, replaces: now.replaces } }
        : {}
      table.value = { ...form, ...own, basis: now, isSaving: false, problem }
    }
    return problem
  }

  async function removeTable(name: string): Promise<BudgetNotSaved | undefined> {
    news.value = undefined
    const problem = await saveTables(
      (now) =>
        now
          .filter((one) => nameOf(one) !== name)
          .map((one) => ({ ...one, replaces: one.replaces.filter((other) => other !== name) })),
      () => false
    )
    if (problem === undefined) news.value = { of: 'removed', name }
    return problem
  }

  async function replace(
    name: string,
    other: string,
    isIn: boolean
  ): Promise<BudgetNotSaved | undefined> {
    news.value = undefined
    const problem = await saveTables(
      (now) =>
        now.map((one) => {
          if (nameOf(one) !== name) return one
          const others = one.replaces.filter((of) => of !== other)
          return { ...one, replaces: isIn ? [...others, other] : others }
        }),
      (now) => !named(now, name) || (isIn && !named(now, other))
    )
    if (problem === undefined) news.value = { of: 'saved', name }
    return problem
  }

  function pair(fund: string, pairs: LinePair[]): Promise<BudgetNotSaved | undefined> {
    const keyOf = (now: BudgetAnswer, written: string): string | null =>
      now.pairs.find((one) => one.fund === fund && one.written === written)?.key ?? null
    const isWay = (now: BudgetAnswer, written: string): boolean =>
      now.ways.some((one) => one.fund === fund && one.written === written)
    return save(
      ({ version, year }) => putLinePairs({ version, year, fund, pairs }),
      (now) =>
        pairs.some(({ written, key }) => {
          return key === null ? keyOf(now, written) === null : !isWay(now, written)
        }),
      (found) => pairs.every(({ written, key }) => keyOf(found, written) === key),
      () => true
    )
  }

  function setRates(
    of: RatePair,
    said: RateSaid,
    basis: RateSaid
  ): Promise<BudgetNotSaved | undefined> {
    const typed = Object.entries(said)
      .map(([period, rate]) => ({ ...of, period, rate: rate.trim() }))
      .filter(({ rate }) => rate)
    const isOwn = (rate: RateView, year: number): boolean =>
      isOf(rate, of) && rate.period.startsWith(String(year))
    return save(
      ({ version, year, rates }) =>
        putRates({
          version,
          year,
          rates: [...rates.filter((rate) => !isOwn(rate, year)), ...typed]
        }),
      (now) => !isSameRates(rateSaid(now, of), basis),
      (found) =>
        isSameRates(
          rateSaid(found, of),
          Object.fromEntries(typed.map(({ period, rate }) => [period, rate]))
        ),
      () => true
    )
  }

  /** How many moves there are as `one`, whatever their places in the file. */
  function count(of: BudgetAnswer, fund: string, one: Omit<MoveView, 'at' | 'outsideFund'>): number {
    const line = linesOf(of, fund).find(({ key }) => key === one.from)
    const same = ({ date, to, reason }: MoveView): boolean =>
      date === one.date && to === one.to && reason === one.reason
    return line?.moves.filter((move) => move.from === one.from && same(move)).length ?? 0
  }

  function addMove(
    fund: string,
    from: string,
    said: MoveSaid
  ): Promise<BudgetNotSaved | undefined> {
    const move = moveOf(from, said)
    let before = 0
    return save(
      (now) => {
        before = count(now, fund, move)
        return postMove({ version: now.version, year: now.year, fund, ...move })
      },
      () => false,
      (found) => count(found, fund, move) > before,
      (found) => {
        const keys = linesOf(found, fund).map(({ key }) => key)
        return keys.includes(move.from) && keys.includes(move.to)
      }
    )
  }

  function takeBack(fund: string, move: MoveView): Promise<BudgetNotSaved | undefined> {
    const { outsideFund: _, ...of } = move
    let before = 0
    return save(
      (now) => {
        before = count(now, fund, move)
        return removeMove({ version: now.version, year: now.year, fund, ...of })
      },
      () => false,
      (found) => count(found, fund, move) < before,
      (found) => count(found, fund, move) > 0
    )
  }

  async function tried(
    fund: string,
    from: string,
    said: MoveSaid
  ): Promise<Asked<MoveTriedView>> {
    const now = view.value
    if (!now) return {}
    const { version, year } = now
    return bot.ask(() => tryMove({ version, year, fund, ...moveOf(from, said) }))
  }

  const isTyped = computed(() => {
    const { of, asked, basis, seen, isLooking } = table.value ?? {}
    const isTable = of === undefined ? Boolean(seen ?? isLooking) : !isEqual(asked, basis)
    const isOther = ({ said, basis }: Change<unknown>): boolean => !isEqual(said, basis)
    return (
      isTable ||
      [...moves.values()].some(isOther) ||
      [...ways.values()].some(isOther) ||
      [...rates.values()].some(isOther)
    )
  })

  return {
    table,
    news,
    moves,
    ways,
    rates,
    openTable,
    look,
    saveTable,
    removeTable,
    replace,
    pair,
    setRates,
    addMove,
    tryMove: tried,
    takeBack,
    isTyped
  }
}

/** By which the bot tells tables apart. */
export function nameOf({ file, sheet }: Pick<ExpenseTableAsked, 'file' | 'sheet'>): string {
  return sheet === null ? file : `${file} / ${sheet}`
}

/** The rates of the shown year that the project has for one currency in another. */
export function rateSaid({ rates, year }: BudgetAnswer, of: RatePair): RateSaid {
  const own = rates.filter((rate) => isOf(rate, of) && rate.period.startsWith(String(year)))
  return Object.fromEntries(own.map(({ period, rate }) => [period, rate]))
}

/** Whether both have the same rate for each period, in whatever order. */
function isSameRates(one: RateSaid, other: RateSaid): boolean {
  const inOrder = (said: RateSaid) => Object.entries(said).toSorted(([a], [b]) => a.localeCompare(b))
  return isEqual(inOrder(one), inOrder(other))
}

function isOf(rate: RatePair, { currency, local }: RatePair): boolean {
  return rate.currency === currency && rate.local === local
}

export function headingsOf({ file, sheet, columns }: ExpenseTableAsked): ExpenseHeadingsRequest {
  return { file, sheet, head: columns.head, separator: columns.separator }
}

/**
 * The columns with that of the heading `name` for `of`. What was answered for another column is not
 * said of this one, so it is asked anew.
 */
export function withColumn(
  columns: ExpenseColumns,
  of: ExpenseColumn,
  name: string | null
): ExpenseColumns {
  const now = of === 'date' || of === 'amount' ? (name ?? '') : name
  if (columns[of] === now) return columns
  const changed = { ...columns, [of]: now }
  if (of === 'date') return { ...changed, dates: null, trueDates: null }
  if (of !== 'amount' && of !== 'received' && of !== 'inFund') return changed
  const payments = columns.payments === 'own-column' ? columns.payments : null
  return { ...changed, decimal: null, payments }
}

/** A table of which nothing is known but what the project tells by itself. */
function newTable(view: BudgetAnswer | undefined): ExpenseTableAsked {
  const [fund, ...others] = view?.funds ?? []
  const currencies = new Set(view?.tables.chosen.map(({ asked }) => asked.currency))
  const [currency = null] = currencies
  return {
    file: '',
    sheet: null,
    // One fund alone needs no choice.
    fund: others.length ? null : (fund?.id ?? null),
    currency: currencies.size === 1 ? currency : null,
    replaces: [],
    columns: noColumns
  }
}

/**
 * The table with its columns as they are proposed, but for those that a person chose before and that
 * are still there.
 */
function withProposals(
  asked: ExpenseTableAsked,
  { head, separator, columns }: ExpenseHeadingsAnswer
): ExpenseTableAsked {
  const names = columns.map(({ name }) => name)
  const isNew = !asked.columns.date && !asked.columns.amount
  const proposed = (of: string): string | null =>
    columns.find(({ proposal }) => proposal === of)?.name ?? null
  const kept = (name: string | null): string | null =>
    name !== null && names.includes(name) ? name : null
  const pick = (of: 'date' | 'amount'): string => (isNew ? proposed(of) : kept(asked.columns[of])) ?? ''
  const other = (of: Exclude<keyof ExpenseColumns, 'head' | 'separator'>): string | null =>
    isNew ? proposed(of) : kept(asked.columns[of])
  const received = other('received')
  const payments = isNew ? null : asked.columns.payments
  const fund = other('fund')
  return {
    ...asked,
    // What a column tells, a person need not.
    fund: isNew && fund !== null ? null : asked.fund,
    currency: isNew && proposed('currency') !== null ? null : asked.currency,
    columns: {
      ...asked.columns,
      head,
      separator,
      date: pick('date'),
      amount: pick('amount'),
      line: other('line'),
      currency: other('currency'),
      inFund: other('inFund'),
      fund,
      year: other('year'),
      payments: received === null ? (payments === 'own-column' ? null : payments) : 'own-column',
      received,
      payee: other('payee'),
      purpose: other('purpose'),
      taxNumber: other('taxNumber'),
      document: other('document'),
      ownAccount: other('ownAccount'),
      otherAccount: other('otherAccount')
    }
  }
}

function moveOf(from: string, { to, amount, date, reason }: MoveSaid) {
  return { date, from, to: to ?? '', amount: amount.trim(), reason: reason.trim() }
}

function linesOf({ shown }: BudgetAnswer, fund: string): BudgetAnswer['shown'][number]['lines'] {
  type Lines = BudgetAnswer['shown'][number]['lines']
  const all = (lines: Lines): Lines => lines.flatMap((line) => [line, ...all(line.under)])
  return all(shown.find((one) => one.fund === fund)?.lines ?? [])
}

function isEqual(one: unknown, other: unknown): boolean {
  return JSON.stringify(one) === JSON.stringify(other)
}
