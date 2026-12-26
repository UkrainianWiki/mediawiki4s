<script setup lang="ts">
/**
 * The input of a field, by the field's kind. It holds the value as it was written: what the list
 * of choices lacks, and a flag written otherwise than with 1, stay unless the person changes them.
 */
import { CdxCheckbox, CdxCombobox, CdxTextArea, CdxTextInput } from '@wikimedia/codex'
import { computed, onMounted, useTemplateRef } from 'vue'

import type { Field } from '../../config/lists.ts'
import { useMessages } from '../i18n/messages.ts'
import { labelIn } from './columns.ts'

const props = defineProps<{
  field: Field
  modelValue: string
  /** The value when the editing began. */
  initial: string
  language: string
  label: string
}>()
const emit = defineEmits<{ 'update:modelValue': [value: string] }>()

const msg = useMessages()
const root = useTemplateRef<HTMLElement>('root')

/** Longer than this, a value is not seen whole in a line of an input. */
const longest = 40

// A one-line input would drop the line breaks of a value that has them, and hide most of a long one.
const multiline = props.initial.includes('\n') || props.initial.length > longest

const set = (value: string | number): void => emit('update:modelValue', String(value))
const check = (on: unknown): void => set(on ? props.initial || '1' : '')

/** The value with a choice added, or taken out; whatever else it holds is left as written. */
function toggled(value: string, choice: string, joined: string): string {
  const separator = joined.trim() || joined
  const parts = value.split(separator)
  const others = parts.filter(part => part.trim() !== choice)
  if (others.length < parts.length) return others.join(separator).trim()
  return value.trim() === '' ? choice : `${value}${joined}${choice}`
}

const items = computed(() => {
  const { choices = [], several } = props.field
  const held = new Set(
    several === undefined
      ? []
      : props.modelValue.split(several.trim() || several).map(part => part.trim())
  )
  return choices.map(({ value, label }) => ({
    value: several === undefined ? value : toggled(props.modelValue, value, several),
    label: held.has(value) ? `✓ ${value}` : value,
    description: labelIn(label, props.language)
  }))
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
  <div ref="root">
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
      :selected="modelValue"
      :menu-items="items"
      :aria-label="label"
      @update:selected="set"
    />
    <CdxTextArea
      v-else-if="multiline"
      :model-value="modelValue"
      :aria-label="label"
      autosize
      @update:model-value="set"
    />
    <CdxTextInput v-else :model-value="modelValue" :aria-label="label" @update:model-value="set" />
  </div>
</template>
