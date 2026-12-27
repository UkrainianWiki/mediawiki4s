<script setup lang="ts">
import { CdxField, CdxLookup, type MenuItemData } from '@wikimedia/codex'
import { computed, ref, watch } from 'vue'

import type { BudgetLineView } from '../api/types'
import { msg } from '../i18n/messages'
import { lineText } from './budgetTexts'

type Line = Pick<BudgetLineView, 'key' | 'number' | 'name'>

/**
 * One of the lines of a fund, looked for by its number or its name. The likely ones stand first, and
 * nothing is chosen but by a person.
 */
const props = defineProps<{
  label: string
  /** For a screen reader, where several of them stand together. */
  name?: string
  /** In the order of the budget. */
  lines: Line[]
  /** The keys of the likely ones. */
  likely?: string[]
  disabled?: boolean
}>()
/** The key of the line. */
const chosen = defineModel<string | null>({ required: true })

/** The list is made only once a person comes to the field: sixty of them may be there. */
const isUsed = ref(false)
const words = ref(textOf(chosen.value))
/** What the list goes by: a line that is chosen hides no other. */
const search = ref('')

const items = computed(() => {
  // The field opens its list on a first focus only when it had something from the beginning.
  if (!isUsed.value) return props.lines.slice(0, 1).map(itemOf)
  const found = props.lines.filter(isFound)
  const likely = (props.likely ?? []).flatMap((key) => found.filter((line) => line.key === key))
  const others = found.filter((line) => !likely.includes(line))
  if (!likely.length) return others.map(itemOf)
  return [
    { label: msg('ways-likely'), items: likely.map(itemOf) },
    ...(others.length ? [{ label: msg('ways-others'), items: others.map(itemOf) }] : [])
  ]
})

function itemOf(line: Line): MenuItemData {
  return { value: line.key, label: lineText(line) }
}

/** By the beginning of its number, or by any words of its name. */
function isFound({ number, name }: Line): boolean {
  const typed = search.value.trim().toLocaleLowerCase()
  if (/^\d[\d.]*$/.test(typed)) return (number ?? '').startsWith(typed)
  const whole = `${number ?? ''} ${name}`.toLocaleLowerCase()
  return typed.split(/\s+/).every((word) => whole.includes(word))
}

function textOf(key: string | null): string {
  const line = props.lines.find((one) => one.key === key)
  return line ? lineText(line) : ''
}

function typed(now: string | number): void {
  // The list tells of a choice in the same way as of typing.
  search.value = String(now) === textOf(chosen.value) ? '' : String(now)
}

function choose(key: string | number | null): void {
  chosen.value = key === null ? null : String(key)
  if (key !== null) search.value = ''
}

watch(chosen, (key) => {
  // What is typed leaves nothing chosen, and stays; what is taken away from outside goes with its name.
  if (key !== null || !search.value) words.value = textOf(key)
})
</script>

<template>
  <cdx-field :disabled="disabled">
    <template #label>{{ label }}</template>
    <cdx-lookup
      v-model:input-value="words"
      :selected="chosen"
      :menu-items="items"
      :menu-config="{ visibleItemLimit: 8, boldLabel: false }"
      :placeholder="msg('line-choice-hint')"
      :aria-label="name ?? label"
      @update:selected="choose"
      @input="typed"
      @focus="isUsed = true"
    >
      <template #no-results>{{ msg('line-choice-none') }}</template>
    </cdx-lookup>
  </cdx-field>
</template>
