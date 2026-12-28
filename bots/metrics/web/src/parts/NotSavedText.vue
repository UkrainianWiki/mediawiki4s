<script setup lang="ts">
import { msg } from '../i18n/messages'
import type { BudgetNotSaved } from '../state/useBudget'
import WithReason from './WithReason.vue'

/**
 * Why what a person said was not saved: an explanation, what a name is matched with, or what is said
 * of a line of the budget or of payments.
 */
defineProps<{ of: 'explain' | 'match' | 'line' | 'payment'; problem: BudgetNotSaved }>()
</script>

<template>
  <with-reason v-if="typeof problem === 'object'" message="not-saved-why" :why="problem.why" />
  <template v-else-if="problem === 'no-answer'">{{ msg('not-saved-no-answer') }}</template>
  <template v-else-if="problem === 'other-year'">{{ msg('not-saved-other-year') }}</template>
  <template v-else-if="problem === 'counting'">{{ msg('not-saved-yet') }}</template>
  <template v-else>{{ msg(`${of}-${problem}`) }}</template>
</template>
