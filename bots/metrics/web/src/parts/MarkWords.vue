<script setup lang="ts">
import MarkWord from './MarkWord.vue'
import type { markTexts } from './reportTexts'

/** The words of several marks, with a comma after each but the last. */
defineProps<{ marks: (keyof typeof markTexts)[] }>()
</script>

<template>
  <template v-for="(mark, index) in marks" :key="mark">
    {{ index ? ' ' : '' }}<span class="mark-words__one"><mark-word :mark="mark" />{{
      index < marks.length - 1 ? ',' : ''
    }}</span>
  </template>
</template>

<style scoped>
/* A comma never begins a line. */
.mark-words__one {
  white-space: nowrap;
}

.mark-words__one :deep(.cdx-popover) {
  white-space: normal;
}
</style>
