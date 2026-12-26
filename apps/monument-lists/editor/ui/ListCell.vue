<script lang="ts">
/** How the editing of a cell ended. */
export type Ending = 'enter' | 'escape' | 'next' | 'previous' | 'leave'
</script>

<script setup lang="ts">
/**
 * A cell of a field: its value with what is to be told about it, or its input. What is typed stays
 * here until the person is done with the cell, since taking it into the page costs much more than
 * a keystroke should.
 */
import { CdxIcon } from '@wikimedia/codex'
import { cdxIconAlert, cdxIconError } from '@wikimedia/codex-icons'
import { computed, ref, watch } from 'vue'

import { useMessages } from '../i18n/messages.ts'
import type { Action } from './actions.ts'
import { labelIn, type Column } from './columns.ts'
import FieldInput from './FieldInput.vue'
import { linked } from './links.ts'
import type { Note } from './notes.ts'
import NoteText from './NoteText.vue'
import QuickFix from './QuickFix.vue'
import { closed } from './several.ts'

const props = defineProps<{
  column: Column
  index: number
  value: string
  changed: boolean
  notes?: Note[]
  /** The lines its value and its warning are given. */
  lines: number
  noteLines: number
  /** Whether the warning stands below the row, and only its mark here. */
  narrow: boolean
  /** Whether it is the one cell of the grid that Tab reaches. */
  active: boolean
  editing: boolean
  /** Whether the row holds other rows where this field is, so that it may not be set. */
  locked?: boolean
  language: string
  /** The language of the wiki's text. */
  lang: string
  /** The ways to mend what the warnings tell of. */
  ask: () => Action[]
}>()
const emit = defineEmits<{
  activate: [index: number]
  edit: [index: number]
  commit: [field: string, value: string]
  done: [index: number, how: Ending]
  go: [key: number]
}>()

const msg = useMessages()

const draft = ref('')
const initial = ref('')
let ended = true
watch(
  () => props.editing,
  editing => {
    if (!editing) return
    draft.value = initial.value = props.value
    ended = false
  },
  { immediate: true }
)

const choiceLabels = computed(() => {
  const { choices, several } = props.column.field
  if (!choices) return ''
  const parts = several === undefined ? [props.value] : props.value.split(several.trim() || several)
  return parts
    .map(part => choices.find(choice => choice.value === part.trim()))
    .flatMap(choice => (choice ? [labelIn(choice.label, props.language)] : []))
    .join('; ')
})
const stops = computed(() => props.notes?.some(note => note.stops) === true)
const fixes = computed(() => props.notes?.some(note => note.fix) === true)
const told = computed(() => props.notes?.map(note => note.text).join(' '))
const flag = computed(() => props.column.field.kind === 'flag')
const written = computed(() =>
  flag.value && props.value !== '' ? [{ text: msg('yes') }] : linked(props.value, props.column.files)
)

/** Set by an entry of the menu that goes on with the editing. */
let more = false

function end(how: Ending): void {
  if (ended) return
  ended = true
  const { several } = props.column.field
  // A separator that nothing was added after is no part of the value.
  if (several !== undefined && draft.value !== initial.value) {
    draft.value = closed(draft.value, several)
  }
  if (how !== 'escape' && draft.value !== initial.value) {
    emit('commit', props.column.field.name, draft.value)
  }
  emit('done', props.index, how)
}

// Heard before the input hears it: a menu of the input would otherwise take Enter for itself.
function keydown(event: KeyboardEvent): void {
  if (!props.editing || event.isComposing) return
  const { key, shiftKey } = event
  const input = event.target as HTMLElement
  if (key !== 'Enter' && key !== 'Tab' && key !== 'Escape') return
  if (key === 'Enter' && shiftKey && input.tagName === 'TEXTAREA') return
  const how: Ending =
    key === 'Escape' ? 'escape' : key === 'Enter' ? 'enter' : shiftKey ? 'previous' : 'next'
  event.preventDefault()
  // An entry counts as chosen only while the menu shows it.
  const highlighted = input.getAttribute('aria-activedescendant')
  const choosing =
    how !== 'escape' &&
    input.getAttribute('aria-expanded') === 'true' &&
    !!highlighted &&
    !!(event.currentTarget as HTMLElement).querySelector(`[id="${highlighted}"]`)
  // The menu takes the choice first, and then the cell is done with. A task, since a browser runs
  // microtasks between one listener of a key and the next.
  if (choosing) {
    more = false
    setTimeout(() => more || end(how))
  }
  else {
    event.stopPropagation()
    end(how)
  }
}

function focusout(event: FocusEvent): void {
  const cell = event.currentTarget as HTMLElement
  const to = event.relatedTarget as Node | null
  if (!props.editing || (to && cell.contains(to))) return
  // Only the input's: what goes from the cell as the editing begins, a menu's entry, tells the same.
  if (!(event.target as Element).closest('.ml-cell__input')) return
  // The window lost the focus, not the input: the person may be fetching what to paste.
  if (to === null && document.activeElement === event.target) return
  end('leave')
}
</script>

<template>
  <div
    class="ml-cell"
    :class="{
      'ml-cell--id': column.id,
      'ml-cell--changed': changed,
      'ml-cell--noted': notes,
      'ml-cell--stops': stops,
      'ml-cell--editing': editing,
      [`ml-cell--${column.field.kind}`]: true
    }"
    role="gridcell"
    :aria-colindex="index + 1"
    :aria-readonly="locked || undefined"
    :data-col="index"
    :tabindex="active && !editing ? 0 : -1"
    :title="editing ? undefined : choiceLabels || undefined"
    @focus="emit('activate', index)"
    @click="editing || emit('edit', index)"
    @keydown.capture="keydown"
    @focusout="focusout"
  >
    <FieldInput
      v-if="editing"
      v-model="draft"
      class="ml-cell__input"
      :field="column.field"
      :initial="initial"
      :language="language"
      :label="column.label"
      :lang="lang"
      @more="more = true"
    />
    <div v-else class="ml-cell__content">
      <span
        class="ml-cell__value"
        :class="{ 'ml-cell__value--two': lines > 1 }"
        :lang="flag ? undefined : lang"
        ><CdxIcon
          v-if="told && narrow"
          :icon="stops ? cdxIconError : cdxIconAlert"
          size="x-small"
        /><template v-for="(piece, at) in written" :key="at"
          ><span v-if="piece.target" class="ml-link" :title="piece.target">{{ piece.text }}</span
          ><template v-else>{{ piece.text }}</template></template
        ></span
      >
      <span v-if="changed" class="ml-hidden">, {{ msg('changed') }}</span>
      <span v-if="told && narrow" class="ml-hidden">{{ told }}</span>
      <span v-else-if="told" class="ml-note" :style="{ '--ml-lines': noteLines }">
        <QuickFix
          v-if="fixes"
          :ask="ask"
          :of="notes"
          :icon="stops ? cdxIconError : cdxIconAlert"
          :manual="() => emit('edit', index)"
          :tabbable="active"
        />
        <CdxIcon v-else :icon="stops ? cdxIconError : cdxIconAlert" size="x-small" />
        <span>
          <NoteText
            v-for="(note, at) in notes"
            :key="at"
            :note="note"
            :tabbable="active"
            @go="emit('go', $event)"
          />
        </span>
      </span>
      <span v-if="choiceLabels" class="ml-cell__label">{{ choiceLabels }}</span>
    </div>
  </div>
</template>
