<script setup lang="ts">
/**
 * A field of the form: its label, its input and what is wrong with it. The value is taken when the
 * field is left or by Enter; Escape leaves it as it was.
 */
import { onBeforeUnmount, ref, useTemplateRef } from 'vue'

import type { Field } from '../../config/lists.ts'
import { useMessages } from '../i18n/messages.ts'
import { useEditor } from './context.ts'
import { chooses, settled, useDraft, useLeaving } from './drafting.ts'
import FieldInput from './FieldInput.vue'
import ReferenceInput from './inputs/ReferenceInput.vue'
import type { Action } from './actions.ts'
import FieldNotes from './FieldNotes.vue'
import type { Note } from './notes.ts'

const props = defineProps<{
  field: Field
  label: string
  value: string
  changed: boolean
  notes?: Note[]
  /** The ways to mend what the notes tell of. */
  ask?: () => Action[]
  /** Whether the row holds other rows where this field is, so that it takes no input. */
  locked?: boolean
  language: string
  /** The language of the wiki's text. */
  lang: string
  /** The id of the monument of the row. */
  id?: string
  disabled?: boolean
}>()
const emit = defineEmits<{
  commit: [value: string]
  go: [key: number]
}>()

const msg = useMessages()
const { config } = useEditor()
const { draft, initial, restore } = useDraft(() => props.value)
const root = useTemplateRef<HTMLElement>('root')
const told = ref('')

function commit(): void {
  if (props.disabled || draft.value === initial.value) return
  const made = settled(msg, props.field, draft.value, config.filePrefixes)
  if (made.told) told.value = made.told
  restore(made.value)
  if (made.value !== props.value) emit('commit', made.value)
}
// Should the form go to another row with the field still in hand.
onBeforeUnmount(commit)
useLeaving(commit)

function taken(value: string | number): void {
  draft.value = String(value)
  // A box is done with as soon as it is ticked.
  if (props.field.kind === 'flag') commit()
}

function complete(value = draft.value): void {
  draft.value = value
  commit()
}

function keydown(event: KeyboardEvent): void {
  const { key, shiftKey } = event
  if (event.isComposing || (key !== 'Enter' && key !== 'Escape')) return
  const input = event.target as HTMLElement
  if (!['INPUT', 'TEXTAREA'].includes(input.tagName) || input.closest('.ml-orders')) return
  if (key === 'Enter' && shiftKey && input.tagName === 'TEXTAREA') return
  if (chooses(event, root.value!)) {
    // The menu takes the choice first. A task, since a browser runs microtasks between listeners.
    setTimeout(commit)
    return
  }
  if (key === 'Enter') {
    event.preventDefault()
    commit()
  } else if (draft.value !== initial.value) {
    event.preventDefault()
    event.stopPropagation()
    restore()
    told.value = ''
  }
}

function focusout(event: FocusEvent): void {
  const to = event.relatedTarget as Node | null
  // Within the field the value is still in hand while a list of it is gone to. A button of the
  // field is not such a place: what was typed is taken, and shown as it is taken.
  if (to instanceof Element && root.value!.contains(to) && to.closest('.cdx-combobox, .cdx-menu')) {
    return
  }
  // The window lost the focus, not the input: the person may be fetching what to paste.
  if (to === null && document.activeElement === event.target) return
  commit()
}

const focusInput = (): void =>
  root.value
    ?.querySelector<HTMLElement>('.ml-field__input input, .ml-field__input textarea')
    ?.focus()

const reference = config.references?.[0]
</script>

<template>
  <div
    ref="root"
    class="ml-field"
    :class="{ 'ml-field--changed': changed }"
    @keydown.capture="keydown"
    @focusout="focusout"
  >
    <span class="ml-field__label" @click="focusInput">{{ label }}</span>
    <span v-if="changed" class="ml-field__changed">{{ msg('changed') }}</span>
    <!-- No input: what is set here would drop or carry off the rows inside. -->
    <pre v-if="locked" class="ml-field__held" :lang="lang">{{ value }}</pre>
    <template v-else>
      <ReferenceInput
        v-if="field.kind === 'reference' && reference"
        :value="draft"
        :label="label"
        :template="reference.template"
        :titles-from="reference.titlesFrom"
        :lang="lang"
        :disabled="disabled"
        @chosen="complete"
      />
      <FieldInput
        class="ml-field__input"
        :model-value="draft"
        :field="field"
        :initial="initial"
        :committed="initial"
        :language="language"
        :label="label"
        :lang="lang"
        :id="id"
        :disabled="disabled"
        unfocused
        full
        @update:model-value="taken"
        @chosen="complete()"
        @told="(text: string) => (told = text)"
      />
    </template>
    <p v-if="told" class="ml-field__told" role="status">{{ told }}</p>
    <FieldNotes
      :notes="notes"
      :ask="ask"
      :manual="locked ? undefined : focusInput"
      @go="emit('go', $event)"
    />
  </div>
</template>
