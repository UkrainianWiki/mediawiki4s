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
import { CdxButton, CdxIcon } from '@wikimedia/codex'
import { cdxIconImageAdd } from '@wikimedia/codex-icons'
import { computed, onBeforeUnmount, ref, watch } from 'vue'

import { useMessages } from '../i18n/messages.ts'
import type { Action } from './actions.ts'
import { choicesIn } from './columns.ts'
import type { Column } from '../fields.ts'
import { chooses, settled } from './drafting.ts'
import FieldInput from './FieldInput.vue'
import { linked } from '../links.ts'
import type { Note } from './notes.ts'
import NoteText from './NoteText.vue'
import { noteIcon } from './noteIcon.ts'
import QuickFix from './QuickFix.vue'
import Thumb from './Thumb.vue'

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
  /** Whether its photo can be searched for. */
  finds?: boolean
  /** The id of the row's monument, by which photos are found. */
  id?: string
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
  told: [text: string]
}>()

const msg = useMessages()

const draft = ref('')
const initial = ref('')
/** Whether the cell is opened for its search, which is then made at once. */
const seek = ref(false)
/** Whether the search has listed photos. */
const found = ref(false)
function find(): void {
  seek.value = true
  emit('edit', props.index)
}
let ended = true
/** The column as the editing began: what was typed is of its field, whatever the cell is now. */
let edited = props.column
/** Whether something was told of a value typed in the cell since it was opened. */
let toldOf = false
function tellOf(text: string): void {
  toldOf = true
  emit('told', text)
}

// Heard only while the cell is edited: the table has hundreds of cells.
const leaving = (): void => end('leave')
const unheard = (): void => window.removeEventListener('pagehide', leaving)
// The cell may go while it is edited, as when the editor is removed or its layout changes.
onBeforeUnmount(() => {
  end('leave')
  unheard()
})
watch(
  () => props.editing,
  editing => {
    if (!editing) {
      // Closed without the cell having been left or ended: what was typed is taken all the same.
      // Escape and a picked file have ended it, so that this takes nothing after them.
      end('leave')
      seek.value = found.value = false
      return unheard()
    }
    edited = props.column
    draft.value = initial.value = props.value
    ended = toldOf = false
    window.addEventListener('pagehide', leaving)
  },
  { immediate: true }
)

const choiceLabels = computed(() =>
  choicesIn(props.column.field, props.value, props.language)
    .map(choice => choice.label)
    .join('; ')
)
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
  // A value that was not typed in is left as it is, whatever it holds.
  if (how !== 'escape' && draft.value !== initial.value) {
    const { field, files } = edited
    const { value, told } = settled(msg, field, draft.value, files)
    if (value !== initial.value) emit('commit', field.name, value)
    if (told) tellOf(told)
  }
  // What was said of a value goes with it.
  if (how === 'escape' && toldOf) emit('told', '')
  emit('done', props.index, how)
}

/** What of an input the keys go through before they leave the cell. */
const stopsOfInput =
  '.ml-cell__input :is(input, textarea, .ml-photo__search, .ml-found button):not(:disabled)'

/** Whether Tab leads to another of them, which the browser does. */
function staysIn(cell: HTMLElement, from: HTMLElement, back: boolean): boolean {
  const all = [...cell.querySelectorAll<HTMLElement>(stopsOfInput)]
  const at = all.indexOf(from)
  return at >= 0 && all[at + (back ? -1 : 1)] !== undefined
}

// Heard before the input hears it: a menu of the input would otherwise take Enter for itself.
function keydown(event: KeyboardEvent): void {
  if (!props.editing || event.isComposing) return
  const { key, shiftKey } = event
  const input = event.target as HTMLElement
  if (key !== 'Enter' && key !== 'Tab' && key !== 'Escape') return
  if (key === 'Enter' && shiftKey && input.tagName === 'TEXTAREA') return
  // The search and its results are pressed by Enter, and gone through by Tab.
  if (key === 'Enter' && input.tagName === 'BUTTON') return
  if (key === 'Tab' && staysIn(event.currentTarget as HTMLElement, input, shiftKey)) return
  const how: Ending =
    key === 'Escape' ? 'escape' : key === 'Enter' ? 'enter' : shiftKey ? 'previous' : 'next'
  event.preventDefault()
  const choosing = chooses(event, event.currentTarget as HTMLElement)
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

// A click on no control would take the caret out of the input, and Space would then scroll the
// page.
function mousedown(event: MouseEvent): void {
  if (!props.editing) return
  const on = event.target as HTMLElement
  if (on.closest('input, textarea, button:not(:disabled), label, a, [role="option"]')) return
  event.preventDefault()
}

function focusout(event: FocusEvent): void {
  const cell = event.currentTarget as HTMLElement
  const to = event.relatedTarget as Node | null
  if (!props.editing || (to && cell.contains(to))) return
  // Only the input's, or the cell's own, which has the focus after a click on what takes none:
  // what goes from the cell as the editing begins, a menu's entry, tells the same.
  if (event.target !== cell && !(event.target as Element).closest('.ml-cell__input')) return
  // The focus still stands in the cell: it is the window that lost it, as when the person goes to
  // fetch what to paste.
  if (to === null && cell.contains(document.activeElement)) return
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
      // A field of numbers is not the column of the rows' own numbers.
      [`ml-cell--${column.field.kind === 'number' ? 'digits' : column.field.kind}`]: true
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
    @mousedown="mousedown"
  >
    <FieldInput
      v-if="editing"
      v-model="draft"
      class="ml-cell__input"
      :class="{ 'ml-cell__input--search': finds, 'ml-cell__input--found': found }"
      :field="column.field"
      :initial="initial"
      :language="language"
      :label="column.label"
      :lang="lang"
      :finds="finds"
      :seek="seek"
      :id="id"
      @click.stop
      @more="more = true"
      @chosen="end('enter')"
      @told="tellOf"
      @found="found = $event"
    />
    <div v-else class="ml-cell__content" :class="{ 'ml-cell__content--two': lines > 1 }">
      <Thumb v-if="column.field.kind === 'photo' && value" :name="value" />
      <!-- A Tab stop with its cell alone, as the sign of a warning is. -->
      <CdxButton
        v-if="finds && !value"
        class="ml-cell__find"
        weight="quiet"
        :tabindex="active ? 0 : -1"
        :aria-label="msg(id ? 'photo-search' : 'photo-no-id')"
        :title="msg(id ? 'photo-search' : 'photo-no-id')"
        @click.stop="find"
      >
        <CdxIcon :icon="cdxIconImageAdd" size="small" />
      </CdxButton>
      <span
        class="ml-cell__value"
        :class="{ 'ml-cell__value--two': lines > 1 }"
        :lang="flag ? undefined : lang"
        ><CdxIcon
          v-if="told && narrow"
          :icon="noteIcon(notes ?? [])"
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
          :icon="noteIcon(notes ?? [])"
          :manual="() => emit('edit', index)"
          :tabbable="active"
        />
        <CdxIcon v-else :icon="noteIcon(notes ?? [])" size="x-small" />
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
