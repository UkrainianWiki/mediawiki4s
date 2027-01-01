import {
  computed,
  readonly,
  ref,
  watch,
  type InjectionKey,
  type Ref,
  type WritableComputedRef
} from 'vue'

import { getProject, putSettings } from '../api/client'
import type { ProjectView, RunView, Settings } from '../api/types'
import { inTurn, provided, type Asked, type Bot } from './bot'
import { isGoing } from './useRun'

export interface Project {
  project: Readonly<Ref<ProjectView | undefined>>
  /**
   * The year that the screen is about; none when the project has none. One that a person picks is
   * that of all screens; before, the first opens on its own, and the results and the decisions on
   * theirs.
   */
  year: WritableComputedRef<number | undefined>
  /** The year of the results and of the decisions, also while the first screen is open. */
  reportYear: Readonly<Ref<number | undefined>>
  /** Makes `year` that of all screens, as when a person picks it. */
  pick(year: number | undefined): void
  /** Why the project could not be read the last time, when the bot said so. */
  problem: Readonly<Ref<string | undefined>>
  reload(): Promise<void>
  /** Saves the settings; its `why` tells why they were not. */
  save(settings: Settings): Promise<Asked<ProjectView>>
}

export const projectKey: InjectionKey<Project> = Symbol('project')

/** The project of the page, one for all screens. */
export function useProject(): Project {
  return provided(projectKey)
}

/** What the year of a screen depends on beside the project. */
export interface Seen {
  /** Whether the results or the decisions are open, and not the first screen. */
  isResults: Readonly<Ref<boolean>>
  /** The last count. */
  run: Readonly<Ref<RunView | undefined>>
}

export function newProject(bot: Bot, { isResults, run }: Seen): Project {
  const project = ref<ProjectView>()
  const problem = ref<string>()
  const picked = ref<number>()
  /** The year that each screen shows, so that it does not change when its own report is made. */
  const ofCheck = ref<number>()
  const ofResults = ref<number>()
  const next = inTurn()

  const year = computed({
    get: () => {
      if (!project.value) return undefined
      const { years } = project.value
      const shown = isResults.value ? ofResults.value : ofCheck.value
      return (
        [picked.value, shown].find((one) => one !== undefined && years.includes(one)) ??
        (isResults.value ? yearOfResults(project.value, run.value) : yearToCount(project.value))
      )
    },
    set: pick
  })

  function pick(chosen: number | undefined): void {
    picked.value = chosen
  }

  const reportYear = computed(() => {
    if (isResults.value) return year.value
    if (!project.value) return undefined
    const { years } = project.value
    const { value } = picked
    if (value !== undefined && years.includes(value)) return value
    return yearOfResults(project.value, run.value)
  })

  // The results look anew each time they are opened.
  watch(isResults, () => (ofResults.value = undefined), { flush: 'sync' })
  watch(
    [project, isResults, run],
    () => {
      if (!isResults.value) ofCheck.value = year.value
      // Before the count is known its year is not.
      else if (run.value) ofResults.value = year.value
    },
    { flush: 'sync' }
  )

  function reload(): Promise<void> {
    return next(async () => {
      const { answer, why } = await bot.ask(getProject)
      problem.value = why
      if (answer) project.value = answer
    })
  }

  function save(settings: Settings): Promise<Asked<ProjectView>> {
    return next(async () => {
      const asked = await bot.ask(() => putSettings(settings))
      if (asked.answer) project.value = asked.answer
      return asked
    })
  }

  return {
    project: readonly(project) as Project['project'],
    year,
    reportYear,
    pick,
    problem,
    reload,
    save
  }
}

/** The year on which the first screen opens: the newest without a report, or the newest. */
function yearToCount({ years, reports }: ProjectView): number | undefined {
  return years.findLast((one) => !reports.includes(one)) ?? years.at(-1)
}

/**
 * That on which the results and the decisions open: the year of a count that runs or whose report is not saved, else
 * the newest that has something to show, or the newest.
 */
function yearOfResults({ years, reports }: ProjectView, run?: RunView): number | undefined {
  const ofRun = run && years.find((one) => one === run.year)
  if (ofRun !== undefined && run && (isGoing(run) || run.held !== null)) return ofRun
  // Its report may be there before the project tells of it.
  const counted = run?.written ? run.year : null
  return years.findLast((one) => reports.includes(one) || one === counted) ?? years.at(-1)
}
