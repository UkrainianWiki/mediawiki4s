import {
  computed,
  reactive,
  readonly,
  ref,
  shallowReactive,
  shallowRef,
  watch,
  type InjectionKey,
  type Ref
} from 'vue'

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
  BudgetFills,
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
import { askBeforeLeaving } from './askBeforeLeaving'
import { inTurn, provided, type Asked, type Bot } from './bot'
import { newPayments, type Payments } from './payments'
import { newSpending, type Spending } from './spending'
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

/** A workbook that is being read, or could not be. What was read before it is there until then. */
export interface BudgetAsking {
  asked: BudgetReadRequest
  /** The year that was shown when a person asked for it. */
  from: number
  isOn: boolean
  /** Why there is no answer. */
  failed?: NotDone
}

/** What was read of a workbook the last time. */
export interface BudgetReading {
  asked: BudgetReadRequest
  /** What it came to, which waits for `keep` or `drop`. */
  answer?: BudgetPreviewAnswer
  /**
   * The new fund as a person gives it, first as the workbook tells it. Of what was not kept, and is
   * to be read again, only when the person changed it.
   */
  fund?: FundSaid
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

/** Something that a person is changing, by a key of its own. It is not there once it is closed. */
export interface Change<Said> extends Saving<BudgetNotSaved> {
  said: Said
  /** What the budget had when the person began, or when they last looked at what it has. */
  basis: Said
  /** What it is called, by which it is told when it is gone. */
  title: string
  isSaving: boolean
}

/** What a person chose in the form for reading, and did not read yet. */
export interface ReadDraft {
  /** Whether a person opened the form. */
  isAsked: boolean
  way: 'offered' | 'address' | 'file'
  offered?: string
  address: string
  file: string | null
  /** Empty when the bot is to find it. */
  sheet: string | number | null
  /** These three are what a person chose; what is proposed holds until then. */
  fills?: BudgetFills
  year?: number
  fund?: string
}

/** A line by its fund and its key, which another fund may have too. */
export interface WantedLine {
  fund: string
  key: string
}

export type FundSaid = NonNullable<BudgetKeepRequest['fund']>

export interface Budget {
  /** The budget in the year; none before it is read. */
  view: Readonly<Ref<BudgetAnswer | undefined>>
  /** Why it could not be read. */
  refused: Readonly<Ref<string | undefined>>
  /** The searches for spreadsheets by their years. */
  offers: ReadonlyMap<number, Offer>
  /** Whether one goes on, for any year, during which the bot reads no spreadsheet. */
  isLooking: Readonly<Ref<boolean>>
  asking: Readonly<Ref<BudgetAsking | undefined>>
  reading: Readonly<Ref<BudgetReading | undefined>>
  /** Whether a reading waits whose loss a person has to agree to. */
  isWaiting: Readonly<Ref<boolean>>
  /** Whether what came of a reading was not seen yet. */
  isNews: Ref<boolean>
  /** What a person says of lines and did not save, by `lineId`. */
  lines: Map<string, Change<LineSaid>>
  /** The reasons that a person typed and did not save, by the year and the finding. */
  reasons: Map<string, Change<string>>
  /** The funds that a person is changing, by their ids. */
  funds: Map<string, Change<FundSaid>>
  /** What a person says of the money that was spent. */
  spending: Spending
  /** What a person says of single payments. */
  payments: Payments
  /** The line whose link in the results was followed, until it is shown. */
  wanted: Ref<WantedLine | undefined>
  /** The form for reading of a year, as a person left it. */
  draftOf(year: number): ReadDraft
  again(): Promise<void>
  /** Looks for the spreadsheets, which takes some seconds. */
  look(): Promise<void>
  /** Reads a workbook in place of the one that waits, which stays when the bot refuses. */
  read(asked: BudgetReadRequest): Promise<void>
  /** Puts down what a person says of the new fund of what was read. */
  sayFund(said: FundSaid): void
  /** Keeps what was read, in its new fund when it is of one. */
  keep(): Promise<void>
  drop(): void
  /** These three save nothing when the budget has something else than `basis`. */
  setLine(
    fund: string,
    key: string,
    said: LineSaid,
    basis: LineSaid
  ): Promise<BudgetNotSaved | undefined>
  setFund(id: string, said: FundSaid, basis: FundSaid): Promise<BudgetNotSaved | undefined>
  /** An empty `reason` takes the explanation back. */
  explain(
    finding: BudgetFindingView,
    reason: string,
    basis: string
  ): Promise<BudgetNotSaved | undefined>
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

/** Where a form is gone on with after a refusal: with a choice that is to be made first, or by saving. */
export const afterRefusal = '[data-changed] button, [type=submit]:not(:disabled)'

/** Stands for a reason while an explanation is taken back, which opens no form. */
export const takenBack = '\0'

/** What a reason for a finding is given for: its sums, and the reason that it has. */
export function findingBasis({ sum, other }: BudgetFindingView, reason: string | undefined): string {
  return JSON.stringify([sum, other, reason ?? null])
}

/** Whether a person typed another reason than the one that the `basis` has. */
export function isReasonTyped(said: string, basis: string): boolean {
  const [, , reason] = JSON.parse(basis) as [string, string | null, string | null]
  return said !== takenBack && said !== (reason ?? '')
}

/** A finding by its key, apart when it is explained and when it is not. */
export function reasonId(year: number, reason: string | undefined, key: string): string {
  return JSON.stringify([year, reason === undefined, key])
}

/** Whether the explained ones of a fund are open, in the tree. */
export function explainedId(year: number, fund: string): string {
  return `explained ${JSON.stringify([year, fund])}`
}

/** Whether the differences of a fund are open, in the tree, where they are many. */
export function findingsId(year: number, fund: string): string {
  return `findings ${JSON.stringify([year, fund])}`
}

/** Whether a finding is of a line over its budget, which is told and explained at the line. */
export function isOverBudget({ check }: BudgetFindingView): boolean {
  return check === 'over-budget'
}

/** Whether the details of a line are open, in the tree. */
export function detailsId(line: string): string {
  return `details ${line}`
}

export function newBudget(bot: Bot, { year, isOpen, run, refresh }: Around): Budget {
  const view = shallowRef<BudgetAnswer>()
  const refused = ref<string>()
  const offers = shallowReactive(new Map<number, Offer>())
  const asking = shallowRef<BudgetAsking>()
  const reading = shallowRef<BudgetReading>()
  const isNews = ref(false)
  const drafts = reactive(new Map<number, ReadDraft>())
  const lines = reactive(new Map<string, Change<LineSaid>>())
  const reasons = reactive(new Map<string, Change<string>>())
  const funds = reactive(new Map<string, Change<FundSaid>>())
  const wanted = shallowRef<WantedLine>()
  /** The bot opens the pages of one year at a time. */
  const isLooking = computed(() => [...offers.values()].some(({ isOn }) => isOn))
  // A search or a reading is not in turn with the others: these go on while it does. The bot does
  // one of the two at a time.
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
    if (of === undefined || isLooking.value || asking.value?.isOn) return
    offers.set(of, { year: of, isOn: true })
    const asked = await bot.ask(() => getOfferedSheets(of))
    const came = asked.answer ? { answer: asked.answer } : { failed: notDone(asked) }
    offers.set(of, { year: of, isOn: false, ...came })
  }

