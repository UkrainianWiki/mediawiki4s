import { reactive, readonly, ref, shallowRef, watch, type InjectionKey, type Ref } from 'vue'

import {
  getBudget,
  getOfferedSheets,
  keepBudget,
  putBudgetExplained,
  putBudgetLine,
  putFunds,
  readBudget
} from '../api/client'
import type {
  BudgetAnswer,
  BudgetFindingView,
  BudgetFundView,
  BudgetKeepRequest,
  BudgetLineView,
  BudgetOfferedAnswer,
  BudgetPreviewAnswer,
  BudgetReadRequest,
  FundInYearView,
  RunView
} from '../api/types'
import { inTurn, provided, type Asked, type Bot } from './bot'
import type { NotDone, NotSaved, Saving } from './usePublished'
import { isGoing } from './useRun'

const busy = 409
const otherVersion = 412

/** The key of a fund's total, which no line has. */
export const totalKey = 'total'

/** Why a change of the budget was not saved; `counting` when a count runs, during which nothing is. */
export type BudgetNotSaved = NotSaved | 'counting'

/** The search for the spreadsheets that the pages of a year link to. */
export interface Offer {
  year: number
  isOn: boolean
  answer?: BudgetOfferedAnswer
  failed?: NotDone
}

/** The last reading of a workbook. */
export interface BudgetReading {
  asked: BudgetReadRequest
  isOn: boolean
  /** What it came to, which waits for `keep` or `drop`. */
  answer?: BudgetPreviewAnswer
  /** Why there is no answer. */
  failed?: NotDone
  isKeeping?: boolean
  /** Why it was not kept. With `changed` and `unknown` it is not there to be kept any more. */
  notKept?: BudgetNotSaved
  /** What became of it in the end. */
  end?: 'kept' | 'dropped'
}

/** What a person says of a line: `of` is nothing, some programmes or a direction, by its id. */
export interface LineSaid {
  of: 'nothing' | 'programmes' | 'direction'
  programmes: string[]
  direction: string | null
  activity: string | null
  note: string
}

/** Something that a person is changing, by a key of its own; `said` is not there once it is closed. */
export interface Change<Said> extends Saving<BudgetNotSaved> {
  said: Said
  isSaving: boolean
}

export type FundSaid = NonNullable<BudgetKeepRequest['fund']>

export interface Budget {
  /** The budget in the year; none before it is read. */
  view: Readonly<Ref<BudgetAnswer | undefined>>
  /** Why it could not be read. */
  refused: Readonly<Ref<string | undefined>>
  offer: Readonly<Ref<Offer | undefined>>
  reading: Readonly<Ref<BudgetReading | undefined>>
  /** What a person says of lines and did not save, by `lineId`. */
  lines: Map<string, Change<LineSaid>>
  /** The reasons that a person typed and did not save, by the year and the finding. */
  reasons: Map<string, Change<string>>
  /** The funds that a person is changing, by their ids. */
  funds: Map<string, Change<FundSaid>>
  /** The fund whose line was asked for by a link in the results: two may have one key. */
  wantedFund: Ref<string | undefined>
  again(): Promise<void>
  /** Looks for the spreadsheets, which takes some seconds. */
  look(): Promise<void>
  read(asked: BudgetReadRequest): Promise<void>
  /** Keeps what was read, in the new `fund` when it is of one. */
  keep(fund: FundSaid | null): Promise<void>
  drop(): void
  setLine(fund: string, key: string, said: LineSaid): Promise<BudgetNotSaved | undefined>
  setFund(id: string, said: FundSaid): Promise<BudgetNotSaved | undefined>
  /** An empty `reason` takes the explanation back. */
  explain(finding: BudgetFindingView, reason: string): Promise<BudgetNotSaved | undefined>
}

export const budgetKey: InjectionKey<Budget> = Symbol('budget')

/** The budget, one state for as long as the page is open. It is held in memory alone. */
export function useBudget(): Budget {
  return provided(budgetKey)
}

/** What the budget depends on beside the bot. */
export interface Around {
  year: Readonly<Ref<number | undefined>>
  /** Whether something that shows the budget, or links to it, is open: else nothing is asked for. */
  isOpen: Readonly<Ref<boolean>>
  run: Readonly<Ref<RunView | undefined>>
  refresh(): Promise<void>
}

