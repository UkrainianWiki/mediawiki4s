<script setup lang="ts">
import { computed } from 'vue'

import type { FigureData } from '../api/types'
import { numberText } from '../i18n/formats'
import MarkWord from './MarkWord.vue'
import MarkWords from './MarkWords.vue'
import { isBound } from './reportTexts'

/** A number of a report with its marks, each a word that opens what it means. */
const props = defineProps<{ figure: FigureData }>()

const before = computed(() => props.figure.marks.filter(isBound))
const after = computed(() => props.figure.marks.filter((mark) => !isBound(mark)))
</script>

<template>
  <span class="figure">
    <template v-for="mark in before" :key="mark"><mark-word :mark="mark" />{{ ' ' }}</template>
    <mark-words v-if="figure.value === null" :marks="['not-known', ...after]" />
    <template v-else>
      <span class="figure__number">{{ numberText(figure.value) }}</span>
      {{ ' ' }}<mark-words :marks="after" />
    </template>
  </span>
</template>

<style scoped>
.figure__number {
  white-space: nowrap;
}
</style>
