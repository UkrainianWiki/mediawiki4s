import { computed, ref, watch, type Ref } from 'vue'

import type { ReportData } from '../api/types'
import { useCheck } from './useCheck'
import { useDecisions } from './useDecisions'
import { useProject } from './useProject'
import { isGoing, useRun } from './useRun'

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
  const { project, pick } = useProject()
  const { run, start, gone } = useRun()
  const { checked, refused, again: checkFiles } = useCheck()
  const { settled } = useDecisions()

  const notStarted = ref<string>()
  const startedHere = ref<string | null>()
  /** Whether to count with the saved answers, while a person is asked. */
  const asked = ref<{ keep: boolean }>()
  let starting = false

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
    if (starting) return
    starting = true
    notStarted.value = undefined
    try {
      await checkAndCount(keep)
    } finally {
      starting = false
    }
  }

  async function checkAndCount(keep: boolean): Promise<void> {
    const of = year.value
    if (of === undefined) return
    // Counts with what was said just now too; when that was refused, a person sees it first.
    if (!(await settled(of))) return leadTo('#decisions', of)
    if (year.value !== of) return
    if (project.value?.cannotCount !== null) return leadTo('#check', of)
    // Once more when a newer check took the place of this one.
    while (!(await checkFiles())) {
      if (gone.value || year.value !== of) return
    }
    if (year.value !== of) return
    if (refused.value !== undefined || checked.value?.problems.length) return leadTo('#check', of)
    // With the history files, as the first screen offers, when the report cannot tell.
    const history = report.value?.historyAllowed ?? true
    const why = await start(of, keep, history, targetsAgain())
    // Without an answer the count known here is still an earlier one.
    if (why === undefined && !gone.value) startedHere.value = run.value?.startedAt
    const isGoingNow = isGoing(run.value)
    // When one runs already, it is shown instead.
    if (!isGoingNow && year.value === of) notStarted.value = why
    if (isGoingNow) await begun()
  }

  /** Leads to the tab that shows why the year cannot be counted. */
  function leadTo(tab: string, of: number): void {
    pick(of)
    location.hash = tab
  }

  /** The other year whose targets a new count is compared with: the report's, while it has some. */
  function targetsAgain(): number | undefined {
    return checked.value?.targetYears.find((one) => one === targetsOf.value)
  }

  watch(year, () => (notStarted.value = undefined))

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
