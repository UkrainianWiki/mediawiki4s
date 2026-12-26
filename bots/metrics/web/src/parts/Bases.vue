<script setup lang="ts">
import { computed } from 'vue'

import { listText } from '../i18n/formats'
import { msg, type MessageKey } from '../i18n/messages'
import { groupText, metricText } from './reportTexts'

/** How the people in a table were counted, each way once and with the rows that it is for. */
const props = defineProps<{ figures: CountedFigure[] }>()

export interface CountedFigure {
  metric: string
  /** The name of the row, and what it is a row of. */
  row: string
  level: 'whole' | 'direction' | 'programme' | 'activity'
  /** The id of the way; those of an activity are as they were counted or typed. */
  basis?: string
  /** Whether the figure is an estimate by coefficients, and not a plain sum. */
  isEstimate?: boolean
}

const levels = [
  ['whole', 'basis-whole'],
  ['direction', 'basis-directions'],
  ['programme', 'basis-programmes']
] as const satisfies [CountedFigure['level'], MessageKey][]

/**
 * The metrics of `figures`, each with its rows in brackets; without them where none of `others` has
 * the metric for a programme, if these are given.
 */
function metricsOf(figures: CountedFigure[], others?: CountedFigure[]): string[] {
  return [...new Set(figures.map(({ metric }) => metric))].map((metric) => {
    const isOfAll = others?.every((one) => one.metric !== metric || one.level !== 'programme')
    if (isOfAll) return metricText(metric)
    const rows = figures.filter((one) => one.metric === metric).map(({ row }) => row)
    return `${metricText(metric)} (${listText(rows)})`
  })
}

const lines = computed(() => {
  const by = (basis: string) => props.figures.filter((one) => one.basis === basis)
  const exact = by('exact')
  const method = by('method').filter(({ isEstimate }) => isEstimate)
  const sums = by('method').filter(({ isEstimate }) => !isEstimate)
  const names = levels.flatMap(([level, name]) =>
    method.some((one) => one.level === level) ? [msg(name)] : []
  )
  const isFirst = !exact.length && !sums.length
  const what = groupText({ kind: 'people', metrics: method.map(({ metric }) => metric) })
  return [
    ...(exact.length ? [msg('basis-exact', listText(metricsOf(exact)))] : []),
    ...(sums.length ? [msg('basis-sums', listText(metricsOf(sums, method)))] : []),
    ...(names.length
      ? [
          isFirst
            ? msg('basis-method', listText(names), what)
            : msg('basis-method-others', listText(names))
        ]
      : []),
    ...(props.figures.some(({ level }) => level === 'activity') ? [msg('basis-activities')] : [])
  ]
})
</script>

<template>
  <p v-if="lines.length">{{ lines.join(' ') }}</p>
</template>
