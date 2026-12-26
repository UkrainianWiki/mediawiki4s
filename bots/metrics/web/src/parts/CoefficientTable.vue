<script setup lang="ts">
import { computed, ref } from 'vue'

import type { YearData } from '../api/types'
import { decimalText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { groupsOf, keyOf, placesOf } from './groups'
import GroupToggle from './GroupToggle.vue'
import TableBox from './TableBox.vue'

/** What the affiliate's method multiplies by, of each direction and of its programmes. */
const props = defineProps<{ whole: YearData; label: string }>()

const opened = ref(new Set<string>())

const programmes = computed(() =>
  props.whole.programmes.map((one) => ({ ...one, programme: one.id }))
)
const groups = computed(() => groupsOf(programmes.value, placesOf(props.whole)))
const rows = computed(() =>
  props.whole.directions.map((direction) => {
    const key = keyOf(direction.id)
    const group = groups.value.find((one) => one.direction === direction.id)
    return { ...direction, key, own: group?.parts.flatMap(({ items }) => items) ?? [] }
  })
)
/** The programmes of which nothing tells the direction. */
const untold = computed(() =>
  groups.value.filter(({ direction }) => direction === null).flatMap(({ parts }) => parts)
)

function toggle(key: string): void {
  if (!opened.value.delete(key)) opened.value.add(key)
}
</script>

<template>
  <table-box :label="label">
    <thead>
      <tr>
        <th scope="col">{{ msg('column-direction-programme') }}</th>
        <th scope="col">{{ msg('column-coefficient') }}</th>
        <th scope="col">{{ msg('column-people-by') }}</th>
        <th scope="col">{{ msg('column-organisers-by') }}</th>
        <th scope="col">{{ msg('column-partnerships-by') }}</th>
        <th scope="col">{{ msg('column-partnerships-to') }}</th>
      </tr>
    </thead>
    <tbody v-for="row in rows" :key="row.key">
      <tr class="coefficients__direction">
        <th scope="row">
          <group-toggle
            v-if="row.own.length"
            :name="row.name"
            :open="opened.has(row.key)"
            :level="msg('column-direction')"
            stacked
            @toggle="toggle(row.key)"
          >
            <span class="coefficients__count">{{ msg('group-programmes', row.own.length) }}</span>
          </group-toggle>
          <template v-else>{{ row.name }}</template>
        </th>
        <td></td>
        <td>{{ decimalText(row.people) }}</td>
        <td>{{ decimalText(row.organisers) }}</td>
        <td>{{ decimalText(row.partnerships) }}</td>
        <td>{{ decimalText(row.partnershipsTo) }}</td>
      </tr>
      <template v-if="opened.has(row.key)">
        <tr v-for="one in row.own" :key="one.id" class="coefficients__programme">
          <th scope="row">{{ one.name }}</th>
          <td>{{ decimalText(one.overlap) }}</td>
          <td v-for="n in 4" :key="n"></td>
        </tr>
      </template>
    </tbody>
    <tbody v-if="untold.length">
      <template v-for="part in untold" :key="part.key">
        <tr v-for="one in part.items" :key="one.id">
          <th scope="row">{{ one.name }}</th>
          <td>{{ decimalText(one.overlap) }}</td>
          <td v-for="n in 4" :key="n"></td>
        </tr>
      </template>
    </tbody>
  </table-box>
</template>

<style scoped>
.table-box .coefficients__direction > * {
  background-color: var(--background-color-neutral-subtle);
}

.table-box .coefficients__direction > th {
  font-weight: var(--font-weight-bold);
}

.table-box .coefficients__programme > th {
  padding-inline-start: 2rem;
}

.coefficients__count {
  color: var(--color-subtle);
  font-weight: var(--font-weight-normal);
}
</style>
