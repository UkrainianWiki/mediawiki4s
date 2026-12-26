<script setup lang="ts">
import { computed } from 'vue'

import { listText } from '../i18n/formats'
import { msg, type MessageKey } from '../i18n/messages'
import { metricText } from './reportTexts'

/** How the people in a table were counted, each way once and with the rows that it is for. */
const props = defineProps<{ figures: CountedFigure[] }>()

export interface CountedFigure {
  metric: string
  /** The name of the row, and what it is a row of. */
  row: string
  level: 'whole' | 'direction' | 'programme' | 'activity'
  /** The id of the way; those of an activity are as they were counted or typed. */
  basis?: string
}

const levels = [
  ['whole', 'basis-whole'],
  ['direction', 'basis-directions'],
  ['programme', 'basis-programmes']
] as const satisfies [CountedFigure['level'], MessageKey][]

const lines = computed(() => {
  const by = (basis: string) => props.figures.filter((one) => one.basis === basis)
  const exact = by('exact')
  const method = by('method')
  const metrics = [...new Set(exact.map(({ metric }) => metric))].map((metric) => {
    const rows = exact.filter((one) => one.metric === metric).map(({ row }) => row)
    return `${metricText(metric)} (${listText(rows)})`
  })
  const names = levels.flatMap(([level, name]) =>
    method.some((one) => one.level === level) ? [msg(name)] : []
  )
  return [
    ...(metrics.length ? [msg('basis-exact', listText(metrics))] : []),
    ...(names.length
      ? [msg(metrics.length ? 'basis-method-others' : 'basis-method', listText(names))]
      : []),
    ...(props.figures.some(({ level }) => level === 'activity') ? [msg('basis-activities')] : [])
  ]
})
</script>

<template>
  <p v-if="lines.length">{{ lines.join(' ') }}</p>
</template>
