<script setup lang="ts">
import { computed, useId } from 'vue'

import type { BudgetAnswer } from '../api/types'
import { listText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import CategoryTotals from './CategoryTotals.vue'

/** What was spent in the year by category over all lines, each currency of the funds by itself. */
const props = defineProps<{ view: BudgetAnswer }>()

const id = useId()
/** Those of which somebody said a category: else it is one sum, which stands elsewhere. */
const shown = computed(() =>
  props.view.byCategory.filter(({ sums }) => sums.some(({ category }) => category !== null))
)

function fundsOf(ids: string[]): string {
  return listText(ids.map((of) => props.view.funds.find((one) => one.id === of)?.name ?? of))
}
</script>

<template>
  <section v-for="{ currency, funds, sums, atLeast } in shown" :key="currency">
    <h3 :id="`${id}-${currency}`" class="year-categories__heading">
      {{ msg('by-category-year', view.year, currency) }}
    </h3>
    <p v-if="view.funds.length > 1">{{ msg('by-category-funds', fundsOf(funds)) }}</p>
    <p v-if="atLeast">{{ msg('by-category-least') }}</p>
    <category-totals
      :view="view"
      :sums="sums"
      :currency="currency"
      :labelledby="`${id}-${currency}`"
    />
  </section>
</template>

<style scoped>
.year-categories__heading {
  margin: 1.5rem 0 0.25rem;
  font-size: var(--font-size-large);
}

p {
  margin: 0.25rem 0;
}
</style>
