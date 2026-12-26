import {
  computed,
  onScopeDispose,
  reactive,
  readonly,
  ref,
  shallowRef,
  watch,
  type InjectionKey,
  type Ref
} from 'vue'

import { getDecisions, putDecision, restoreDecisions } from '../api/client'
import type { CardView, DecisionsView, RunView, Verdict } from '../api/types'
import { inTurn, provided, type Bot } from './bot'
import { shared } from './shared'
import { isGoing } from './useRun'

const notFound = 404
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
}

export interface Decisions {
  /** The differences and decisions of the year; none before they are read and without a report. */
  view: Readonly<Ref<DecisionsView | undefined>>
  /** Whether the year has no folder of a report. */
  missing: Readonly<Ref<boolean>>
  /** Why they could not be read, when the bot said so. */
  refused: Readonly<Ref<string | undefined>>
  /** How many wait for a decision, as the bot says; not known before they are read. */
  undecided: Readonly<Ref<number | undefined>>
  /** What the file does not have, by `keyOfCard`, of the year shown. */
  unsaved: Readonly<Ref<ReadonlyMap<string, Unsaved>>>
  /** Whether something is being saved for longer than a moment. */
  saving: Readonly<Ref<boolean>>
  /** Waits until all that was said is saved or refused, and tells whether nothing was refused. */
  settled(): Promise<boolean>
  /** The key of the card saved last, and how many were saved, so that each can be told. */
  saved: Readonly<Ref<{ key: string; count: number } | undefined>>
  /** Whether nothing can be changed, as a count runs. */
  locked: Readonly<Ref<boolean>>
  /** What a card says now: what a person said on it, or what the file has. */
  saidOn(card: CardView): Said
  /** Keeps a reason as it is typed; nothing is sent. */
  type(card: CardView, reason: string): void
  /** Saves the reason that was typed, when it is another than the file has. */
  leave(card: CardView): void
  /** Saves what a person says; when that fails it stands in `unsaved`. */
  decide(card: CardView, verdict: Verdict | null, reason: string): Promise<void>
  /** Lets go of what is not saved, by its key. */
  drop(key: string): void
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

export function newDecisions(
  { ask, gone }: Bot,
  year: Readonly<Ref<number | undefined>>,
  run: Readonly<Ref<RunView | undefined>>
): Decisions {
  const view = shallowRef<DecisionsView>()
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
  const saved = shallowRef<{ key: string; count: number }>()
  const next = inTurn()

  const locked = computed(() => isGoing(run.value))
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
      if (card && draft.problem !== undefined && isSaid(card, draft)) drafts.delete(key)
      else if (isOther && !(card && isSaid(card, draft.card))) draft.problem = 'changed'
      if (card) draft.card = card
    }
  }

  async function read(of: number): Promise<void> {
    const { answer, why, status } = await ask(() => getDecisions(of))
    if (answer) return take(of, answer, false)
    if (why === undefined || of !== year.value) return
    view.value = undefined
    missing.value = status === notFound
    refused.value = missing.value ? undefined : why
  }

  function again(): Promise<void> {
    return next(async () => {
      if (year.value !== undefined) await read(year.value)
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
    // Typed back to what the file has.
    if (draft && !draft.problem && waiting.value === 0 && isSaid(card, draft)) drafts.delete(key)
  }

  function leave(card: CardView): void {
    const draft = drafts.get(ofYear(year.value, keyOfCard(card)))
    // What was refused is sent again only when a person says so.
    if (!draft || draft.problem || isSaid(card, draft)) return
    if (locked.value) draft.problem = 'locked'
    else void decide(card, draft.verdict, draft.reason)
  }

  async function decide(card: CardView, verdict: Verdict | null, reason: string): Promise<void> {
    const of = year.value
    if (of === undefined || locked.value) return
    const key = ofYear(of, keyOfCard(card))
    drafts.set(key, { card, year: of, verdict, reason })
    waiting.value += 1
    try {
      await next(() => send(of, key, card, { verdict, reason }))
    } finally {
      waiting.value -= 1
    }
  }

  async function send(of: number, key: string, card: CardView, said: Said): Promise<void> {
    const version = versions.get(of)
    // Its card was changed while it waited for its turn, so a person looks at that first.
    if (version === undefined || drafts.get(key)?.problem === 'changed') return
    if (locked.value) return fail(key, 'locked')
    const { activity, rule, account } = card
    const { answer, why, status } = await ask(() =>
      putDecision(of, { version, activity, rule, account, ...said })
    )
    if (answer) {
      const draft = drafts.get(key)
      // A person may have typed on, or chosen again, meanwhile.
      if (draft && isSaid(said, draft)) drafts.delete(key)
      take(of, answer, true)
      saved.value = { key: keyOfCard(card), count: (saved.value?.count ?? 0) + 1 }
      return
    }
    fail(key, status === otherVersion ? 'changed' : why === undefined ? 'no-answer' : { why })
    if (status === otherVersion || status === notFound) await read(of)
  }

  function fail(key: string, problem: Unsaved['problem']): void {
    const draft = drafts.get(key)
    if (draft) draft.problem = problem
  }

  function settled(): Promise<boolean> {
    return next(async () => [...unsaved.value.values()].every(({ problem }) => problem === undefined))
  }

  function drop(key: string): void {
    drafts.delete(ofYear(year.value, key))
  }

  function restore(of: number): Promise<{ done: boolean; why?: string }> {
    return next(async () => {
      const { answer, why } = await ask(() => restoreDecisions(of))
      if (answer) take(of, answer, true)
      return { done: answer !== undefined, why }
    })
  }

  watch(
    year,
    () => {
      view.value = undefined
      missing.value = false
      refused.value = undefined
      saved.value = undefined
      void again()
    },
    { immediate: true }
  )
  watch(gone, (isGone) => {
    if (!isGone) void again()
  })
  // A count writes them anew, and so does saving a report that was held.
  watch(
    () => run.value && `${locked.value} ${run.value.startedAt} ${run.value.held === null}`,
    (_, before) => {
      if (before !== undefined && !locked.value) void again()
    }
  )

  function lookWhenSeen(): void {
    if (document.visibilityState === 'visible' && !locked.value) void again()
  }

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

  const hasUnsaved = computed(() => drafts.size > 0)
  watch(
    hasUnsaved,
    (has) => {
      if (has) window.addEventListener('beforeunload', askFirst)
      else window.removeEventListener('beforeunload', askFirst)
    },
    { flush: 'sync' }
  )
  document.addEventListener('visibilitychange', lookWhenSeen)
  onScopeDispose(() => {
    clearTimeout(moment)
    document.removeEventListener('visibilitychange', lookWhenSeen)
    window.removeEventListener('beforeunload', askFirst)
  })

  return {
    view,
    missing: readonly(missing),
    refused: readonly(refused),
    undecided: computed(() => view.value?.undecided),
    unsaved,
    saving: readonly(saving),
    settled,
    saved,
    locked,
    saidOn,
    type,
    leave,
    decide,
    drop,
    restore,
    again
  }
}

function isSaid(one: Said, other: Said): boolean {
  return one.verdict === other.verdict && one.reason === other.reason
}
