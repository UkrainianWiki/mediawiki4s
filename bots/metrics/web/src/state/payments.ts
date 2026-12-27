import {
  computed,
  reactive,
  ref,
  shallowReactive,
  shallowRef,
  watch,
  type Ref
} from 'vue'

import { getPayments, putCategories, putPayments, sumPayments } from '../api/client'
import type {
  BudgetAnswer,
  CategoriesView,
  ChosenPart,
  LineAt,
  PaidSumsView,
  PaymentName,
  PaymentsAnswer,
  PaymentsRequest,
  PaymentView,
  UnusedReason
} from '../api/types'
import { language } from '../i18n/messages'
import { inTurn, type Bot } from './bot'
import { divided, plainAmount } from './paymentSums'
import { allLines, type BudgetNotSaved, type Change, isSame } from './useBudget'

/*
 * What a person says of single payments: on which line of the budget each is, and of which category.
 * Whom somebody paid, and for what, is here only while the list of a year is open.
 */

/** A payment that a person can choose for. */
export type Payable = PaymentView & PaymentName

/** Stands for a payment without a category, and for leaving to each the one that it has. */
export const noCategory = ''
export const sameCategory = '\0'

/** What a person says of a payment, or of a part of it. */
export interface PartSaid {
  /** By `lineAtId`; `null` for the line that the table names, or for leaving each where it is. */
  line: string | null
  noGrant: boolean
  /** What is typed for the line and is none: nothing is saved while it stands there. */
  words: string
  /** A key, or one of the two above. */
  category: string
  /** As it is typed, without a sign; empty for the whole payment. */
  amount: string
}

export type Which =
  | 'no-line'
  | 'no-category'
  | 'suggested'
  | 'chosen'
  | 'received'
  | 'line-gone'
  | 'all'

export interface PaymentsFilter {
  which: Which
  /** `2026-03`; `''` for all. */
  month: string
  words: string
}

/** What is saved of one payment, and what a person saw that it had. */
export interface Put {
  payment: PaymentName
  parts: ChosenPart[]
  basis: ChosenPart[] | null
}

export interface PaymentsNews {
  of: 'saved' | 'undone' | 'categories'
  /** How many payments. */
  count: number
  /** The one line on which all of them are now. */
  line?: LineAt
}

/** A category in the form for the list. */
export interface CategoryRow {
  /** `null` for a new one. */
  key: string | null
  name: string
}

/** Something typed for a payment that is there no more. */
export interface LostChoice {
  title: string
  said: PartSaid[]
}

/** The list of a year's payments while it is open, with all that a person did in it. */
export interface PaymentsList {
  year: number
  answer: Ref<PaymentsAnswer | undefined>
  /** Why it could not be read the last time: in English, or that the bot did not answer. */
  refused: Ref<{ why?: string } | undefined>
  filter: PaymentsFilter
  /** The payments that are ticked, by `paymentId`, each with the choice that it had then. */
  ticked: Map<string, ChosenPart[] | null>
  /** How many ticked ones are there no more. */
  ticksLost: Ref<number>
  /** The open forms of single payments, by `paymentId`. */
  forms: Map<string, Change<PartSaid[]>>
  /** The form for all that are ticked. */
  bulk: Ref<Change<PartSaid[]> | undefined>
  lost: Ref<LostChoice[]>
  categories: Ref<Change<CategoryRow[]> | undefined>
  news: Ref<PaymentsNews | undefined>
  /** By what the last save is undone. */
  undo: Ref<Put[] | undefined>
  isSaving: Ref<boolean>
  /** The payments that others changed before a save that came too late, by `paymentId`. */
  changed: Ref<string[]>
  /** The payments of the last save of which something is not there any more. */
  gone: Ref<PaymentName[]>
}

