<script setup lang="ts">
import { computed } from 'vue'

import type { BudgetAnswer, CategorySumView } from '../api/types'
import { moneyText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { knownCategories } from '../state/payments'
import { categoryText } from './paymentTexts'
import TableBox from './TableBox.vue'

/** What was spent by category, in the order of the project's list, without a category last. */
const props = defineProps<{
  view: BudgetAnswer
  sums: CategorySumView[]
  currency: string
  label?: string
  labelledby?: string
}>()

const rows = computed(() => {
  const order = knownCategories(props.view.categories).map(({ key }) => key)
  const placeOf = (key: string | null): number => {
    if (key === null) return order.length + 1
    const at = order.indexOf(key)
    return at < 0 ? order.length : at
  }
  return props.sums
    .toSorted((one, other) => placeOf(one.category) - placeOf(other.category))
    .map(({ category, amount }) => ({
      key: category ?? '',
      name: category === null ? msg('payment-category-none') : categoryText(category, props.view),
      amount
    }))
})
</script>

<template>
  <table-box low :label="label" :labelledby="labelledby" class="categories">
    <thead>
      <tr>
        <th scope="col">{{ msg('by-category-column') }}</th>
        <th scope="col" class="categories__sum">
          {{ msg('budget-in-currency', msg('spent-column'), currency) }}
        </th>
      </tr>
    </thead>
    <tbody>
      <tr v-for="{ key, name, amount } in rows" :key="key">
        <th scope="row">{{ name }}</th>
        <td class="categories__sum">{{ moneyText(amount) }}</td>
      </tr>
    </tbody>
  </table-box>
</template>

<style scoped>
.categories {
  max-width: 24rem;
}

.categories .categories__sum {
  text-align: end;
}
</style>
