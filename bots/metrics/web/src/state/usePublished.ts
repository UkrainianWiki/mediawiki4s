import { reactive, readonly, ref, shallowReactive, shallowRef, watch, type InjectionKey, type Ref } from 'vue'

import {
  getPublished,
  keepPublished,
  putDirectionPair,
  putExplained,
  putPair,
  putWorkbook,
  readPublished
} from '../api/client'
import type { PublishedFindingView, PublishedView, ReadAnswer } from '../api/types'
import { inTurn, provided, type Asked, type Bot } from './bot'
import { keyOfName, type PublishedName } from './publishedName'

const notFound = 404
const otherVersion = 412
const notDoable = 422

/** Why something was not done: no answer came, or what the bot said. */
export type NotDone = 'no-answer' | { why: string }

/** What became of the last reading of a year's report. */
export interface Reading {
  /** Whether it goes on. */
  isOn: boolean
  /** Whether the bot is keeping what was read; nothing else can be done with it until then. */
  isKeeping?: boolean
  /** What it came to; one that `asks` waits for `keep` or `dropRead`. */
  answer?: ReadAnswer
  /** Why there is no answer. */
  failed?: NotDone
  /** Why what was read was not kept: `gone` when the bot does not have it any more, and `unknown`
   * when it may have been kept, since the bot answered nothing; it can be kept again only while its
   * `answer` is there. */
  notKept?: 'gone' | 'unknown' | NotDone
  /** Whether a person left the figures as they were. */
  isDropped?: boolean
}

/**
 * Why an explanation or a match was not saved: the file was changed, or what it is of is gone. With
 * `unknown` it may have been saved, since the bot answered neither to it nor to what it has now.
 * With `other-year` it was never sent, since another year was opened before its turn came.
 */
export type NotSaved = 'changed' | 'gone' | 'other-year' | 'unknown' | NotDone

/** What is being saved, or was not. */
export interface Saving<Problem> {
  isSaving?: boolean
  /** Why the last save was not done. */
  problem?: Problem
}

/** The save of an explanation. */
export interface Explaining extends Saving<NotSaved> {
  /** The heading of the card, by which it is told when the card is gone. */
  heading: string
  /** What was typed; empty to take the explanation back. */
  reason: string
}

/** What a person is doing with a name and its match. */
export interface Matching extends Saving<NotSaved> {
  /** What the name is called on the page, by which it is told when its row is gone. */
  title: string
  /** What is chosen and not saved, by the ids; not there while nothing is being chosen. */
  ids?: string[]
  /** What of the report the choice was made by: it does not hold for anything else. */
  basis: string
}

export interface Published {
  /** What the project has of the published report of the year; none before it is read. */
  view: Readonly<Ref<PublishedView | undefined>>
  /** Why it could not be read. */
  refused: Readonly<Ref<string | undefined>>
  /** The readings by their years. One goes on while another year or another tab is shown. */
  readings: ReadonlyMap<number, Reading>
  /** What a person typed as a reason and did not save, by the year and the card. */
  drafts: Map<string, string>
  /** The explanations that are being saved or were not, by the same. */
  explaining: Map<string, Explaining>
  /** What a person is doing with the names, by the year and the name. */
  matching: Map<string, Matching>
  /** The choices of a file that are being saved or were not, by their years. */
  choosing: ReadonlyMap<number, Saving<NotDone | 'unknown'>>
  /** Asks again what the project has; what is shown stays until the answer is there. */
  again(): Promise<void>
  /** Reads the published report, which may take minutes; not while a file for it is being chosen. */
  read(): Promise<void>
  /** Keeps what was read, though it changes what a person did. */
  keep(): Promise<void>
  dropRead(): void
  /** Explains all of `findings` with one reason, or none; an empty one takes that back. */
  explain(findings: PublishedFindingView[], reason: string): Promise<NotSaved | undefined>
  /** Matches `name` with the project's of these `ids`, with none of them for an empty list, or for
   * `null` takes that back. */
  match(name: PublishedName, ids: string[] | null): Promise<NotSaved | undefined>
  /** Takes the sheets from `file` from now on, or from the web without one. */
  takeFrom(file: string | null): Promise<void>
}