  const isWaiting = computed(() => {
    const answer = reading.value?.answer
    return typeof answer?.read === 'string' && hasChanges(answer)
  })

  function draftOf(of: number): ReadDraft {
    if (!drafts.has(of)) drafts.set(of, newDraft())
    return drafts.get(of)!
  }

  async function read(asked: BudgetReadRequest): Promise<void> {
    if (asking.value?.isOn || isLooking.value || reading.value?.isKeeping) return
    const from = year.value ?? asked.year
    asking.value = { asked, from, isOn: true }
    const { answer, ...came } = await bot.ask(() => readBudget(asked))
    if (!answer) {
      asking.value = { asked, from, isOn: false, failed: notDone(came) }
      isNews.value = true
      return
    }
    // What it changes is told beside what there is now.
    await next(() => load(asked.year))
    reading.value = { asked, answer, fund: fundOf(asked, answer) }
    asking.value = undefined
    isNews.value = true
  }

  /** The new fund of what was read: as a person gave it, when the same had to be read again. */
  function fundOf(asked: BudgetReadRequest, { newFund, fund }: BudgetPreviewAnswer) {
    if (!newFund || !fund) return undefined
    const before = reading.value
    const isAgain = before?.notKept !== undefined && !before.answer
    if (isAgain && before.fund && JSON.stringify(before.asked) === JSON.stringify(asked)) {
      return before.fund
    }
    return fundSaid(fund)
  }

