<script setup lang="ts">
import { computed } from 'vue'

import type { Mark } from '../api/types'
import MarkWord from './MarkWord.vue'
import { wordsOf } from './reportTexts'

/** The words of several marks, with a comma after each but the last. */
const props = defineProps<{ marks: (Mark | 'not-known')[] }>()

const words = computed(() => wordsOf(props.marks))
</script>

<template>
  <template v-for="(mark, index) in words" :key="mark">
    {{ index ? ' ' : '' }}<span class="mark-words__one"><mark-word :mark="mark" />{{
      index < words.length - 1 ? ',' : ''
    }}</span>
  </template>
</template>

<style scoped>
/* A comma never begins a line. */
.mark-words__one {
  white-space: nowrap;
}
</style>
