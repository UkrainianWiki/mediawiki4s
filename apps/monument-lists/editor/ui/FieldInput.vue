<script setup lang="ts">
/**
 * The input of a field, by the field's kind. It holds the value as it was written: what the list
 * of choices lacks, and a flag written otherwise than with 1, stay unless the person changes them.
 */
import { CdxCheckbox, CdxCombobox, CdxTextArea, CdxTextInput } from '@wikimedia/codex'
import { computed, nextTick, onMounted, shallowRef, useTemplateRef } from 'vue'

import type { Field } from '../../config/lists.ts'
import { useMessages } from '../i18n/messages.ts'
import { labelIn } from '../fields.ts'
import PhotoInput from './inputs/PhotoInput.vue'
import PlaceInput from './inputs/PlaceInput.vue'
import { useUnhighlight } from './menus.ts'
import { heldIn, matches, picked, soughtIn, type Several } from './several.ts'

const props = defineProps<{
  field: Field
  modelValue: string
  /** The value when the editing began. */
  initial: string
  /** The value as last taken, in the form, where the input stays open over several. */
  committed?: string
  language: string
  /** The language of the wiki's text. */
  lang: string
  label: string
  /** As the form has it: with what a cell has no room for. */
  full?: boolean
  /** Whether a photo is searched for in a cell, and at once. */
  finds?: boolean
  seek?: boolean
  /** The id of the monument of the row. */
  id?: string
  disabled?: boolean
  /** Whether it leaves the focus where it is when put up, unlike the input of a cell. */
  unfocused?: boolean
}>()
const emit = defineEmits<{
  'update:modelValue': [value: string]
  /** Another value of several is begun: the input goes on. */
  more: []
  /** The value is complete, without the field being left. */
  chosen: []
  /** What was done to a pasted value. */
  told: [text: string]
  /** Whether photos are listed under it. */
  found: [any: boolean]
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

const unhighlight = useUnhighlight('combobox')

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
  if (!props.unfocused) input?.focus()
})
</script>

<template>
  <div ref="root" @keyup="follow" @click="follow">
    <CdxCheckbox
      v-if="field.kind === 'flag'"
      :model-value="modelValue !== ''"
      :disabled="disabled"
      @update:model-value="check"
    >
      <!-- The box's name is its label's text: «yes» alone would not say of what. -->
      <span class="ml-hidden">{{ label }}: </span>{{ msg('yes') }}
    </CdxCheckbox>
    <CdxCombobox
      v-else-if="field.kind === 'choice'"
      ref="combobox"
      :selected="modelValue"
      :menu-items="items"
      :aria-label="label"
      :lang="lang"
      :disabled="disabled"
      @update:selected="chose"
      @input="unhighlight"
    />
    <PhotoInput
      v-else-if="field.kind === 'photo'"
      :model-value="modelValue"
      :label="label"
      :lang="lang"
      :multiline="multiline"
      :full="full"
      :finds="finds"
      :seek="seek"
      :committed="committed ?? initial"
      :id="id"
      :disabled="disabled"
      @update:model-value="set"
      @chosen="emit('chosen')"
      @told="(text: string) => emit('told', text)"
      @found="(any: boolean) => emit('found', any)"
    />
    <PlaceInput
      v-else-if="field.kind === 'place'"
      :model-value="modelValue"
      :field="field.name"
      :label="label"
      :lang="lang"
      :disabled="disabled"
      @update:model-value="set"
    />
    <CdxTextArea
      v-else-if="multiline"
      :model-value="modelValue"
      :aria-label="label"
      :lang="lang"
      :disabled="disabled"
      autosize
      @update:model-value="set"
    />
    <CdxTextInput
      v-else
      :model-value="modelValue"
      :aria-label="label"
      :lang="lang"
      :disabled="disabled"
      @update:model-value="set"
    />
  </div>
</template>
