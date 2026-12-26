<script setup lang="ts">
/** The words of a warning, with the row it names as a button that goes there. */
import { computed } from 'vue'

import type { Note } from './notes.ts'

const props = defineProps<{ note: Note; tabbable?: boolean }>()
const emit = defineEmits<{ go: [key: number] }>()

const parts = computed(() => {
  const { text, link } = props.note
  const at = link ? text.indexOf(link.label) : -1
  if (at < 0) return { before: text }
  return { before: text.slice(0, at), link, after: text.slice(at + link!.label.length) }
})
</script>

<template>
  {{ parts.before }}<template v-if="parts.link"
    ><button
      type="button"
      class="ml-goto"
      :tabindex="tabbable ? 0 : -1"
      @click.stop="emit('go', parts.link.key)"
    >
      {{ parts.link.label }}</button
    >{{ parts.after }}</template
  >
</template>