export interface Payments {
  /** The open lists by their years. */
  lists: ReadonlyMap<number, PaymentsList>
  open(year: number, which: Which): PaymentsList
  /** Drops the list with all that it told. */
  close(year: number): void
  /** Asks for the payments again, after they could not be read. */
  reload(list: PaymentsList): Promise<void>
  /** Saves for all of these payments or for none. */
  put(list: PaymentsList, puts: Put[]): Promise<BudgetNotSaved | undefined>
  undo(list: PaymentsList): Promise<BudgetNotSaved | undefined>
  setCategories(list: PaymentsList): Promise<void>
  /** What these payments come to, which the bot adds up. */
  sumsOf(payments: Payable[]): Promise<{ answer?: PaidSumsView }>
  /** Whether something in a list would be lost with it. */
  isTyped: Readonly<Ref<boolean>>
}

type Save = (
  ask: (now: BudgetAnswer) => Promise<BudgetAnswer>,
  isOther: (now: BudgetAnswer) => boolean,
  isDone: (found: BudgetAnswer) => boolean,
  isThere: (found: BudgetAnswer) => boolean
) => Promise<BudgetNotSaved | undefined>

export function paymentId({ day, amount, currency, document, nth, of }: PaymentName): string {
  return JSON.stringify([day, amount, currency, document, nth, of])
}

export function isPayable(payment: PaymentView): payment is Payable {
  return payment.of !== null && payment.nth !== null
}

function nameOf({ day, amount, currency, document, nth, of }: PaymentName): PaymentName {
  return { day, amount, currency, document, nth, of }
}

export function lineAtId({ fund, year, key }: LineAt): string {
  return JSON.stringify([fund, year, key])
}

export function lineAtOf(id: string): LineAt {
  const [fund, year, key] = JSON.parse(id) as [string, number | null, string]
  return { fund, year, key }
}

export function lineOfPart({ fund, year, key }: ChosenPart): LineAt | undefined {
  return fund === null || key === null ? undefined : { fund, year, key }
}

/** The reasons that go once a person puts the payment on a line. */
export const lineless: readonly UnusedReason[] = [
  'no-line',
  'no-fund',
  'unknown-line',
  'lost-zero',
  'lines-differ',
  'line-gone'
]

export function isReceived({ amount }: PaymentView): boolean {
  return amount?.startsWith('-') ?? false
}

function isLineless({ parts }: PaymentView): boolean {
  return parts.some(({ reason }) => reason !== null && lineless.includes(reason))
}

/** Whether `payment` is one of those that a person wants to see. */
export function isOfWhich(payment: PaymentView, which: Which): boolean {
  switch (which) {
    case 'no-line':
      return !isReceived(payment) && isLineless(payment)
    case 'received':
      return isReceived(payment) && isLineless(payment)
    case 'no-category':
      return payment.parts.some(({ line, category }) => line !== null && category === null)
    case 'suggested':
      return isPayable(payment) && suggestionOf(payment) !== undefined
    case 'chosen':
      return payment.choice !== null
    case 'line-gone':
      return payment.parts.some(({ reason }) => reason === 'line-gone')
    case 'all':
      return true
  }
}

export const nothingSaid: PartSaid = {
  line: null,
  noGrant: false,
  words: '',
  category: noCategory,
  amount: ''
}
/** What the form for many begins with: it leaves all as it is. */
export const nothingSaidOfMany: PartSaid = { ...nothingSaid, category: sameCategory }

/** What a person chose for a payment, as the form for it has it. */
export function partsSaid(choice: ChosenPart[] | null): PartSaid[] {
  if (!choice?.length) return [nothingSaid]
  return choice.map((part) => {
    const line = lineOfPart(part)
    return {
      line: line ? lineAtId(line) : null,
      noGrant: part.noGrant,
      words: '',
      category: part.category ?? noCategory,
      amount: part.part === null ? '' : plainAmount(part.part)
    }
  })
}

