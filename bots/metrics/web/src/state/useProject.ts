import { computed, readonly, ref, type InjectionKey, type Ref, type WritableComputedRef } from 'vue'

import { getProject, putSettings } from '../api/client'
import type { ProjectView, Settings } from '../api/types'
import { inTurn, provided, type Asked, type Bot } from './bot'

export interface Project {
  project: Readonly<Ref<ProjectView | undefined>>
  /** The year that the screens are about; none when the project has none. */
  year: WritableComputedRef<number | undefined>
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

export function newProject(bot: Bot): Project {
  const project = ref<ProjectView>()
  const problem = ref<string>()
  const picked = ref<number>()
  const current = ref<number>()
  const next = inTurn()

  const year = computed({
    get: () => current.value,
    set: (chosen) => {
      picked.value = chosen
      current.value = chosen
    }
  })

  function show(view: ProjectView): void {
    project.value = view
    current.value = yearOf(view, picked.value, current.value)
  }

  function reload(): Promise<void> {
    return next(async () => {
      const { answer, why } = await bot.ask(getProject)
      problem.value = why
      if (answer) show(answer)
    })
  }

  function save(settings: Settings): Promise<Asked<ProjectView>> {
    return next(async () => {
      const asked = await bot.ask(() => putSettings(settings))
      if (asked.answer) show(asked.answer)
      return asked
    })
  }

  return { project: readonly(project) as Project['project'], year, problem, reload, save }
}

/**
 * The year to show: the one that a person picked, also after it was not offered for a while; else
 * the one shown, so that it does not change when its own report is made; else the newest without a
 * report, or the newest.
 */
function yearOf(view: ProjectView, picked?: number, current?: number): number | undefined {
  const { years, reports } = view
  return (
    [picked, current].find((one) => one !== undefined && years.includes(one)) ??
    years.findLast((one) => !reports.includes(one)) ??
    years.at(-1)
  )
}
