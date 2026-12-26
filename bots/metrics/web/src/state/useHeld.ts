import { computed, ref, shallowRef, watch, type Ref } from 'vue'

import { getHeldReport } from '../api/client'
import type { HeldReportView } from '../api/types'
import { botKey, provided } from './bot'
import { isGoing, useRun } from './useRun'

export interface Held {
  /** The report of the last count, while the bot holds it in memory and it is that of the year. */
  view: Readonly<Ref<HeldReportView | undefined>>
  /** Why it could not be read, when the bot said so. */
  refused: Readonly<Ref<string | undefined>>
}

export function useHeld(year: Readonly<Ref<number | undefined>>): Held {
  const { ask, gone } = provided(botKey)
  const { run } = useRun()
  const view = shallowRef<HeldReportView>()
  const refused = ref<string>()

  /** The count whose report is held, told from any other by when it began. */
  const of = computed(() => {
    const { value } = run
    const isHeld = value && value.held !== null && value.year === year.value && !isGoing(value)
    return isHeld ? value.startedAt : undefined
  })

  watch(
    of,
    () => {
      view.value = undefined
      refused.value = undefined
    },
    { flush: 'sync' }
  )
  watch(
    [of, gone],
    async ([count, isGone]) => {
      if (count === undefined || isGone || view.value) return
      const { answer, why } = await ask(getHeldReport)
      if (of.value !== count) return
      view.value = answer
      refused.value = why
    },
    { immediate: true }
  )

  return { view, refused }
}