function partOf({ line, noGrant, category }: PartSaid, part: string | null): ChosenPart {
  const at = line === null || noGrant ? undefined : lineAtOf(line)
  return {
    fund: at?.fund ?? null,
    year: at?.year ?? null,
    key: at?.key ?? null,
    noGrant,
    category: category === noCategory || category === sameCategory ? null : category,
    part
  }
}

/** Whether something is typed for its line that is none. */
export function hasWords({ words }: PartSaid): boolean {
  return words !== ''
}

/** Whether nothing is said by it. */
function isEmpty({ fund, noGrant, category }: ChosenPart): boolean {
  return fund === null && !noGrant && category === null
}

/**
 * What is to be saved of one payment for what a person `said`: none while the parts do not make it.
 * No part takes back what was chosen.
 */
export function chosenParts(payment: Payable, said: PartSaid[]): ChosenPart[] | undefined {
  if (said.some(hasWords)) return undefined
  if (said.length > 1) {
    const { isWhole, amounts } = divided(payment.amount, said.map(({ amount }) => amount))
    const parts = said.map((part, at) => partOf(part, amounts[at] ?? null))
    return isWhole && !parts.every(isEmpty) ? parts : undefined
  }
  const parts = said.map((part) => partOf(part, null))
  return parts.every(isEmpty) ? [] : parts
}

export function isDivided({ choice }: PaymentView): boolean {
  return (choice?.length ?? 0) > 1
}

/** `choice` as two that are the same have it, however their sums are written. */
function sameForm(choice: ChosenPart[] | null): string {
  return JSON.stringify(
    (choice ?? []).map(({ fund, year, key, noGrant, category, part }) => [
      fund,
      year,
      key,
      noGrant,
      category,
      part === null ? null : part.replace(/^(-?\d+)(?:\.0+|(\.\d*?[1-9])0+)?$/, '$1$2')
    ])
  )
}

export function isSameChoice(one: ChosenPart[] | null, other: ChosenPart[] | null): boolean {
  return sameForm(one) === sameForm(other)
}

/**
 * What the form for many changes of these payments: of each only what it says. One that is divided
 * stays as it is, as does one that has all of it already.
 */
export function putsOfMany(payments: Payable[], said: PartSaid): Put[] {
  if (hasWords(said)) return []
  return payments
    .filter((payment) => !isDivided(payment))
    .flatMap((payment) => {
      const [now] = partsSaid(payment.choice) as [PartSaid]
      const isPut = said.noGrant || said.line !== null
      const next: PartSaid = {
        line: isPut ? said.line : now.line,
        noGrant: isPut ? said.noGrant : now.noGrant,
        words: '',
        category: said.category === sameCategory ? now.category : said.category,
        amount: ''
      }
      const parts = chosenParts(payment, [next])!
      return isSameChoice(parts, payment.choice)
        ? []
        : [{ payment: nameOf(payment), parts, basis: payment.choice }]
    })
}

/**
 * What a payment to the same payee had: none where there are several lines or categories, since then
 * a person has to choose.
 */
export function suggestionOf(payment: Payable): PartSaid | undefined {
  const { suggested, suggestedCategories, choice } = payment
  if (isDivided(payment)) return undefined
  const [now] = partsSaid(choice) as [PartSaid]
  const [line, ...lines] = suggested
  const [category, ...categories] = suggestedCategories
  const isLine = line !== undefined
  const isCategory = category !== undefined
  if (lines.length || categories.length || !(isLine || isCategory)) return undefined
  return {
    line: isLine ? lineAtId(line) : now.line,
    noGrant: isLine ? false : now.noGrant,
    words: '',
    category: isCategory ? category : now.category,
    amount: ''
  }
}

export function putOfSuggestion(payment: Payable): Put | undefined {
  const said = suggestionOf(payment)
  if (!said) return undefined
  return {
    payment: nameOf(payment),
    parts: chosenParts(payment, [said])!,
    basis: payment.choice
  }
}

