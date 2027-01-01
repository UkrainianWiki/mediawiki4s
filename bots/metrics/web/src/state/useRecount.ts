import { computed, ref, type Ref } from 'vue'

import type { ReportData } from '../api/types'
import { isGoing, useRun } from './useRun'
import { useStart } from './useStart'

export interface Recount {
  /** The other year whose targets the report is compared with, if any. */
  targetsOf: Readonly<Ref<number | undefined>>
  /**
   * Counts the year again as before, when the first screen would let it: without kept answers, or
   * with them, so that only what is missing is asked of the wikis. A person is asked first when a
   * report that is not saved would be lost.
   */
  recountAsked(keep: boolean): void
  /** Whether a person is being asked that, and what follows a yes and a no. */
  asksToDrop: Readonly<Ref<boolean>>
  dropAndCount(): Promise<void>
  keepHeld(): void
  /** Why the last did not start, when the bot said so. */
  notStarted: Readonly<Ref<string | undefined>>
  /** When the last count that was started here began. */
  startedHere: Readonly<Ref<string | null | undefined>>
}

/**
 * The count of `year` anew with the settings that its `report` was counted with. `begun` is called
 * once a count goes on, as the button that asked for it goes.
 */
export function useRecount(
  year: Readonly<Ref<number | undefined>>,
  report: Readonly<Ref<ReportData | undefined>>,
  begun: () => Promise<void>
): Recount {
  const { run } = useRun()
  const { startCount, notStarted } = useStart(year)

  const startedHere = ref<string | null>()
  /** Whether to count with the saved answers, while a person is asked. */
  const asked = ref<{ keep: boolean }>()

  const targetsOf = computed(() => {
    const of = report.value?.whole?.targets[0]?.year ?? undefined
    return of === report.value?.year ? undefined : of
  })

  function recountAsked(keep: boolean): void {
    if (run.value?.held) asked.value = { keep }
    else void recount(keep)
  }

  async function dropAndCount(): Promise<void> {
    const { keep } = asked.value ?? { keep: false }
    asked.value = undefined
    await recount(keep)
  }

  async function recount(keep: boolean): Promise<void> {
    const isAnswered = await startCount({
      keep,
      // With the history files, as the first screen offers, when the report cannot tell.
      history: report.value?.historyAllowed ?? true,
      targetsOf: targetsOf.value
    })
    if (isAnswered === undefined) return
    // Without an answer the count known here is still an earlier one.
    if (isAnswered) startedHere.value = run.value?.startedAt
    if (isGoing(run.value)) await begun()
  }

  return {
    targetsOf,
    recountAsked,
    asksToDrop: computed(() => asked.value !== undefined),
    dropAndCount,
    keepHeld: () => (asked.value = undefined),
    notStarted,
    startedHere
  }
}
