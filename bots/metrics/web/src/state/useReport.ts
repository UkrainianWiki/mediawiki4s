import { readonly, ref, shallowRef, watch, type Ref } from 'vue'

import { getReport } from '../api/client'
import type { ReportView } from '../api/types'
import { botKey, provided } from './bot'

const notFound = 404

export interface Report {
  /** The report of this year; none before it is read and when there is none. */
  view: Readonly<Ref<ReportView | undefined>>
  /** Whether the year has no report. */
  missing: Readonly<Ref<boolean>>
  /** Why the report could not be read. */
  refused: Readonly<Ref<string | undefined>>
  /** Reads it again; what is shown stays until the answer is there. */
  again(): Promise<void>
}

/** The report of `year`. When it was asked for again, the answer to an older question is dropped. */
export function useReport(year: Readonly<Ref<number | undefined>>): Report {
  const { ask, gone } = provided(botKey)
  const view = shallowRef<ReportView>()
  const missing = ref(false)
  const refused = ref<string>()
  let latest = 0

  async function again(): Promise<void> {
    const mine = ++latest
    const of = year.value
    if (of === undefined) return
    const { answer, why, status } = await ask(() => getReport(of))
    if (mine !== latest || (answer === undefined && why === undefined)) return
    view.value = answer
    missing.value = status === notFound
    refused.value = missing.value ? undefined : why
  }

  watch(
    year,
    () => {
      view.value = undefined
      missing.value = false
      refused.value = undefined
      void again()
    },
    { immediate: true }
  )
  watch(gone, (isGone) => {
    if (!isGone && !view.value) void again()
  })

  return { view, missing: readonly(missing), refused: readonly(refused), again }
}