export function putOf(payment: Payable, said: PartSaid[], basis: ChosenPart[] | null): Put | undefined {
  const parts = chosenParts(payment, said)
  return parts && { payment: nameOf(payment), parts, basis }
}

/** The rows that the form for the categories begins with: the list, or one to begin with. */
export function categoryRows({ all, offered }: CategoriesView): CategoryRow[] {
  const own = offered.find((one) => one.language === language.value) ?? offered[0]
  return (own ? own.categories : all).map(({ key, name }) => ({ key, name }))
}

/** The categories that can be chosen, also before the project has a list of its own. */
export function knownCategories(view: CategoriesView): { key: string; name: string }[] {
  return categoryRows(view) as { key: string; name: string }[]
}

/** The rows that a person made of `basis`, with what others changed `now`. */
function rowsWithChanges(said: CategoryRow[], basis: CategoryRow[], now: CategoryRow[]): CategoryRow[] {
  const nameIn = (rows: CategoryRow[], key: string | null) => rows.find((one) => one.key === key)?.name
  const own = said.flatMap((row) => {
    if (row.key === null) return [row]
    const [before, there] = [nameIn(basis, row.key), nameIn(now, row.key)]
    // One that others took away stays only where the person gave it another name.
    if (there === undefined && before !== undefined) {
      return row.name === before ? [] : [{ key: null, name: row.name }]
    }
    return [row.name === before && there !== undefined ? { ...row, name: there } : row]
  })
  const added = now.filter(({ key }) => nameIn(basis, key) === undefined && nameIn(own, key) === undefined)
  return [...own, ...added]
}