export const publishedKey: InjectionKey<Published> = Symbol('published')

/** The published reports, one state for as long as the page is open. */
export function usePublished(): Published {
  return provided(publishedKey)
}

export function newPublished(bot: Bot, year: Readonly<Ref<number | undefined>>): Published {
  const view = shallowRef<PublishedView>()
  const refused = ref<string>()
  const readings = reactive(new Map<number, Reading>())
  const drafts = reactive(new Map<string, string>())
  const explaining = reactive(new Map<string, Explaining>())
  const matching = reactive(new Map<string, Matching>())
  // Its values are compared, so they are not wrapped.
  const choosing = shallowReactive(new Map<number, Saving<NotDone | 'unknown'>>())
  // A reading is not in turn with the others: these go on while it does.
  const next = inTurn()

  function show(of: number, answer: PublishedView): void {
    if (year.value !== of) return
    view.value = answer
    refused.value = undefined
  }

  async function load(of: number): Promise<PublishedView | undefined> {
    const { answer, why } = await bot.ask(() => getPublished(of))
    if (answer) show(of, answer)
    else if (year.value === of && why !== undefined) refused.value = why
    return answer
  }

  async function again(): Promise<void> {
    await next(async () => {
      if (year.value !== undefined) await load(year.value)
    })
  }

  async function read(): Promise<void> {
    const of = year.value
    if (of === undefined || readings.get(of)?.isOn || readings.get(of)?.isKeeping) return
    // It could be read from what was there before.
    if (choosing.get(of)?.isSaving) return
    readings.set(of, { isOn: true })
    const asked = await bot.ask(() => readPublished(of))
    // A refused one may have taken pairs away, and one without an answer may have been saved.
    if (!asked.answer || asked.answer.state === 'saved') await next(() => load(of))
    readings.set(of, {
      isOn: false,
      ...(asked.answer ? { answer: asked.answer } : { failed: notDone(asked) })
    })
  }

  async function keep(): Promise<void> {
    const of = year.value
    const reading = of === undefined ? undefined : readings.get(of)
    const id = reading?.answer?.read
    if (of === undefined || !reading?.answer || reading.isKeeping || typeof id !== 'string') return
    const { answer: before, notKept } = reading
    readings.set(of, { isOn: false, answer: before, isKeeping: true })
    const readBefore = view.value?.reading?.readAt
    await next(async () => {
      const asked = await bot.ask(() => keepPublished(of, id))
      if (asked.answer) {
        // The names' pairs may have been changed since the reading, so the keeping tells its own.
        const { dropped, ...now } = asked.answer
        show(of, now)
        readings.set(of, { isOn: false, answer: { ...before, state: 'saved', read: null, dropped } })
        return
      }
      const found = await load(of)
      const isGone = asked.status === notFound || asked.status === otherVersion
      // Another reading that is there now may be this one, or that of another window.
      const isOther = found !== undefined && found.reading?.readAt !== readBefore
      if (asked.status === undefined ? isOther : isGone && notKept === 'unknown') {
        readings.set(of, { isOn: false, notKept: 'unknown' })
      } else if (isGone) readings.set(of, { isOn: false, notKept: 'gone' })
      else {
        const isUnknown = asked.status === undefined && !found
        const why = isUnknown ? 'unknown' : notDone(asked)
        readings.set(of, { isOn: false, answer: before, notKept: why })
      }
    })
  }

  function dropRead(): void {
    if (year.value === undefined || readings.get(year.value)?.isKeeping) return
    readings.set(year.value, { isOn: false, isDropped: true })
  }

  /**
   * Saves by `ask`, against what is shown; `isDone` tells whether a view has it. What is shown is
   * loaded anew after a refusal with one of the statuses `anew`.
   */
  function save(
    ask: (of: number, now: PublishedView) => Promise<PublishedView>,
    isDone: (found: PublishedView) => boolean,
    anew = [notFound, otherVersion]
  ): Promise<NotSaved | undefined> {
    const of = year.value
    return next(async () => {
      const now = view.value
      if (of === undefined || now?.year !== of) return 'other-year'
      const asked = await bot.ask(() => ask(of, now))
      if (asked.answer) {
        show(of, asked.answer)
        return undefined
      }
      if (asked.status === undefined) {
        // It may have been saved all the same.
        const found = await load(of)
        if (!found) return 'unknown'
        return isDone(found) ? undefined : 'no-answer'
      }
      if (anew.includes(asked.status)) await load(of)
      if (asked.status !== notFound && asked.status !== otherVersion) return notDone(asked)
      return asked.status === notFound ? 'gone' : 'changed'
    })
  }

  function explain(
    findings: PublishedFindingView[],
    reason: string
  ): Promise<NotSaved | undefined> {
    return save(
      (of, now) =>
        putExplained(of, {
          version: now.explainedVersion,
          findings: findings.map(({ key, published, counted }) => ({ key, published, counted })),
          reason
        }),
      (found) => isExplained(found, findings, reason)
    )
  }

  function match(of: PublishedName, ids: string[] | null): Promise<NotSaved | undefined> {
    const { kind, name, direction } = of
    // Those that the person sees now; others may be loaded before its turn.
    const figures = view.value?.figuresVersion ?? ''
    return save(
      (inYear, { names: { version } }) =>
        kind === 'direction'
          ? putDirectionPair(inYear, { version, figures, name, directions: ids })
          : putPair(inYear, { version, figures, name, direction, programmes: ids }),
      (found) => isMatched(found, of, ids),
      // One that cannot be done may be with what the project has no more.
      [notFound, otherVersion, notDoable]
    )
  }

  async function takeFrom(file: string | null): Promise<void> {
    const of = year.value
    if (of === undefined) return
    const mine = { isSaving: true }
    choosing.set(of, mine)
    const problem = await next(() => taken(of, file))
    // Another choice may have been made meanwhile.
    if (choosing.get(of) !== mine) return
    if (problem === undefined) choosing.delete(of)
    else choosing.set(of, { problem })
  }

  /** Why `file` was not taken. */
  async function taken(of: number, file: string | null): Promise<NotDone | 'unknown' | undefined> {
    const asked = await bot.ask(() => putWorkbook(of, file))
    if (asked.answer) {
      show(of, asked.answer)
      return undefined
    }
    if (asked.status !== undefined) return notDone(asked)
    // It may have been saved all the same.
    const found = await load(of)
    if (!found) return 'unknown'
    return found.workbook === file ? undefined : 'no-answer'
  }

  watch(
    year,
    () => {
      view.value = undefined
      refused.value = undefined
    },
    { flush: 'sync' }
  )

  return {
    view,
    refused: readonly(refused),
    readings,
    drafts,
    explaining,
    matching,
    choosing,
    again,
    read,
    keep,
    dropRead,
    explain,
    match,
    takeFrom
  }
}

function notDone({ why }: Asked<unknown>): NotDone {
  return why === undefined ? 'no-answer' : { why }
}

/** Whether `view` has each of `findings` explained with `reason`, or none of them for an empty one. */
function isExplained(
  { explained }: PublishedView,
  findings: PublishedFindingView[],
  reason: string
): boolean {
  return findings.every((one) => {
    const said = explained.find(
      ({ finding: { key, published, counted } }) =>
        key === one.key && published === one.published && counted === one.counted
    )
    return (said?.reason ?? '') === reason
  })
}

/** Whether a person's match of `name` in `view` is with `ids`; for `null`, whether there is none. */
function isMatched({ names }: PublishedView, name: PublishedName, ids: string[] | null): boolean {
  const all = [
    ...names.paired.programmes.map((one) => ({ kind: 'programme' as const, ...one })),
    ...names.paired.directions.map(({ name, directions }) => ({
      kind: 'direction' as const,
      name,
      direction: null,
      programmes: directions
    }))
  ]
  const has = all.find((one) => keyOfName(one) === keyOfName(name))?.programmes
  if (!has || !ids) return !has && !ids
  return has.length === ids.length && ids.every((id) => has.includes(id))
}
