<script setup lang="ts">
/**
 * The input of a field, by the field's kind. It holds the value as it was written: what the list
 * of choices lacks, and a flag written otherwise than with 1, stay unless the person changes them.
 */
import { CdxCheckbox, CdxCombobox, CdxTextArea, CdxTextInput } from '@wikimedia/codex'
import { computed, nextTick, onMounted, shallowRef, useTemplateRef } from 'vue'

import type { Field } from '../../config/lists.ts'
import { useMessages } from '../i18n/messages.ts'
import { labelIn } from './columns.ts'
import { heldIn, matches, picked, soughtIn, type Several } from './several.ts'

const props = defineProps<{
  field: Field
  modelValue: string
  /** The value when the editing began. */
  initial: string
  language: string
  /** The language of the wiki's text. */
  lang: string
  label: string
}>()
const emit = defineEmits<{
  'update:modelValue': [value: string]
  /** Another value of several is begun: the input goes on. */
  more: []
}>()

const msg = useMessages()
const root = useTemplateRef<HTMLElement>('root')

/** Longer than this, a value is not seen whole in a line of an input. */
const longest = 40

// A one-line input would drop the line breaks of a value that has them, and hide most of a long one.
const multiline = props.initial.includes('\n') || props.initial.length > longest

const set = (value: string | number): void => emit('update:modelValue', String(value))
const check = (on: unknown): void => set(on ? props.initial || '1' : '')

// A field of several: the part being typed narrows the menu, and a pick replaces it. An entry of
// the menu is told from what is typed by how it begins.
const pick = 'pick:'
const another = 'more'
const cursor = shallowRef(props.initial.length)
const typed = shallowRef(false)

// The menu keeps its highlight through typing, and Enter would take that entry over what is typed.
const combobox = useTemplateRef('combobox')
function unhighlight(): void {
  const { menu } = combobox.value as unknown as {
    menu?: { handleMenuItemChange(change: 'highlighted', item: null): void }
  }
  menu?.handleMenuItemChange('highlighted', null)
}

const inputOf = () => root.value?.querySelector<HTMLInputElement>('input')

function several(joined: string): Several {
  return { value: props.modelValue, cursor: cursor.value, typed: typed.value, joined }
}

function follow(): void {
  cursor.value = inputOf()?.selectionStart ?? props.modelValue.length
}

async function chose(chosen: string | number): Promise<void> {
  const joined = props.field.several
  const text = String(chosen)
  if (joined === undefined) return set(text)
  if (text !== another && !text.startsWith(pick)) {
    typed.value = true
    cursor.value = inputOf()?.selectionStart ?? text.length
    return set(text)
  }
  const made =
    text === another
      ? `${props.modelValue.trimEnd()}${joined}`
      : picked(several(joined), text.slice(pick.length))
  typed.value = text === another
  if (text === another) emit('more')
  set(made)
  cursor.value = made.length
  await nextTick()
  const input = inputOf()
  input?.setSelectionRange(made.length, made.length)
  // The menu closes with every pick: opened again, for the value that is begun.
  if (text === another) {
    input?.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', cancelable: true }))
  }
}

const items = computed(() => {
  const { choices = [], several: joined } = props.field
  const described = choices.map(({ value, label }) => ({
    value,
    description: labelIn(label, props.language)
  }))
  if (joined === undefined) {
    return described.map(choice => ({ ...choice, label: choice.value }))
  }
  const field = several(joined)
  const held = new Set(heldIn(field))
  const sought = soughtIn(field)
  // Those whose value begins as typed before those that have such a word in their label.
  const found = described.filter(({ value, description }) => matches(sought, value, description))
  const begins = ({ value }: { value: string }): boolean =>
    value.toLocaleLowerCase().startsWith(sought.toLocaleLowerCase())
  return [
    ...[...found.filter(begins), ...found.filter(choice => !begins(choice))].map(({ value, description }) => ({
        value: `${pick}${value}`,
        label: held.has(value) ? `✓ ${value}` : value,
        description
      })),
    { value: another, label: msg('add-another') }
  ]
})

onMounted(() => {
  const input = root.value?.querySelector<HTMLElement>('input, textarea')
  // A text area grows with what is typed only: here it opens as high as what it holds.
  if (input?.tagName === 'TEXTAREA' && input.scrollHeight) {
    input.style.height = `${input.scrollHeight + 2}px`
  }
  input?.focus()
})
</script>

<template>
  <div ref="root" @keyup="follow" @click="follow">
    <CdxCheckbox
      v-if="field.kind === 'flag'"
      :model-value="modelValue !== ''"
      :aria-label="label"
      @update:model-value="check"
    >
      {{ msg('yes') }}
    </CdxCheckbox>
    <CdxCombobox
      v-else-if="field.kind === 'choice'"
      ref="combobox"
      :selected="modelValue"
      :menu-items="items"
      :aria-label="label"
      :lang="lang"
      @update:selected="chose"
      @input="unhighlight"
    />
    <CdxTextArea
      v-else-if="multiline"
      :model-value="modelValue"
      :aria-label="label"
      :lang="lang"
      autosize
      @update:model-value="set"
    />
    <CdxTextInput
      v-else
      :model-value="modelValue"
      :aria-label="label"
      :lang="lang"
      @update:model-value="set"
    />
  </div>
</template>
