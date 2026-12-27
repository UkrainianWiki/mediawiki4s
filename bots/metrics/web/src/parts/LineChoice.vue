<script setup lang="ts">
import { CdxField, CdxLookup, type MenuItemData } from '@wikimedia/codex'
import { computed, ref, watch } from 'vue'

import type { BudgetLineView } from '../api/types'
import { msg } from '../i18n/messages'
import { whenLetGo } from '../state/pressing'
import { lineText } from './budgetTexts'

type Line = Pick<BudgetLineView, 'key' | 'number' | 'name'>

/**
 * One of the lines of a fund, looked for by its number or its name. The likely ones stand first, and
 * nothing is chosen but by a person: from the list, or by a number or a name typed in full, which is
 * taken when the field is left. Other text is told there, and given as `loose`, so that nothing is
 * saved as if the field were empty.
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
/** What is typed and is no line; empty for a field that is. */
const loose = defineModel<string>('loose', { default: '' })

/** The list is made only once a person comes to the field: sixty of them may be there. */
const isUsed = ref(false)
const words = ref(textOf(chosen.value) || loose.value)
/** Whether the field was left with text that is no line. */
const isLeft = ref(loose.value !== '')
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
  const text = String(now)
  const isChosen = text === textOf(chosen.value)
  search.value = isChosen ? '' : text
  loose.value = isChosen || !text.trim() ? '' : text
  isLeft.value = false
}

function plain(text: string): string {
  return text.trim().replace(/[.\s]+$/, '').replace(/\s+/g, ' ').toLocaleLowerCase()
}

/** The one line that `text` names in full. */
function namedBy(text: string): string | undefined {
  const typed = plain(text)
  const found = props.lines.filter((line) =>
    [line.number ?? '', line.name, lineText(line)].some((one) => one !== '' && plain(one) === typed)
  )
  return typed && found.length === 1 ? found[0]!.key : undefined
}

/** Has what was typed stand for its line, once a person is done with it. */
function settle(): void {
  if (chosen.value !== null) return
  const key = namedBy(words.value)
  if (key !== undefined) choose(key)
  else if (words.value.trim()) isLeft.value = true
  else words.value = ''
}

/** Enter takes the line that is marked in the list, where there is one. */
function enter({ target }: KeyboardEvent): void {
  if (!(target as HTMLElement).getAttribute('aria-activedescendant')) settle()
}

function choose(key: string | number | null): void {
  chosen.value = key === null ? null : String(key)
  if (key === null) return
  ;[search.value, loose.value, isLeft.value] = ['', '', false]
}

watch(chosen, (key) => {
  // What is typed leaves nothing chosen, and stays; what is taken away from outside goes with its name.
  if (key !== null || !search.value) words.value = textOf(key)
  if (key !== null) isLeft.value = false
})
watch(loose, (now) => {
  if (now || chosen.value !== null || !words.value.trim()) return
  // Taken away from outside.
  ;[words.value, search.value, isLeft.value] = ['', '', false]
})
</script>

<template>
  <cdx-field
    :disabled="disabled"
    :status="isLeft ? 'error' : 'default'"
    :messages="{ error: msg('line-choice-unfit') }"
  >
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
      @blur="whenLetGo(settle)"
      @keydown.enter="enter"
    >
      <template #no-results>
        {{ msg('line-choice-none') }}
        <!-- The open list covers the message of the field. -->
        <template v-if="isLeft">{{ msg('line-choice-unfit') }}</template>
      </template>
    </cdx-lookup>
  </cdx-field>
</template>