  function sayFund(said: FundSaid): void {
    if (reading.value?.fund) reading.value = { ...reading.value, fund: said }
  }

  async function keep(): Promise<void> {
    const now = reading.value
    const id = now?.answer?.read
    if (!now || now.isKeeping || asking.value?.isOn || typeof id !== 'string') return
    const { asked, answer: preview, fund } = now
    const waits = { asked, answer: preview, fund }
    const isProposed = fund && preview?.fund && isSame(fund, fundSaid(preview.fund))
    const left = { asked, fund: isProposed ? undefined : fund }
    reading.value = { ...waits, isKeeping: true }
    await next(async () => {
      const before = view.value?.version
      const came = await bot.ask(() => keepBudget(fund ? { read: id, fund } : { read: id }))
      if (came.answer) {
        show(came.answer)
        reading.value = { asked, end: 'kept' }
        return
      }
      if (came.status === undefined) {
        const found = await load(asked.year)
        const isSame = found !== undefined && found.version === before
        reading.value = isSame
          ? { ...waits, notKept: 'no-answer' }
          : { ...left, notKept: 'unknown' }
      } else if (came.status === otherVersion) {
        await load(asked.year)
        reading.value = { ...left, notKept: 'changed' }
      } else if (came.status === busy) {
        const why = await whyBusy(came)
        reading.value = { ...waits, notKept: why === 'counting' ? why : 'gone' }
      } else reading.value = { ...waits, notKept: notDone(came) }
      isNews.value = true
    })
  }

  function drop(): void {
    const now = reading.value
    if (now && !now.isKeeping) reading.value = { asked: now.asked, end: 'dropped' }
  }

