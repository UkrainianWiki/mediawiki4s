<script setup lang="ts">
import { CdxField, CdxSelect } from '@wikimedia/codex'
import { computed } from 'vue'

import type { ExpenseColumn, ExpenseHeadingView } from '../api/types'
import { listText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { columnName } from './expenseTexts'

/**
 * Which column of a table has something, with what stands in the one that is chosen. A code of an
 * account may look like a sum, so a column of money is never without the words on that.
 */
const props = defineProps<{
  of: ExpenseColumn
  columns: ExpenseHeadingView[]
  /** Whether a table has to have it. */
  required?: boolean
  money?: boolean
}>()
/** The heading; empty or `null` for none. */
const chosen = defineModel<string | null>({ required: true })

const none = ''

const items = computed(() => [
  ...(props.required ? [] : [{ value: none, label: msg('expense-no-column') }]),
  ...props.columns.map(({ name }) => ({ value: name, label: name }))
])
const selected = computed(() => (props.required ? chosen.value || null : (chosen.value ?? none)))
const examples = computed(
  () => props.columns.find(({ name }) => name === chosen.value)?.examples ?? []
)
</script>

<template>
  <cdx-field>
    <template #label>{{ columnName(of) }}</template>
    <cdx-select
      :selected="selected"
      :menu-items="items"
      :default-label="msg('expense-choose')"
      :menu-config="{ visibleItemLimit: 8 }"
      :aria-label="columnName(of)"
      @update:selected="chosen = $event ? String($event) : null"
    />
    <template #help-text>
      <template v-if="examples.length">{{ msg('expense-example', listText(examples)) }}{{ ' ' }}</template>
      <template v-if="money && chosen">
        <template v-if="!examples.length">{{ msg('expense-no-examples') }}{{ ' ' }}</template>
        {{ msg('expense-sums-mean') }}
      </template>
      <slot v-if="!chosen" />
    </template>
  </cdx-field>
</template>
