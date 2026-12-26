<script setup lang="ts">
/**
 * What is wrong at a field of the form or in a short entry, each warning on a line of its own, the
 * first that has a way to mend it with the sign that opens the ways.
 */
import { CdxIcon } from '@wikimedia/codex'
import { cdxIconAlert, cdxIconError } from '@wikimedia/codex-icons'
import { computed } from 'vue'

import type { Action } from './actions.ts'
import type { Note } from './notes.ts'
import NoteText from './NoteText.vue'
import QuickFix from './QuickFix.vue'

const props = defineProps<{
  notes?: readonly Note[]
  /** The ways to mend what is told. */
  ask?: () => Action[]
  manual?: () => void
}>()
const emit = defineEmits<{ go: [key: number] }>()

const mending = computed(() => (props.ask ? (props.notes?.findIndex(note => note.fix) ?? -1) : -1))
const icon = (note: Note) => (note.stops ? cdxIconError : cdxIconAlert)
</script>

<template>
  <p
    v-for="(note, at) in notes"
    :key="at"
    class="ml-note"
    :class="{ 'ml-note--stops': note.stops }"
  >
    <QuickFix
      v-if="at === mending"
      :ask="ask!"
      :of="note"
      :manual="manual"
      :icon="icon(note)"
    />
    <CdxIcon v-else :icon="icon(note)" size="x-small" />
    <span><NoteText :note="note" tabbable @go="emit('go', $event)" /></span>
  </p>
</template>
