import { reactive, readonly, ref, shallowRef, watch, type InjectionKey, type Ref } from 'vue'

import {
  getPublished,
  keepPublished,
  putExplained,
  putWorkbook,
  readPublished
} from '../api/client'
import type { PublishedFindingView, PublishedView, ReadAnswer } from '../api/types'
import { inTurn, provided, type Asked, type Bot } from './bot'

const notFound = 404
const otherVersion = 412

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
  /** Why what was read was not kept: `gone` when the bot does not have it any more. */
  notKept?: 'gone' | NotDone
  /** Whether a person left the figures as they were. */
  isDropped?: boolean
}

/**
 * Why an explanation was not saved: the file was changed, or the figures were. With `unknown` it
 * may have been saved, since the bot answered neither to it nor to what it has now.
 */
export type NotExplained = 'changed' | 'gone' | 'unknown' | NotDone

export interface Published {
  /** What the project has of the published report of the year; none before it is read. */
  view: Readonly<Ref<PublishedView | undefined>>
  /** Why it could not be read. */
  refused: Readonly<Ref<string | undefined>>
  /** The readings by their years. One goes on while another year or another tab is shown. */
  readings: ReadonlyMap<number, Reading>
  /** What a person typed as a reason and did not save, by the year and the card. */
  drafts: Map<string, string>
  /** Asks again what the project has; what is shown stays until the answer is there. */
  again(): Promise<void>
  /** Reads the published report, which may take minutes. */
  read(): Promise<void>
  /** Keeps what was read, though it changes what a person did. */
  keep(): Promise<void>
  dropRead(): void
  /** Explains all of `findings` with one reason, or none; an empty one takes that back. */
  explain(findings: PublishedFindingView[], reason: string): Promise<NotExplained | undefined>
  /** Takes the sheets from `file` from now on, or from the web without one. */
  takeFrom(file: string | null): Promise<NotDone | undefined>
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
    readings.set(of, { isOn: true })
    const asked = await bot.ask(() => readPublished(of))
    // A refused one too may have taken pairs away.
    if (asked.answer?.state === 'saved' || asked.why !== undefined) await next(() => load(of))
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
    const { answer: before } = reading
    readings.set(of, { isOn: false, answer: before, isKeeping: true })
    await next(async () => {
      const asked = await bot.ask(() => keepPublished(of, id))
      if (asked.answer) {
        // The names' pairs may have been changed since the reading, so the keeping tells its own.
        const { dropped, ...now } = asked.answer
        show(of, now)
        readings.set(of, { isOn: false, answer: { ...before, state: 'saved', read: null, dropped } })
        return
      }
      await load(of)
      const isGone = asked.status === notFound || asked.status === otherVersion
      readings.set(
        of,
        isGone
          ? { isOn: false, notKept: 'gone' }
          : { isOn: false, answer: before, notKept: notDone(asked) }
      )
    })
  }

  function dropRead(): void {
    if (year.value === undefined || readings.get(year.value)?.isKeeping) return
    readings.set(year.value, { isOn: false, isDropped: true })
  }

  function explain(
    findings: PublishedFindingView[],
    reason: string
  ): Promise<NotExplained | undefined> {
    const of = year.value
    return next(async () => {
      const now = view.value
      if (of === undefined || now?.year !== of) return 'gone'
      const asked = await bot.ask(() =>
        putExplained(of, {
          version: now.explainedVersion,
          findings: findings.map(({ key, published, counted }) => ({ key, published, counted })),
          reason
        })
      )
      if (asked.answer) {
        show(of, asked.answer)
        return undefined
      }
      if (asked.status === undefined) {
        // It may have been saved all the same.
        const found = await load(of)
        if (!found) return 'unknown'
        return isExplained(found, findings, reason) ? undefined : 'no-answer'
      }
      if (asked.status !== notFound && asked.status !== otherVersion) return notDone(asked)
      await load(of)
      return asked.status === notFound ? 'gone' : 'changed'
    })
  }

  function takeFrom(file: string | null): Promise<NotDone | undefined> {
    const of = year.value
    return next(async () => {
      if (of === undefined) return undefined
      const asked = await bot.ask(() => putWorkbook(of, file))
      if (asked.answer) show(of, asked.answer)
      return asked.answer ? undefined : notDone(asked)
    })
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
    again,
    read,
    keep,
    dropRead,
    explain,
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
