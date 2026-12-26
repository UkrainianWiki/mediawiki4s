import { ref, watch, type Ref } from 'vue'

import { useCheck } from './useCheck'
import { useDecisions } from './useDecisions'
import { useProject } from './useProject'
import { isGoing, useRun } from './useRun'

/** How a count is done. */
export interface Settings {
  keep: boolean
  history: boolean
  /** The other year whose targets the count is compared with, when the file has some. */
  targetsOf?: number
}

export interface Start {
  /**
   * Starts a count of the year, once what was said on its accounts is saved and its files have no
   * problem; else a person is led to where that is told. Nothing is started when another year is
   * chosen meanwhile. Gives whether the bot answered the start, and nothing when none was asked for.
   */
  startCount(settings: Settings): Promise<boolean | undefined>
  /** Why the last did not start, when the bot said so. */
  notStarted: Ref<string | undefined>
}

/** The one way in which every screen starts a count of its `year`. */
export function useStart(year: Readonly<Ref<number | undefined>>): Start {
  const { project, pick } = useProject()
  const { run, start, gone } = useRun()
  const { checked, refused, again: checkFiles } = useCheck()
  const { settled, whileHeld } = useDecisions()

  const notStarted = ref<string>()
  let starting = false

  async function startCount(settings: Settings): Promise<boolean | undefined> {
    if (starting) return undefined
    starting = true
    notStarted.value = undefined
    try {
      return await checkAndStart(settings)
    } finally {
      starting = false
    }
  }

  async function checkAndStart(settings: Settings): Promise<boolean | undefined> {
    const of = year.value
    if (of === undefined) return undefined
    const isLeft = (): boolean => year.value !== of
    // What was said belongs to the count; when it was refused, a person sees that first.
    const isSaved = await settled(of)
    if (isLeft()) return undefined
    if (!isSaved) return leadTo('#decisions', of)
    if (project.value?.cannotCount !== null) return leadTo('#check', of)
    // Once more when a newer check took the place of this one.
    while (!(await checkFiles())) {
      if (gone.value || isLeft()) return undefined
    }
    if (isLeft()) return undefined
    if (refused.value !== undefined || checked.value?.problems.length) return leadTo('#check', of)
    let isAnswered: boolean | undefined
    // More may have been said while the files were checked.
    const isHeld = await whileHeld(of, async () => {
      if (isLeft()) return
      const { keep, history, targetsOf } = settings
      const targets = checked.value?.targetYears.find((one) => one === targetsOf)
      const why = await start(of, keep, history, targets)
      isAnswered = why === undefined && !gone.value
      // When one runs already, it is shown instead.
      if (!isGoing(run.value) && !isLeft()) notStarted.value = why
    })
    return isHeld || isLeft() ? isAnswered : leadTo('#decisions', of)
  }

  /** Leads to the tab that shows why the year cannot be counted. */
  function leadTo(tab: string, of: number): undefined {
    pick(of)
    location.hash = tab
    return undefined
  }

  watch(year, () => (notStarted.value = undefined))

  return { startCount, notStarted }
}
