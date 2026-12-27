<script setup lang="ts">
import { CdxButton } from '@wikimedia/codex'
import { computed } from 'vue'

import type { AllSpentView, BudgetFundView } from '../api/types'
import { msg } from '../i18n/messages'
import { useBudget } from '../state/useBudget'
import { moneyOf, tallyText } from './expenseTexts'

/**
 * All that was spent in the year of all funds, in local money as it was paid, and the funds of which
 * nothing is known.
 */
const props = defineProps<{ spent: AllSpentView; year: number; funds: BudgetFundView[] }>()
/** A table is to be added for the fund of this id. */
const emit = defineEmits<{ add: [fund: string] }>()

const { view } = useBudget()

const sum = computed(() => {
  const { sum, currency, atLeast } = props.spent
  if (sum === null || currency === null) return msg('mark-not-known')
  const text = moneyOf(sum, currency)
  return atLeast ? msg('budget-at-least', text) : text
})
/** With the tables of each that did not read, and are to be mended, not added again. */
const missing = computed(() =>
  props.spent.missingFunds.map((id) => ({
    id,
    name: props.funds.find((fund) => fund.id === id)?.name ?? id,
    unread: (view.value?.tables.chosen ?? [])
      .filter(({ problem, replaced, asked }) => problem !== null && !replaced && asked.fund === id)
      .map((table) => table.name)
  }))
)
</script>

<template>
  <p v-if="spent.sum !== null || spent.others.rows">
    {{ msg('all-spent', year, sum) }}
    <template v-if="spent.others.rows">{{ msg('all-spent-others', tallyText(spent.others)) }}</template>
  </p>
  <div v-for="{ id, name, unread } in missing" :key="id" class="all-spent__missing">
    <p v-for="table in unread" :key="table">{{ msg('all-spent-unread', table, name) }}</p>
    <template v-if="!unread.length">
      <p>{{ msg('all-spent-missing', name) }}</p>
      <cdx-button :aria-label="msg('finding-act', name, msg('all-spent-add'))" @click="emit('add', id)">
        {{ msg('all-spent-add') }}
      </cdx-button>
    </template>
  </div>
</template>

<style scoped>
.all-spent__missing {
  margin: 0.75rem 0;
  overflow-wrap: anywhere;
}

.all-spent__missing p {
  margin: 0 0 0.25rem;
}
</style>
