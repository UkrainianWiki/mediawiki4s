<script setup lang="ts">
import { computed, useId } from 'vue'

import type { BudgetAnswer, FundInYearView } from '../api/types'
import { dayText, daysText } from '../i18n/formats'
import { msg } from '../i18n/messages'

/**
 * Up to which day it is known what was spent of a fund, and once for all sums why it is at least
 * that. A single line may have a later payment, from the table of another fund.
 */
const props = defineProps<{ view: BudgetAnswer; shown: FundInYearView; isAtLeast: boolean }>()
/** To where it is told why payments are not counted. */
const emit = defineEmits<{ why: [] }>()

const id = useId()

const reach = computed(() => {
  const { until, since, beginLate } = props.shown
  if (until === null) return msg('spent-unknown', props.view.year)
  return beginLate && since !== null && since <= until
    ? msg('spent-days', daysText(since, until))
    : msg('spent-until', dayText(until))
})
const unread = computed(() => props.view.tables.chosen.filter(({ problem }) => problem !== null))
const late = computed(() => {
  const { beginLate, since, until } = props.shown
  return beginLate && since !== null && until !== null ? since : undefined
})
const uncounted = computed(() => props.view.uncounted.paid.rows)
const isOther = computed(() => !uncounted.value && !unread.value.length && late.value === undefined)
</script>

<template>
  <div class="reach">
    <p>{{ reach }}</p>
    <template v-if="isAtLeast">
      <p :id="`${id}-least`">{{ msg('spent-least') }}</p>
      <ul :aria-labelledby="`${id}-least`">
        <li v-if="uncounted">
          {{ msg('spent-least-uncounted', uncounted) }}
          <button type="button" class="reach__link" @click="emit('why')">{{ msg('spent-see') }}</button>
        </li>
        <li v-for="{ name } in unread" :key="name">{{ msg('spent-least-table', name) }}</li>
        <li v-if="late !== undefined">{{ msg('spent-least-late', dayText(late)) }}</li>
        <li v-if="isOther">{{ msg('spent-least-other') }}</li>
      </ul>
    </template>
  </div>
</template>

<style scoped>
.reach {
  overflow-wrap: anywhere;
}

.reach p {
  margin: 0.5rem 0 0.25rem;
}

.reach ul {
  margin: 0.25rem 0;
  padding-inline-start: 1.25rem;
}

.reach__link {
  padding: 0;
  border: 0;
  color: var(--color-progressive);
  background: none;
  font: inherit;
  cursor: pointer;
}

.reach__link:hover {
  text-decoration: underline;
}
</style>
