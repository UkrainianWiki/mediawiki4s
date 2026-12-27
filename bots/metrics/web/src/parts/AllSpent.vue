<script setup lang="ts">
import { computed } from 'vue'

import type { AllSpentView } from '../api/types'
import { msg } from '../i18n/messages'
import { moneyOf, tallyText } from './expenseTexts'

/** All that was spent in the year of all funds, in local money as it was paid. */
const props = defineProps<{ spent: AllSpentView; year: number }>()

const sum = computed(() => {
  const { sum, currency, atLeast } = props.spent
  if (sum === null || currency === null) return msg('mark-not-known')
  const text = moneyOf(sum, currency)
  return atLeast ? msg('budget-at-least', text) : text
})
</script>

<template>
  <p v-if="spent.sum !== null || spent.others.rows">
    {{ msg('all-spent', year, sum) }}
    <template v-if="spent.others.rows">{{ msg('all-spent-others', tallyText(spent.others)) }}</template>
  </p>
</template>
