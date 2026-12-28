<script setup lang="ts">
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import { computed } from 'vue'

import type { BudgetAnswer, ExpenseTableView } from '../api/types'
import { msg } from '../i18n/messages'

/**
 * All that is said of payments of a table that stand there twice, or in another table too: those
 * that are known to be one are counted once, and of the others nobody knows. A newer statement may
 * take the place of an older one, which a person alone tells.
 */
const props = defineProps<{ view: BudgetAnswer; table: ExpenseTableView; disabled: boolean }>()
const emit = defineEmits<{ replace: [other: string, isIn: boolean] }>()

/**
 * The others with the same payments: `rows` may be in both, and `joined` are. A newer table tells
 * of an older one, the last one chosen of two that end on one day.
 */
const others = computed(() => {
  const all = props.view.tables.chosen
  const at = (name: string): number => all.findIndex((one) => one.name === name)
  const names = new Set([
    ...props.table.overlaps.map(({ table }) => table),
    ...all.map(({ name }) => name).filter((name) => joinedWith(name))
  ])
  return [...names]
    .filter((table) => !props.table.replaced && !all[at(table)]?.replaced)
    .map((table) => {
      const [own, last] = [props.table.last ?? '', all[at(table)]?.last ?? '']
      const isNewer = own === last ? at(props.table.name) > at(table) : own > last
      const rows = props.table.overlaps.find((one) => one.table === table)?.rows ?? 0
      return { table, rows, joined: joinedWith(table), isNewer, isOffered: mayReplace(table, rows, isNewer) }
    })
    .filter(({ isNewer, isOffered }) => isNewer || isOffered)
})
/** Whether tables tell different things of one payment, which nothing here says of which tables. */
const isDiffering = computed(() =>
  props.view.unused.some(({ reason }) => reason === 'lines-differ' || reason === 'sums-differ')
)

/**
 * Whether this table is offered to take the place of `other`. One without a column for the line
 * never is where the other has it: its payments would be on no line then. Where neither has one and
 * they differ, either may be right.
 */
function mayReplace(other: string, rows: number, isNewer: boolean): boolean {
  if (!rows && !isDiffering.value) return false
  const own = props.table.asked.columns.line !== null
  const others = props.view.tables.chosen.find(({ name }) => name === other)
  const theirs = others ? others.asked.columns.line !== null : own
  if (own !== theirs) return own
  return isNewer || (!own && isDiffering.value && joinedWith(other) > 0)
}

/** How many payments are in `other` too for certain. */
function joinedWith(other: string): number {
  const { name } = props.table
  return props.view.joined
    .filter(
      (one) =>
        (one.table === name && one.other === other) || (one.table === other && one.other === name)
    )
    .reduce((all, { payments }) => all + payments, 0)
}

/** Whether this table and `other` have all the columns by which one payment is known in both. */
function canJoin(other: string): boolean {
  return props.view.tables.chosen
    .filter(({ name }) => name === props.table.name || name === other)
    .map(({ asked }) => asked.columns)
    .every((one) => one.document !== null && one.ownAccount !== null && one.otherAccount !== null)
}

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

/** How many payments `other` has beside the `rows` that stand here too, or may. */
function restOf(other: string, rows: number): number {
  const all = props.view.tables.chosen.find(({ name }) => name === other)?.rows ?? 0
  return Math.max(all - rows, 0)
}
</script>

<template>
  <p v-if="table.again">{{ msg('expense-again', table.again) }}</p>
  <div v-for="{ table: other, rows, joined, isNewer, isOffered } in others" :key="other">
    <p v-if="isNewer && joined">{{ msg('expense-joined', joined, other) }}</p>
    <p v-if="isNewer && rows">
      <template v-if="joined">{{ msg('expense-overlaps-maybe', rows) }}</template>
      <template v-else-if="restOf(other, rows)">
        {{ msg('expense-overlaps', rows, other, rows + restOf(other, rows)) }}
      </template>
      <template v-else>{{ msg('expense-overlaps-all', rows, other) }}</template>
      {{ ' ' }}
      <template v-if="rowsIn(other, false)">
        {{ msg('expense-overlaps-told-twice', rowsIn(other, false)) }}
      </template>
    </p>
    <cdx-message v-if="isNewer && rows && rowsIn(other, true)" type="warning">
      {{ msg('expense-overlaps-twice', rowsIn(other, true)) }}
    </cdx-message>
    <p v-if="isNewer && rows && !canJoin(other)">{{ msg('expense-joins-by') }}</p>
    <template v-if="isOffered">
      <p>
        {{ msg(isNewer && rows ? 'expense-newer' : 'expense-instead') }}
        <template v-if="restOf(other, rows + joined)">
          {{ msg('expense-newer-rest', restOf(other, rows + joined), other) }}
        </template>
      </p>
      <cdx-button class="repeated__button" :disabled="disabled" @click="emit('replace', other, true)">
        {{ msg('expense-takes-place', other) }}
      </cdx-button>
    </template>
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
