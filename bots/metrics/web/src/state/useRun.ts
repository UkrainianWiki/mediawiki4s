import { onScopeDispose, readonly, ref, watch, type InjectionKey, type Ref } from 'vue'

import { getRun, startRun, stopRun } from '../api/client'
import type { RunState, RunView } from '../api/types'
import { inTurn, provided, type Bot } from './bot'

const aSecond = 1000

/** The states in which a count goes on. */
const going: readonly RunState[] = ['counting', 'stopping', 'writing']

export function isGoing(run: RunView | undefined): boolean {
  return run !== undefined && going.includes(run.state)
}

export interface Run {
  /** The last count of the bot, asked for each second while it goes on. */
  run: Readonly<Ref<RunView | undefined>>
  /**
   * Starts a count, compared with the targets of the year `targetsOf` or, without one, with its
   * own; gives why it did not start, when the bot said so.
   */
  start(
    year: number,
    keep: boolean,
    history: boolean,
    targetsOf?: number
  ): Promise<string | undefined>
  stop(): Promise<void>
  /** Asks for the count now, and each second from then on when one goes on. */
  refresh(): Promise<void>
  /** Whether no bot answered the last request. */
  gone: Readonly<Ref<boolean>>
}

export const runKey: InjectionKey<Run> = Symbol('run')

/** The count of the bot, one for all screens. */
export function useRun(): Run {
  return provided(runKey)
}

export function newRun(bot: Bot): Run {
  const run = ref<RunView>()
  const next = inTurn()
  let timer: ReturnType<typeof setTimeout> | undefined
  let closed = false

  function take(request: () => Promise<RunView>): Promise<string | undefined> {
    return next(async () => {
      clearTimeout(timer)
      const { answer, why } = await bot.ask(request)
      if (answer) run.value = answer
      const answered = answer !== undefined || why !== undefined
      if (answered && !closed && isGoing(run.value)) {
        timer = setTimeout(() => void refresh(), aSecond)
      }
      return why
    })
  }

  async function refresh(): Promise<void> {
    await take(getRun)
  }

  async function start(
    year: number,
    keep: boolean,
    history: boolean,
    targetsOf?: number
  ): Promise<string | undefined> {
    const why = await take(() => startRun(year, keep, history, targetsOf))
    // Another tab of the browser may have started one.
    if (why !== undefined) await refresh()
    return why
  }

  async function stop(): Promise<void> {
    // It is refused only when the count has ended or is being written, which its state then says.
    const why = await take(stopRun)
    if (why !== undefined) await refresh()
  }

  // Any request may be the one that finds the bot again, and the count was asked about no more. At
  // once, as `gone` may turn twice before the page is drawn.
  watch(
    bot.gone,
    (gone) => {
      if (!gone) void refresh()
    },
    { flush: 'sync' }
  )

  onScopeDispose(() => {
    closed = true
    clearTimeout(timer)
  })

  return { run: readonly(run) as Run['run'], start, stop, refresh, gone: bot.gone }
}
