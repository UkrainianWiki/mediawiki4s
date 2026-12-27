import {
  computed,
  markRaw,
  onScopeDispose,
  reactive,
  readonly,
  ref,
  shallowRef,
  watch,
  type InjectionKey,
  type Ref
} from 'vue'

import { getDecisions, getUndecided, putDecision, restoreDecisions } from '../api/client'
import type { CardView, DecisionsView, RunView, Verdict } from '../api/types'
import { inTurn, provided, type Bot } from './bot'
import { shared } from './shared'
import { usePageSeen } from './usePageSeen'
import { isGoing, markOf } from './useRun'

const notFound = 404
const busy = 409
const otherVersion = 412
/** In milliseconds: longer than a save on this computer takes. */
const aMoment = 500

/** What a person says on a card: neither a verdict nor a reason clears it. */
export interface Said {
  verdict: Verdict | null
  reason: string
}

/** What was typed or chosen on a card and is not in the file. */
export interface Unsaved extends Said {
  /** The card as the person saw it. */
  card: CardView
  year: number
  /**
   * Why it is not there: the file was changed elsewhere, a count ran when it was to be saved, no
   * answer came, or what the bot said; nothing while it is being typed or saved.
   */
  problem?: 'changed' | 'locked' | 'no-answer' | { why: string }
  /** What was sent last, or waits for its turn, until its answer is there. */
  sent?: Said
  /** Whether it was refused before what is being saved now. */
  wasRefused?: boolean
}

/** What came of a save: the key of its card, its account, and a number of its own. */
export interface Outcome {
  kind: 'saved' | 'refused'
  key: string
  account: string
  number: number
}

/** What the decisions depend on beside the bot. */
export interface Around {
  year: Readonly<Ref<number | undefined>>
  run: Readonly<Ref<RunView | undefined>>
  /** Asks how the count is now. */
  refresh(): Promise<void>
  /** Whether a person looks at them: only then the names are asked for. */
  isOpen: Readonly<Ref<boolean>>
}

export interface Decisions {
  /** The differences and decisions of the year; none before they are read and without a report. */
  view: Readonly<Ref<DecisionsView | undefined>>
  /** Whether the year has no folder of a report. */
  missing: Readonly<Ref<boolean>>
  /** Why they could not be read, when the bot said so. */
  refused: Readonly<Ref<string | undefined>>
  /** How many wait for a decision, as the bot says; not known without a table that reads. */
  undecided: Readonly<Ref<number | undefined>>
  /** What the file does not have, by `keyOfCard`, of the year shown. */
  unsaved: Readonly<Ref<ReadonlyMap<string, Unsaved>>>
  /** The years of which something was refused and is not in sight, the first one first. */
  unsavedYears: Readonly<Ref<number[]>>
  /** Whether something is being saved for longer than a moment. */
  saving: Readonly<Ref<boolean>>
  /** Saves all that was said for `year`, and tells whether the file has it then. */
  settled(year: number): Promise<boolean>
  /**
   * Does `act` once all that was said for `year` is saved, and lets nothing more be said for it from
   * now until `act` has ended. Without `act`, and `false`, when the file does not have it all.
   */
  whileHeld(year: number, act: () => Promise<void>): Promise<boolean>
  /** What came of the last save of the year shown. */
  outcome: Readonly<Ref<Outcome | undefined>>
  /** Whether nothing can be changed, as a count runs or is being started. */
  locked: Readonly<Ref<boolean>>
  /** What a card says now: what a person said on it, or what the file has. */
  saidOn(card: CardView): Said
  /** Keeps a reason as it is typed; nothing is sent. */
  type(card: CardView, reason: string): void
  /** Saves the reason that was typed on a card of `year`, when it is another than the file has. */
  leave(card: CardView, year: number | undefined): void
  /** Saves what a person says; when that fails it stands in `unsaved`. */
  decide(card: CardView, verdict: Verdict | null, reason: string): Promise<void>
  /** Lets go of what is not saved, by its key. */
  drop(key: string): void
  /** Lets go of all that is not saved of `year`. */
  dropYear(year: number): void
  /** Puts back the table of `year` that a count kept aside; gives why not, when the bot said so. */
  restore(year: number): Promise<{ done: boolean; why?: string }>
  /** Reads them again; what is shown stays until the answer is there. */
  again(): Promise<void>
}