export function lineId(year: number, fund: string, key: string): string {
  return JSON.stringify([year, fund, key])
}

export function newBudget(bot: Bot, { year, isOpen, run, refresh }: Around): Budget {
  const view = shallowRef<BudgetAnswer>()
  const refused = ref<string>()
  const offer = shallowRef<Offer>()
  const reading = shallowRef<BudgetReading>()
  const lines = reactive(new Map<string, Change<LineSaid>>())
  const reasons = reactive(new Map<string, Change<string>>())
  const funds = reactive(new Map<string, Change<FundSaid>>())
  const wantedFund = ref<string>()
  // A search and a reading are not in turn with the others: these go on while they do.
  const next = inTurn()

  function show(answer: BudgetAnswer): void {
    if (year.value !== answer.year) return
    view.value = answer
    refused.value = undefined
  }

  async function load(of: number): Promise<BudgetAnswer | undefined> {
    const { answer, why } = await bot.ask(() => getBudget(of))
    if (answer) show(answer)
    else if (year.value === of && why !== undefined) refused.value = why
    return answer
  }

  async function again(): Promise<void> {
    await next(async () => {
      if (year.value !== undefined && isOpen.value) await load(year.value)
    })
  }

  /** Why the bot refused with 409: a count that runs, or something else that it tells. */
  async function whyBusy(asked: Asked<unknown>): Promise<'counting' | NotDone> {
    await refresh()
    return isGoing(run.value) ? 'counting' : notDone(asked)
  }

  async function look(): Promise<void> {
    const of = year.value
    if (of === undefined || offer.value?.isOn) return
    offer.value = { year: of, isOn: true }
    const asked = await bot.ask(() => getOfferedSheets(of))
    const came = asked.answer ? { answer: asked.answer } : { failed: notDone(asked) }
    offer.value = { year: of, isOn: false, ...came }
  }

  async function read(asked: BudgetReadRequest): Promise<void> {
    if (reading.value?.isOn || reading.value?.isKeeping) return
    reading.value = { asked, isOn: true }
    const came = await bot.ask(() => readBudget(asked))
    // What it changes is told beside what there is now.
    if (came.answer) await next(() => load(asked.year))
    const end = came.answer ? { answer: came.answer } : { failed: notDone(came) }
    reading.value = { asked, isOn: false, ...end }
  }

  async function keep(fund: FundSaid | null): Promise<void> {
    const now = reading.value
    const id = now?.answer?.read
    if (!now || now.isKeeping || typeof id !== 'string') return
    const { asked, answer: preview } = now
    const waits = { asked, isOn: false, answer: preview }
    reading.value = { ...waits, isKeeping: true }
    await next(async () => {
      const before = view.value?.version
      const came = await bot.ask(() => keepBudget(fund ? { read: id, fund } : { read: id }))
      if (came.answer) {
        show(came.answer)
        reading.value = { asked, isOn: false, end: 'kept' }
      } else if (came.status === undefined) {
        const found = await load(asked.year)
        const isSame = found !== undefined && found.version === before
        reading.value = isSame
          ? { ...waits, notKept: 'no-answer' }
          : { asked, isOn: false, notKept: 'unknown' }
      } else if (came.status === otherVersion) {
        await load(asked.year)
        reading.value = { asked, isOn: false, notKept: 'changed' }
      } else if (came.status === busy) {
        const why = await whyBusy(came)
        reading.value = { ...waits, notKept: why === 'counting' ? why : 'gone' }
      } else reading.value = { ...waits, notKept: notDone(came) }
    })
  }

  function drop(): void {
    const now = reading.value
    if (now && !now.isKeeping) reading.value = { asked: now.asked, isOn: false, end: 'dropped' }
  }

  /**
   * Saves by `ask`, against what is shown. `isDone` tells whether a view has it, and `isThere`
   * whether it still has what is changed.
   */
  function save(
    ask: (now: BudgetAnswer) => Promise<BudgetAnswer>,
    isDone: (found: BudgetAnswer) => boolean,
    isThere: (found: BudgetAnswer) => boolean
  ): Promise<BudgetNotSaved | undefined> {
    const of = year.value
    return next(async () => {
      const now = view.value
      if (of === undefined || now?.year !== of) return 'other-year'
      const asked = await bot.ask(() => ask(now))
      if (asked.answer) {
        show(asked.answer)
        return undefined
      }
      if (asked.status === undefined) {
        // It may have been saved all the same.
        const found = await load(of)
        if (!found) return 'unknown'
        return isDone(found) ? undefined : 'no-answer'
      }
      if (asked.status === otherVersion) {
        await load(of)
        return 'changed'
      }
      if (asked.status !== busy) return notDone(asked)
      const why = await whyBusy(asked)
      if (why === 'counting') return why
      const found = await load(of)
      return found && !isThere(found) ? 'gone' : why
    })
  }

  function setLine(
    fund: string,
    key: string,
    said: LineSaid
  ): Promise<BudgetNotSaved | undefined> {
    const note = said.note.trim() || null
    const { activity } = said
    const of =
      said.of === 'direction' && said.direction !== null
        ? { direction: said.direction }
        : { programmes: said.of === 'programmes' ? said.programmes : [] }
    return save(
      ({ version, year }) => putBudgetLine(fund, key, { version, year, ...of, activity, note }),
      (found) => {
        const has = ofLine(found, fund, key)
        return has !== undefined && isSaid(has, of, activity, note)
      },
      (found) => ofLine(found, fund, key) !== undefined
    )
  }

  function setFund(id: string, said: FundSaid): Promise<BudgetNotSaved | undefined> {
    const changed = (now: BudgetAnswer): BudgetFundView[] =>
      now.funds.map((one) => (one.id === id ? { id, ...said } : one))
    return save(
      (now) => putFunds({ version: now.version, year: now.year, funds: changed(now) }),
      (found) => JSON.stringify(changed(found)) === JSON.stringify(found.funds),
      (found) => found.funds.some((one) => one.id === id)
    )
  }

  function explain(
    { key, sum, other }: BudgetFindingView,
    reason: string
  ): Promise<BudgetNotSaved | undefined> {
    const isIt = (one: BudgetFindingView): boolean =>
      one.key === key && one.sum === sum && one.other === other
    return save(
      ({ explainedVersion, year }) =>
        putBudgetExplained({
          version: explainedVersion,
          year,
          findings: [{ key, sum, other }],
          reason
        }),
      ({ shown }) => {
        const said = shown.flatMap(({ explained }) => explained).find((one) => isIt(one.finding))
        return (said?.reason ?? '') === reason
      },
      ({ shown }) =>
        shown.some(
          ({ findings, explained }) =>
            findings.some(isIt) || explained.some(({ finding }) => isIt(finding))
        )
    )
  }

  watch(
    [year, isOpen],
    ([now], [before]) => {
      if (now !== before) {
        view.value = undefined
        refused.value = undefined
      }
      void again()
    },
    { immediate: true, flush: 'sync' }
  )
  watch(bot.gone, (isGone) => {
    if (!isGone && !view.value) void again()
  })

  return {
    view,
    refused: readonly(refused),
    offer,
    reading,
    lines,
    reasons,
    funds,
    wantedFund,
    again,
    look,
    read,
    keep,
    drop,
    setLine,
    setFund,
    explain
  }
}

function notDone({ why }: Asked<unknown>): NotDone {
  return why === undefined ? 'no-answer' : { why }
}

/** All lines of a fund, each after the one above it. */
export function allLines(lines: BudgetLineView[]): BudgetLineView[] {
  return lines.flatMap((line) => [line, ...allLines(line.under)])
}

/** What is said of a line, or of the total. */
type Said = Pick<BudgetLineView, 'pays' | 'activity' | 'note'>

function ofLine({ shown }: BudgetAnswer, fund: string, key: string): Said | undefined {
  const within: FundInYearView | undefined = shown.find((one) => one.fund === fund)
  if (!within) return undefined
  if (key === totalKey) return { pays: null, activity: null, note: within.total.note }
  return allLines(within.lines).find((line) => line.key === key)
}

function isSaid(
  has: Said,
  of: { programmes: string[] } | { direction: string },
  activity: string | null,
  note: string | null
): boolean {
  const own = has.pays?.inherited ? null : has.pays
  const isOf =
    'direction' in of
      ? own?.direction === of.direction
      : (own?.direction ?? null) === null &&
        JSON.stringify(own?.programmes ?? []) === JSON.stringify(of.programmes)
  return isOf && has.activity === activity && has.note === note
}
