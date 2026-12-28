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
/** To where it is told why payments are not counted, or to the list where they are put on lines. */
const emit = defineEmits<{ why: []; put: [] }>()

const id = useId()

const reach = computed(() => {
  const { until, since, beginLate } = props.shown
  if (until === null) return msg('spent-unknown', props.view.year)
  return beginLate && since !== null && since <= until
    ? msg('spent-days', daysText(since, until))
    : msg('spent-until', dayText(until))
})
/** Tables that may have payments of this fund and were not read; `isOfAny` where it is not certain. */
const unread = computed(() =>
  props.view.tables.chosen
    .filter(({ problem, replaced }) => problem !== null && !replaced)
    .map(({ name, asked: { fund, columns } }) => ({
      name,
      fund,
      // Without a column for the line a person may put its payments on that of any fund.
      isOfAny: columns.fund !== null || columns.line === null
    }))
    .filter(({ fund, isOfAny }) => isOfAny || fund === props.shown.fund)
)
const late = computed(() => {
  const { beginLate, since, until } = props.shown
  return beginLate && since !== null && until !== null ? since : undefined
})
const uncounted = computed(() => rowsOf(props.shown.fund))
const uncountedOfAny = computed(() => rowsOf(null))
const isUncounted = computed(() => uncounted.value + uncountedOfAny.value > 0)
/** Whether some of them only wait for a line. */
const isWaiting = computed(() =>
  props.view.unused.some(
    ({ fund, needsLine, paid }) =>
      (fund === null || fund === props.shown.fund) && needsLine && paid.rows > 0
  )
)
const isOther = computed(() => !isUncounted.value && !unread.value.length && late.value === undefined)

/** Money received that is on no line, and may be a refund of what was spent. */
const received = computed(() =>
  props.shown.until === null
    ? 0
    : props.view.unused
        .filter(({ fund, needsLine }) => fund === props.shown.fund && needsLine)
        .reduce((rows, one) => rows + one.received.rows, 0)
)

/** How many payments of a `fund` are not counted, `null` for those of which it is not known. */
function rowsOf(fund: string | null): number {
  const own = props.view.unused.filter((one) => one.fund === fund)
  return own.reduce((rows, { paid }) => rows + paid.rows, 0)
}
</script>

<template>
  <div class="reach">
    <p>{{ reach }}</p>
    <template v-if="isAtLeast">
      <p :id="`${id}-least`">{{ msg('spent-least') }}</p>
      <ul :aria-labelledby="`${id}-least`">
        <li v-if="isUncounted">
          <template v-if="uncounted">{{ msg('spent-least-uncounted', uncounted) }}{{ ' ' }}</template>
          <template v-if="uncountedOfAny">
            {{ msg('spent-least-uncounted-any', uncountedOfAny) }}
          </template>
          <button type="button" class="reach__link" @click="emit('why')">{{ msg('spent-see') }}</button>
          <template v-if="isWaiting">
            {{ ' · ' }}<button type="button" class="reach__link" @click="emit('put')">
              {{ msg('payments-put-them') }}
            </button>
          </template>
        </li>
        <li v-for="{ name, isOfAny } in unread" :key="name">
          {{ msg(isOfAny ? 'spent-least-table-any' : 'spent-least-table', name) }}
        </li>
        <li v-if="late !== undefined">{{ msg('spent-least-late', dayText(late)) }}</li>
        <li v-if="isOther">{{ msg('spent-least-other') }}</li>
      </ul>
    </template>
    <p v-if="shown.maybeTwice">{{ msg('spent-maybe-twice', shown.maybeTwice) }}</p>
    <p v-if="received">{{ msg('spent-maybe-refund', received) }}</p>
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
