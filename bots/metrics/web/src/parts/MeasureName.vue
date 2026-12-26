<script setup lang="ts">
import { computed } from 'vue'

import MeasureInfo from './MeasureInfo.vue'
import { metricText } from './reportTexts'

/** The name of a measure where it heads figures, with the button that opens what it is. */
const props = defineProps<{ metric: string }>()

const name = computed(() => metricText(props.metric))
/** The last word, by which the button stays when the name takes several lines. */
const last = computed(() => name.value.split(' ').at(-1) ?? '')
const before = computed(() => name.value.slice(0, name.value.length - last.value.length))
</script>

<template>
  {{ before }}<span class="measure-name__end">{{ last }}<measure-info :metric="metric" /></span>
</template>

<style scoped>
.measure-name__end {
  white-space: nowrap;
}
</style>
