<script setup lang="ts">
import type { FigureData } from '../api/types'
import FigureText from './Figure.vue'

/** A cell for each of `metrics`, empty for one that `figures` lacks. */
const props = defineProps<{ metrics: string[]; figures: FigureData[] }>()

function figureOf(metric: string): FigureData | undefined {
  return props.figures.find((figure) => figure.metric === metric)
}
</script>

<template>
  <td v-for="metric in metrics" :key="metric">
    <figure-text v-if="figureOf(metric)" :figure="figureOf(metric)!" />
  </td>
</template>
