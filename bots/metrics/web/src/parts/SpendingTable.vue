<script setup lang="ts">
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import { computed } from 'vue'

import type { BudgetAnswer, ExpenseTableView } from '../api/types'
import { msg } from '../i18n/messages'
import { expenseProblemText, noteText, reachText } from './expenseTexts'
import RepeatedPayments from './RepeatedPayments.vue'
import WithReason from './WithReason.vue'

/** A table of payments that is chosen: how far it reaches, and what should be known of it. */
const props = defineProps<{ view: BudgetAnswer; table: ExpenseTableView; disabled: boolean }>()
const emit = defineEmits<{ change: []; remove: []; replace: [other: string, isIn: boolean] }>()

const isRead = computed(() => props.table.problem === null && !props.table.replaced)
</script>

<template>
  <li class="table">
    <strong>{{ table.name }}</strong>
    <p v-if="table.problem" class="table__problem">
      <template v-if="expenseProblemText(table.problem) !== undefined">
        {{ expenseProblemText(table.problem) }}
      </template>
      <with-reason v-else message="expense-not-read" :why="table.problem.text" />
    </p>
    <p v-else-if="table.replaced">{{ msg('expense-replaced') }}</p>
    <p v-if="isRead">
      <template v-if="table.first !== null && table.last !== null">
        {{ msg('expense-reach', reachText(table.first, table.last)) }}{{ ' ' }}
      </template>
      {{ msg('expense-placed', table.onLines, table.notOnLines) }}
    </p>
    <template v-if="isRead">
      <p v-if="table.totals">{{ msg('expense-totals', table.totals) }}</p>
      <p v-if="table.zeroInFund">{{ msg('expense-zero', table.zeroInFund) }}</p>
      <template v-for="(note, at) in table.notes" :key="at">
        <cdx-message v-if="['only-received', 'mostly-received'].includes(note.note)" type="warning">
          {{ noteText(note) }}
        </cdx-message>
        <p v-else>{{ noteText(note) }}</p>
      </template>
    </template>
    <repeated-payments
      :view="view"
      :table="table"
      :disabled="disabled"
      @replace="(other, isIn) => emit('replace', other, isIn)"
    />
    <p class="table__buttons">
      <cdx-button
        weight="quiet"
        :disabled="disabled"
        :data-table="table.name"
        :aria-label="msg('finding-act', table.name, msg('expense-change'))"
        @click="emit('change')"
      >
        {{ msg('expense-change') }}
      </cdx-button>
      <cdx-button
        weight="quiet"
        :disabled="disabled"
        :aria-label="msg('finding-act', table.name, msg('expense-remove'))"
        @click="emit('remove')"
      >
        {{ msg('expense-remove') }}
      </cdx-button>
    </p>
  </li>
</template>

<style scoped>
.table {
  overflow-wrap: anywhere;
}

.table :deep(p) {
  margin: 0.25rem 0;
}

.table .table__problem {
  color: var(--color-error);
}

.table__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0 0.5rem;
  margin-inline-start: -0.75rem;
}
</style>
