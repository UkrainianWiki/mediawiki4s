<script setup lang="ts">
import { CdxButton } from '@wikimedia/codex'
import { computed } from 'vue'

import type { BudgetAnswer, ExpenseTableView } from '../api/types'
import { msg } from '../i18n/messages'

/**
 * All that is said of payments of a table that stand there twice, or in another table too. A newer
 * statement may take the place of an older one, which a person alone tells.
 */
const props = defineProps<{ view: BudgetAnswer; table: ExpenseTableView; disabled: boolean }>()
const emit = defineEmits<{ replace: [other: string, isIn: boolean] }>()

/** The others that this one may take the place of: a newer one of an older, the last one chosen of
 * two that end on one day. */
const older = computed(() => {
  const all = props.view.tables.chosen
  const at = (name: string): number => all.findIndex((one) => one.name === name)
  return props.table.overlaps.filter(({ table }) => {
    const other = all[at(table)]
    if (props.table.replaced || other?.replaced) return false
    const [own, others] = [props.table.last ?? '', other?.last ?? '']
    return own === others ? at(props.table.name) > at(table) : own > others
  })
})

/** How many payments stand in `other` too, those that are `counted` or the others. */
function rowsIn(other: string, counted: boolean): number {
  const { name } = props.table
  return props.view.repeated
    .filter(
      (one) =>
        one.counted === counted &&
        ((one.table === name && one.other === other) || (one.table === other && one.other === name))
    )
    .reduce((rows, one) => rows + one.rows, 0)
}

/** How many payments `other` has beside the `rows` that stand here too. */
function restOf(other: string, rows: number): number {
  const all = props.view.tables.chosen.find(({ name }) => name === other)?.rows ?? 0
  return Math.max(all - rows, 0)
}
</script>

<template>
  <p v-if="table.again">{{ msg('expense-again', table.again) }}</p>
  <div v-for="{ table: other, rows } in older" :key="other">
    <p>
      {{
        restOf(other, rows)
          ? msg('expense-overlaps', rows, other, rows + restOf(other, rows))
          : msg('expense-overlaps-all', rows, other)
      }}
      <template v-if="rowsIn(other, true)">
        {{ msg('expense-overlaps-twice', rowsIn(other, true)) }}
      </template>
      <template v-if="rowsIn(other, false)">
        {{ msg('expense-overlaps-told-twice', rowsIn(other, false)) }}
      </template>
    </p>
    <p>
      {{ msg('expense-newer') }}
      <template v-if="restOf(other, rows)">
        {{ msg('expense-newer-rest', restOf(other, rows), other) }}
      </template>
    </p>
    <cdx-button class="repeated__button" :disabled="disabled" @click="emit('replace', other, true)">
      {{ msg('expense-takes-place', other) }}
    </cdx-button>
  </div>
  <p v-for="other in table.asked.replaces" :key="other">
    {{ msg('expense-stands-for', other) }}
    <cdx-button
      v-if="view.tables.chosen.some(({ name }) => name === other)"
      weight="quiet"
      :disabled="disabled"
      @click="emit('replace', other, false)"
    >
      {{ msg('expense-count-too', other) }}
    </cdx-button>
  </p>
</template>

<style scoped>
.repeated__button {
  max-width: 100%;
  height: auto;
  white-space: normal;
  overflow-wrap: anywhere;
}
</style>