export const decisionsKey: InjectionKey<Decisions> = Symbol('decisions')

/** The decisions on accounts, one for all screens. */
export function useDecisions(): Decisions {
  return provided(decisionsKey)
}

/** Tells one card of a year from another. */
export function keyOfCard({ activity, rule, account }: CardView): string {
  return JSON.stringify([activity, rule, account])
}

/** Whether a card waits for a person, by what the file has. */
export function isUndecided({ compared, canDecide, verdict }: CardView): boolean {
  return compared.length > 0 && canDecide && verdict === null
}

/** Whether it was refused and is not saved since, also while it is being saved again. */
export function isRefused(draft: Unsaved | undefined): boolean {
  return draft !== undefined && (draft.problem !== undefined || draft.wasRefused === true)
}

export function newDecisions(
  { ask, gone }: Bot,
  { year, run, refresh, isOpen }: Around
): Decisions {
  const view = shallowRef<DecisionsView>()
  const undecided = ref<number>()
  const missing = ref(false)
  const refused = ref<string>()
  /** The version of each year's table that was read or saved last. */
  const versions = new Map<number, string>()
  /** By the year and the card, so that what was typed outlives a look at another year. */
  const drafts = reactive(new Map<string, Unsaved>())
  const waiting = ref(0)
  /**
   * Only after a moment. Leaving a field saves its reason, and a button that went off at once would
   * miss the very click that left the field.
   */
  const saving = ref(false)
  const outcome = shallowRef<Outcome>()
  let outcomes = 0
  const next = inTurn()

  const going = computed(() => isGoing(run.value))
  /** The year of which nothing more can be said, as its count is being started. */
  const heldYear = ref<number>()
  const locked = computed(
    () => going.value || (heldYear.value !== undefined && heldYear.value === year.value)
  )
  const ofYear = (of: number | undefined, key: string): string => `${of} ${key}`

  const unsaved = computed(
    () =>
      new Map(
        [...drafts.values()]
          .filter((draft) => draft.year === year.value)
          .map((draft) => [keyOfCard(draft.card), draft])
      )
  )

  function take(of: number, answer: DecisionsView, isOwn: boolean): void {
    const isOther = !isOwn && versions.get(of) !== answer.version
    versions.set(of, answer.version)
    lookAtDrafts(of, answer.cards, isOther)
    if (of !== year.value) return
    undecided.value = answer.problems.length ? undefined : answer.undecided
    // The cards that say the same stay as they are, so that only the others are drawn anew.
    view.value = shared(view.value, answer)
    missing.value = false
    refused.value = undefined
  }

  /** Holds what is not saved against the cards as they are now, maybe changed by somebody else. */
  function lookAtDrafts(of: number, cards: CardView[], isOther: boolean): void {
    if (!drafts.size) return
    const now = new Map(cards.map((card) => [ofYear(of, keyOfCard(card)), card]))
    for (const [key, draft] of drafts) {
      if (draft.year !== of) continue
      const card = now.get(key)
      // Somebody may have written the same.
      if (card && !draft.sent && isSaid(card, draft)) drafts.delete(key)
      else if (isOther && !(card && isSaid(card, draft.card))) draft.problem = 'changed'
      if (card) draft.card = card
    }
  }

  /** Asks for the names only when they are looked at, else for the number alone. */
  async function look(of: number): Promise<void> {
    if (isOpen.value) return read(of)
    const { answer } = await ask(() => getUndecided(of))
    if (answer && of === year.value) undecided.value = answer.undecided ?? undefined
  }

  async function read(of: number): Promise<void> {
    const { answer, why, status } = await ask(() => getDecisions(of))
    if (answer) return take(of, answer, false)
    if (why === undefined || of !== year.value) return
    view.value = undefined
    undecided.value = undefined
    missing.value = status === notFound
    refused.value = missing.value ? undefined : why
  }

  function again(): Promise<void> {
    return next(async () => {
      if (year.value !== undefined) await look(year.value)
    })
  }

  function saidOn(card: CardView): Said {
    return drafts.get(ofYear(year.value, keyOfCard(card))) ?? card
  }

  function type(card: CardView, reason: string): void {
    const of = year.value
    if (of === undefined || locked.value) return
    const key = ofYear(of, keyOfCard(card))
    const draft = drafts.get(key)
    if (draft) draft.reason = reason
    else drafts.set(key, { card, year: of, verdict: card.verdict, reason })
    // Typed back to what the file has, and will have.
    if (draft && !draft.problem && !draft.sent && isSaid(card, draft)) drafts.delete(key)
  }

  function leave(card: CardView, of: number | undefined): void {
    const key = ofYear(of, keyOfCard(card))
    const draft = drafts.get(key)
    // What was refused is sent again only when a person says so.
    if (!draft || draft.problem || isSaid(draft.sent ?? card, draft)) return
    if (going.value) {
      // What was sent before this has an answer of its own to come, and this is not in it.
      draft.sent = undefined
      fail(draft.year, key, 'locked', draft)
    }
    // While the year is held, what was typed before is being saved already.
    else if (heldYear.value !== of) void save(draft.year, card, draft)
  }

  async function decide(card: CardView, verdict: Verdict | null, reason: string): Promise<void> {
    if (year.value === undefined || locked.value) return
    await save(year.value, card, { verdict, reason })
  }

  async function save(of: number, card: CardView, { verdict, reason }: Said): Promise<void> {
    const key = ofYear(of, keyOfCard(card))
    // Raw, so that the answer finds the very one that it is about.
    const said = markRaw({ verdict, reason })
    const wasRefused = isRefused(drafts.get(key))
    drafts.set(key, { card, year: of, verdict, reason, sent: said, wasRefused })
    waiting.value += 1
    try {
      await next(() => send(of, key, card, said))
    } finally {
      waiting.value -= 1
    }
  }

  async function send(of: number, key: string, card: CardView, said: Said): Promise<void> {
    // Given up while it waited for its turn, or another choice took its place and waits for its own.
    if (drafts.get(key)?.sent !== said) return
    const version = versions.get(of)
    // Its card was changed while it waited for its turn, so a person looks at that first.
    if (version === undefined || drafts.get(key)?.problem === 'changed') {
      return fail(of, key, 'changed', said)
    }
    if (going.value) return fail(of, key, 'locked', said)
    const { activity, rule, account } = card
    const { answer, why, status } = await ask(() =>
      putDecision(of, { version, activity, rule, account, ...said })
    )
    if (answer) {
      answered(key, said)
      const draft = drafts.get(key)
      // A person may have typed on, or chosen again, meanwhile: also the same once more, after
      // something else, which then waits for an answer of its own.
      if (draft && !draft.sent && isSaid(said, draft)) drafts.delete(key)
      take(of, answer, true)
      if (of === year.value) tell('saved', card)
      return
    }
    // A count that another window started.
    if (status === busy) await refresh()
    if (status === otherVersion) fail(of, key, 'changed', said)
    else if (status === busy && going.value) fail(of, key, 'locked', said)
    else fail(of, key, why === undefined ? 'no-answer' : { why }, said)
    if (status === otherVersion || status === notFound) await look(of)
  }

  /** Forgets what was sent, unless something else was sent since. */
  function answered(key: string, said: Said): void {
    const draft = drafts.get(key)
    if (draft?.sent === said) draft.sent = undefined
  }

  function fail(of: number, key: string, problem: Unsaved['problem'], said: Said): void {
    answered(key, said)
    const draft = drafts.get(key)
    if (!draft) return
    // Something newer waits in its place, with an end of its own. It is not sent over a change of
    // the file that nobody has seen, see `send`.
    if (draft.sent && problem !== 'changed') return
    draft.problem = problem
    if (of === year.value) tell('refused', draft.card)
  }

  function tell(kind: Outcome['kind'], card: CardView): void {
    outcomes += 1
    outcome.value = { kind, key: keyOfCard(card), account: card.account, number: outcomes }
  }

  async function settled(of: number): Promise<boolean> {
    const left = (): [string, Unsaved][] => [...drafts].filter(([, draft]) => draft.year === of)
    // More may be typed while one is being saved.
    for (;;) {
      for (const [, draft] of left()) {
        // A field that was not left yet.
        if (draft.problem || (draft.sent && isSaid(draft.sent, draft))) continue
        void save(of, draft.card, draft)
      }
      await next(async () => undefined)
      if (!left().length) return true
      if (left().some(([, { problem }]) => problem !== undefined)) return false
    }
  }

  async function whileHeld(of: number, act: () => Promise<void>): Promise<boolean> {
    heldYear.value = of
    try {
      const isSettled = await settled(of)
      if (isSettled) await act()
      return isSettled
    } finally {
      heldYear.value = undefined
    }
  }

  function drop(key: string): void {
    drafts.delete(ofYear(year.value, key))
  }

  function dropYear(of: number): void {
    for (const [key, draft] of drafts) if (draft.year === of) drafts.delete(key)
  }

  function restore(of: number): Promise<{ done: boolean; why?: string }> {
    return next(async () => {
      const { answer, why } = await ask(() => restoreDecisions(of))
      if (answer) take(of, answer, true)
      return { done: answer !== undefined, why }
    })
  }

  watch(
    [year, isOpen],
    ([of, opened], [before] = [undefined, false]) => {
      if (of !== before) {
        view.value = undefined
        undecided.value = undefined
        missing.value = false
        refused.value = undefined
        outcome.value = undefined
      }
      if (of !== before || opened) void again()
    },
    { immediate: true }
  )
  watch(gone, (isGone) => {
    if (!isGone) void again()
  })
  // A count writes them anew, and so does saving a report that was held.
  watch(
    () => markOf(run.value),
    (_, before) => {
      if (before !== undefined && !going.value) void again()
    }
  )

  usePageSeen(() => {
    if (!going.value) void again()
  })

  /** Lets the browser ask before what is not saved is lost. */
  function askFirst(event: BeforeUnloadEvent): void {
    event.preventDefault()
  }

  let moment: ReturnType<typeof setTimeout> | undefined
  watch(
    () => waiting.value > 0,
    (isWaiting) => {
      clearTimeout(moment)
      if (isWaiting) moment = setTimeout(() => (saving.value = true), aMoment)
      else saving.value = false
    },
    { flush: 'sync' }
  )

  const unsavedYears = computed(() => {
    const years = [...drafts.values()].filter(isRefused).map((draft) => draft.year)
    return [...new Set(years)]
      .filter((of) => !isOpen.value || of !== year.value)
      .sort((one, other) => one - other)
  })

  const hasUnsaved = computed(() => drafts.size > 0)
  watch(
    hasUnsaved,
    (has) => {
      if (has) window.addEventListener('beforeunload', askFirst)
      else window.removeEventListener('beforeunload', askFirst)
    },
    { flush: 'sync' }
  )
  onScopeDispose(() => {
    clearTimeout(moment)
    window.removeEventListener('beforeunload', askFirst)
  })

  return {
    view,
    missing: readonly(missing),
    refused: readonly(refused),
    undecided: readonly(undecided),
    unsaved,
    unsavedYears,
    saving: readonly(saving),
    settled,
    whileHeld,
    outcome,
    locked,
    saidOn,
    type,
    leave,
    decide,
    drop,
    dropYear,
    restore,
    again
  }
}

function isSaid(one: Said, other: Said): boolean {
  return one.verdict === other.verdict && one.reason === other.reason
}