export function newPayments(
  bot: Bot,
  year: Readonly<Ref<number | undefined>>,
  view: Readonly<Ref<BudgetAnswer | undefined>>,
  save: Save
): Payments {
  const lists = shallowReactive(new Map<number, PaymentsList>())
  const next = inTurn()

  function open(of: number, which: Which): PaymentsList {
    const there = lists.get(of)
    if (there) return there
    const list: PaymentsList = {
      year: of,
      answer: shallowRef(),
      refused: ref(),
      filter: reactive({ which, month: '', words: '' }),
      ticked: reactive(new Map()),
      ticksLost: ref(0),
      forms: reactive(new Map()),
      bulk: ref(),
      lost: ref([]),
      categories: ref(),
      news: ref(),
      undo: shallowRef(),
      isSaving: ref(false),
      changed: ref([]),
      gone: shallowRef([])
    }
    lists.set(of, list)
    void load(list)
    return list
  }

  function close(of: number): void {
    lists.delete(of)
  }

  function load(list: PaymentsList): Promise<void> {
    return next(async () => {
      if (lists.get(list.year) !== list) return
      const { answer, why } = await bot.ask(() => getPayments(list.year))
      if (lists.get(list.year) !== list) return
      if (answer) show(list, answer)
      list.refused.value = answer ? undefined : { why }
    })
  }

  /** What is there now, without what is ticked or typed for payments that are there no more. */
  function show(list: PaymentsList, answer: PaymentsAnswer): void {
    list.answer.value = answer
    const ids = new Set(answer.payments.filter(isPayable).map(paymentId))
    const gone = [...list.ticked.keys()].filter((id) => !ids.has(id))
    for (const id of gone) list.ticked.delete(id)
    list.ticksLost.value += gone.length
    if (!list.ticked.size) list.bulk.value = undefined
    for (const [id, { title, said, basis, isSaving }] of list.forms) {
      if (ids.has(id) || isSaving) continue
      list.forms.delete(id)
      if (!isSame(said, basis)) list.lost.value = [...list.lost.value, { title, said }]
    }
  }

  // Each change of the budget may be one of the payments too.
  watch(
    view,
    (now) => {
      const list = now && lists.get(now.year)
      if (list) void load(list)
    },
    { flush: 'sync' }
  )

  function choiceIn(list: PaymentsList, id: string): ChosenPart[] | null | undefined {
    const { payments = [], unused = [] } = list.answer.value ?? {}
    const found = payments.find((one) => isPayable(one) && paymentId(one) === id)
    return found ? found.choice : unused.find((one) => paymentId(one) === id)?.choice
  }

  /** Those of `puts` that do not have any more what a person saw. */
  function changedIn(list: PaymentsList, puts: Put[]): string[] {
    return puts.flatMap(({ payment, basis }) => {
      const id = paymentId(payment)
      const now = choiceIn(list, id)
      return now === undefined || isSameChoice(now, basis) ? [] : [id]
    })
  }

  async function send(
    list: PaymentsList,
    puts: Put[],
    of: PaymentsNews['of'],
    isAgain = false
  ): Promise<BudgetNotSaved | undefined> {
    // What was asked for before is looked at first.
    await next(async () => undefined)
    const answer = list.answer.value
    if (!answer || year.value !== list.year) return 'other-year'
    const now = puts.map(({ payment }) => choiceIn(list, paymentId(payment)))
    const goneOf = (is: (put: Put, at: number) => boolean) =>
      (list.gone.value = puts.filter(is).map(({ payment }) => payment))
    if (goneOf((_, at) => now[at] === undefined).length) return 'gone'
    list.changed.value = changedIn(list, puts)
    if (list.changed.value.length) return 'changed'
    const { version } = answer
    const parts = puts.flatMap((put) => put.parts)
    const asked = ({ categories }: BudgetAnswer): PaymentsRequest => ({
      version,
      year: list.year,
      payments: puts.map(({ payment, parts }) => ({ ...payment, parts })),
      offered:
        categories.offered.length && parts.some(({ category }) => category !== null)
          ? language.value === 'uk' ? 'uk' : 'en'
          : null
    })
    let isAnswered = false
    const problem = await save(
      async (now) => {
        const came = await putPayments(asked(now))
        isAnswered = true
        return came
      },
      () => false,
      (found) => found.payments.version !== version,
      // An undo gives back what the payments had, also where it is gone since.
      (found) => of === 'undone' || !goneOf((put) => !isAllThere(put, found)).length
    )
    await next(async () => undefined)
    // The file has something else now, but of other payments: nothing of these is saved over.
    if (problem === 'changed' && !isAgain) return send(list, puts, of, true)
    if (problem === 'changed' || problem === 'counting' || problem === 'other-year') return problem
    if (isAnswered) return undefined
    const found = puts.map(({ payment }) => choiceIn(list, paymentId(payment)))
    if (problem === undefined) {
      // Something was saved: whether it was this, the list tells.
      const isIt = puts.every(({ parts }, at) => isSameChoice(found[at] ?? null, parts))
      return isIt && !list.refused.value ? undefined : 'unknown'
    }
    if (problem === 'gone') return problem
    return goneOf((_, at) => found[at] === undefined).length ? 'gone' : problem
  }

  async function put(
    list: PaymentsList,
    puts: Put[],
    of: PaymentsNews['of'] = 'saved'
  ): Promise<BudgetNotSaved | undefined> {
    if (list.isSaving.value || !puts.length) return undefined
    list.isSaving.value = true
    list.news.value = undefined
    const problem = await send(list, puts, of)
    list.isSaving.value = false
    if (problem !== undefined) return problem
    const there = puts.filter(({ payment }) => choiceIn(list, paymentId(payment)) !== undefined)
    list.undo.value =
      of === 'undone' || !there.length
        ? undefined
        : there.map(({ payment, parts, basis }) => ({ payment, parts: basis ?? [], basis: parts }))
    list.news.value = { of, count: puts.length, line: oneLine(puts) }
    return undefined
  }

  async function undo(list: PaymentsList): Promise<BudgetNotSaved | undefined> {
    const puts = list.undo.value
    if (!puts) return undefined
    const problem = await put(list, puts, 'undone')
    // What others changed since is not undone, and no second press does it.
    if (problem === 'changed' || problem === 'gone') list.undo.value = undefined
    return problem
  }

  async function setCategories(list: PaymentsList): Promise<void> {
    const form = list.categories.value
    if (!form || form.isSaving) return
    const { said, basis, title } = form
    list.categories.value = { ...form, isSaving: true, problem: undefined }
    list.news.value = undefined
    const categories = said.map(({ key, name }) => ({ key, name: name.trim() }))
    const removed = ({ all }: CategoriesView) =>
      all
        .filter(({ key, payments }) => payments > 0 && !said.some((one) => one.key === key))
        .map(({ key, payments }) => ({ key, payments }))
    const seen = view.value ? removed(view.value.categories) : []
    let problem = await save(
      ({ categories: { version }, year }) =>
        putCategories({ version, year, categories, removed: seen }),
      (now) =>
        !isSame(categoryRows(now.categories), basis) || !isSame(removed(now.categories), seen),
      ({ categories: { all } }) =>
        isSame(all.map(({ name }) => name), categories.map(({ name }) => name)),
      () => true
    )
    const now = view.value
    if (typeof problem === 'object' && now && !isSame(removed(now.categories), seen)) {
      problem = 'changed'
    }
    if (problem === undefined) {
      list.categories.value = undefined
      // It would undo a save of payments, beside the news of another.
      list.undo.value = undefined
      list.news.value = { of: 'categories', count: 0 }
    } else {
      const there = now ? categoryRows(now.categories) : basis
      const merged = problem === 'changed' ? rowsWithChanges(said, basis, there) : said
      list.categories.value = {
        said: merged,
        basis: problem === 'changed' ? there : basis,
        title,
        isSaving: false,
        problem
      }
    }
  }

  const isTyped = computed(() => [...lists.values()].some(isTypedIn))

  function sumsOf(payments: Payable[]): Promise<{ answer?: PaidSumsView }> {
    return bot.ask(() => sumPayments(payments.map(nameOf)))
  }

  return { lists, open, close, reload: load, put, undo, setCategories, sumsOf, isTyped }
}

