import { computed, shallowRef, watch, type Ref } from 'vue'

import { getLiveReport } from '../api/client'
import type { LiveReportView } from '../api/types'
import { botKey, provided } from './bot'
import { isGoing, useRun } from './useRun'

/**
 * The report of what the count that runs has counted so far, while that count is of `year`. It is
 * asked for when the count tells of another one, never by a timer.
 */
export function useLive(
  year: Readonly<Ref<number | undefined>>
): Readonly<Ref<LiveReportView | undefined>> {
  const { ask, gone } = provided(botKey)
  const { run } = useRun()
  const view = shallowRef<LiveReportView>()

  /** The count that has such a report, told from any other by when it began. */
  const of = computed(() => {
    const { value } = run
    const isLive = value && value.live !== null && value.year === year.value && isGoing(value)
    return isLive ? (value.startedAt ?? undefined) : undefined
  })
  const number = computed(() => (of.value === undefined ? undefined : run.value?.live))

  watch(of, () => (view.value = undefined), { flush: 'sync' })
  watch(
    [of, number, gone],
    async ([count, latest, isGone]) => {
      if (count === undefined || isGone || latest === view.value?.number) return
      const { answer } = await ask(getLiveReport)
      // The last one stays when there is no answer, and an older one never takes its place.
      if (!answer || of.value !== count || answer.number < (view.value?.number ?? 0)) return
      view.value = answer
    },
    { immediate: true }
  )

  return view
}