  /**
   * Saves by `ask`, against what is shown, unless that has something else than the person saw, which
   * `isOther` tells. `isDone` tells whether a view has it, and `isThere` whether it still has what is
   * changed.
   */
  function save(
    ask: (now: BudgetAnswer) => Promise<BudgetAnswer>,
    isOther: (now: BudgetAnswer) => boolean,
    isDone: (found: BudgetAnswer) => boolean,
    isThere: (found: BudgetAnswer) => boolean
  ): Promise<BudgetNotSaved | undefined> {
    const of = year.value
    return next(async () => {
      const now = view.value
      if (of === undefined || now?.year !== of) return 'other-year'
      if (isOther(now)) return 'changed'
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
    said: LineSaid,
    basis: LineSaid
  ): Promise<BudgetNotSaved | undefined> {
    const note = said.note.trim() || null
    const { activity } = said
    const of =
      said.of === 'direction' && said.direction !== null
        ? { direction: said.direction }
        : { programmes: said.of === 'programmes' ? said.programmes : [] }
    return save(
      ({ version, year }) => putBudgetLine(fund, key, { version, year, ...of, activity, note }),
      (now) => {
        const has = ofLine(now, fund, key)
        return has !== undefined && !isSame(lineSaid(has), basis)
      },
      (found) => {
        const has = ofLine(found, fund, key)
        return has !== undefined && isSaid(has, of, activity, note)
      },
      (found) => ofLine(found, fund, key) !== undefined
    )
  }

  function setFund(
    id: string,
    said: FundSaid,
    basis: FundSaid
  ): Promise<BudgetNotSaved | undefined> {
    const changed = (now: BudgetAnswer): BudgetFundView[] =>
      now.funds.map((one) => (one.id === id ? { id, ...said } : one))
    return save(
      (now) => putFunds({ version: now.version, year: now.year, funds: changed(now) }),
      ({ funds }) => funds.some((one) => one.id === id && !isSame(fundSaid(one), basis)),
      (found) => JSON.stringify(changed(found)) === JSON.stringify(found.funds),
      (found) => found.funds.some((one) => one.id === id)
    )
  }

  function explain(
    { key, sum, other }: BudgetFindingView,
    reason: string,
    basis: string
  ): Promise<BudgetNotSaved | undefined> {
    const isIt = (one: BudgetFindingView): boolean =>
      one.key === key && one.sum === sum && one.other === other
    const findingIn = ({ shown }: BudgetAnswer): string | undefined => {
      const open = shown.flatMap(({ findings }) => findings).find((one) => one.key === key)
      const closed = shown.flatMap(({ explained }) => explained).find((one) => one.finding.key === key)
      const found = closed?.finding ?? open
      return found && findingBasis(found, closed?.reason)
    }
    const reasonIn = ({ shown }: BudgetAnswer): string =>
      shown.flatMap(({ explained }) => explained).find((one) => isIt(one.finding))?.reason ?? ''
    return save(
      ({ explainedVersion, year }) =>
        putBudgetExplained({
          version: explainedVersion,
          year,
          findings: [{ key, sum, other }],
          reason
        }),
      (now) => (findingIn(now) ?? basis) !== basis,
      (found) => reasonIn(found) === reason,
      ({ shown }) =>
        shown.some(
          ({ findings, explained }) =>
            findings.some(isIt) || explained.some(({ finding }) => isIt(finding))
        )
    )
  }

  const spending = newSpending(bot, view, save)
  const payments = newPayments(bot, year, view, save)

  const isTyped = computed(
    () =>
      spending.isTyped.value ||
      payments.isTyped.value ||
      [...lines.values(), ...funds.values()].some(({ said, basis }) => !isSame(said, basis)) ||
      [...reasons.values()].some(({ said, basis }) => isReasonTyped(said, basis))
  )
  /** The new fund as it was typed, of what was read and could not be kept. */
  const hasFundLeft = computed(() => !reading.value?.answer && reading.value?.fund !== undefined)
  askBeforeLeaving(computed(() => isWaiting.value || isTyped.value || hasFundLeft.value))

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
    offers,
    isLooking,
    asking,
    reading,
    isWaiting,
    isNews,
    lines,
    reasons,
    funds,
    spending,
    payments,
    wanted,
    draftOf,
    again,
    look,
    read,
    sayFund,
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

/** The form for reading before anything is chosen in it. */
export function newDraft(): ReadDraft {
  return { isAsked: false, way: 'offered', address: '', file: null, sheet: '' }
}

/** Whether there is anything to keep in what was read. */
export function hasChanges({ added, changed, gone, sourcesOnly }: BudgetPreviewAnswer): boolean {
  return added.length + changed.length + gone.length + sourcesOnly > 0
}

/** Whether two are the same in all that a person can say. */
export function isSame<Said>(one: Said, other: Said): boolean {
  return JSON.stringify(one) === JSON.stringify(other)
}

/** The parts of a line that together say what it pays for. */
const pays: (keyof LineSaid)[] = ['of', 'programmes', 'direction']

/**
 * What a person said of a line, with what changed `now` since the `basis` that they began from in the
 * parts that they left alone.
 */
export function lineWithChanges(said: LineSaid, basis: LineSaid, now: LineSaid): LineSaid {
  const isOwn = pays.some((part) => !isSame(said[part], basis[part]))
  const { of, programmes, direction } = isOwn ? said : now
  return { ...withChanges(said, basis, now), of, programmes, direction }
}

/** The same for what has parts that do not go by each other. */
export function withChanges<Said extends object>(said: Said, basis: Said, now: Said): Said {
  const own = Object.entries(said).filter(
    ([part, value]) => !isSame(value, basis[part as keyof Said])
  )
  return { ...now, ...Object.fromEntries(own) }
}

/** What is said of a line, or of the total, as the form for it has it. */
export function lineSaid({ pays, activity, note }: Said): LineSaid {
  const own = pays?.inherited ? null : pays
  const isOf = own?.programmes.length ? 'programmes' : 'nothing'
  return {
    of: own && own.direction !== null ? 'direction' : isOf,
    programmes: own?.programmes ?? [],
    direction: own?.direction ?? null,
    activity,
    note: note ?? ''
  }
}

export function fundSaid({ name, currency, first, last, byYear }: BudgetFundView): FundSaid {
  return { name, currency, first, last, byYear }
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
