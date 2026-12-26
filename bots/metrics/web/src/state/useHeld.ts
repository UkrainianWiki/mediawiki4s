import { computed, shallowRef, watch, type Ref } from 'vue'

import { getHeldReport } from '../api/client'
import type { HeldReportView } from '../api/types'
import { botKey, provided } from './bot'
import { isGoing, useRun } from './useRun'

/** The report of the last count, while the bot holds it in memory and it is that of `year`. */
export function useHeld(
  year: Readonly<Ref<number | undefined>>
): Readonly<Ref<HeldReportView | undefined>> {
  const { ask } = provided(botKey)
  const { run } = useRun()
  const view = shallowRef<HeldReportView>()

  /** The count whose report is held, told from any other by when it began. */
  const of = computed(() => {
    const { value } = run
    const isHeld = value && value.held !== null && value.year === year.value && !isGoing(value)
    return isHeld ? value.startedAt : undefined
  })

  watch(
    of,
    async (count) => {
      view.value = undefined
      if (count === undefined) return
      const { answer } = await ask(getHeldReport)
      if (of.value === count) view.value = answer
    },
    { immediate: true }
  )

  return view
}