/** Whether something in the list was ticked or typed, and not saved. */
export function isTypedIn({ ticked, forms, categories }: PaymentsList): boolean {
  const all = [...forms.values(), ...(categories.value ? [categories.value] : [])]
  return ticked.size > 0 || all.some(({ said, basis }) => !isSame<unknown>(said, basis))
}

/** Whether the budget has all that is chosen for a payment, but for what the payment has already. */
function isAllThere({ parts, basis }: Put, view: BudgetAnswer): boolean {
  const had = basis ?? []
  const isKept = (line: LineAt) => had.some((one) => isSame(lineOfPart(one), line))
  return parts.every((part) => {
    const line = lineOfPart(part)
    const isLineKept = line !== undefined && isKept(line)
    const category = had.some((one) => one.category === part.category) ? null : part.category
    const rest = isLineKept ? { ...part, fund: null, year: null, key: null } : part
    return isThere({ ...rest, category }, view)
  })
}

/** Whether the budget has the line and the category of a part. */
function isThere(part: ChosenPart, { shown, categories }: BudgetAnswer): boolean {
  const line = lineOfPart(part)
  const fund = shown.find((one) => one.fund === line?.fund && one.year === line.year)
  return (
    (!line || (fund !== undefined && allLines(fund.lines).some(({ key }) => key === line.key))) &&
    (part.category === null || knownCategories(categories).some(({ key }) => key === part.category))
  )
}

/** The line that all of these are on, where it is one. */
function oneLine(puts: Put[]): LineAt | undefined {
  const lines = puts.flatMap(({ parts }) => (parts.length ? parts.map(lineOfPart) : [undefined]))
  const [first] = lines
  if (!first) return undefined
  return lines.every((line) => line && isSame(line, first)) ? first : undefined
}

