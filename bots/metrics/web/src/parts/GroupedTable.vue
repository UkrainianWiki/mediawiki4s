<script setup lang="ts" generic="T extends { key: string; programme: string }">
import { computed, ref } from 'vue'

import type { ProgrammePlace } from '../api/types'
import { msg } from '../i18n/messages'
import { groupsOf } from './groups'
import GroupToggle from './GroupToggle.vue'
import TableBox from './TableBox.vue'

/**
 * A table whose rows stand under the directions and the programmes of the affiliate's
 * report. The cells of a row go in the slot, their number is that of `columns`.
 */
const props = defineProps<{
  items: T[]
  places: ProgrammePlace[]
  columns: string[]
  label: string
  /** How many rows a direction has, in words. */
  count(n: number): string
}>()

/** So many rows are seen at a glance, and need no opening. */
const few = 12

interface Programme {
  key: string
  name: string
  items: T[]
}

/** The directions that are not as they were at first. */
const turned = ref(new Set<string>())

const groups = computed(() =>
  groupsOf(props.items, props.places).map((group) => ({
    ...group,
    programmes: group.parts.flatMap(({ items }) => programmesOf(items))
  }))
)

/** `items` by their programmes, in the order of these. */
function programmesOf(items: T[]): Programme[] {
  const known = props.places.flatMap(({ id, name }) => {
    const own = items.filter(({ programme }) => programme === id)
    return own.length ? [{ key: id, name, items: own }] : []
  })
  return known.length ? known : [{ key: '', name: '', items }]
}

function isOpen({ key, name }: { key: string; name: string | null }): boolean {
  return name === null || props.items.length <= few !== turned.value.has(key)
}

function toggle(key: string): void {
  if (!turned.value.delete(key)) turned.value.add(key)
}
</script>

<template>
  <table-box :label="label" class="grouped">
    <thead>
      <tr>
        <th v-for="column in columns" :key="column" scope="col">{{ column }}</th>
      </tr>
    </thead>
    <tbody v-for="group in groups" :key="group.key">
      <tr v-if="places.length" class="grouped__direction">
        <th scope="rowgroup" :colspan="columns.length">
          <group-toggle
            v-if="group.name !== null"
            :name="group.name"
            :open="isOpen(group)"
            :level="msg('column-direction')"
            @toggle="toggle(group.key)"
          >
            <span class="grouped__count">{{ count(group.count) }}</span>
          </group-toggle>
          <template v-else>{{ msg('no-programme') }}</template>
        </th>
      </tr>
      <template v-if="isOpen(group)">
        <template v-for="programme in group.programmes" :key="programme.key">
          <tr v-if="programme.name" class="grouped__programme">
            <th scope="rowgroup" :colspan="columns.length">{{ programme.name }}</th>
          </tr>
          <tr
            v-for="item in programme.items"
            :key="item.key"
            :class="{ grouped__item: programme.name }"
          >
            <slot :item="item" />
          </tr>
        </template>
      </template>
    </tbody>
  </table-box>
</template>

<style scoped>
.grouped .grouped__direction > th,
.grouped .grouped__programme > th {
  max-width: none;
}

.grouped .grouped__direction > th {
  background-color: var(--background-color-neutral-subtle);
  font-weight: var(--font-weight-bold);
}

.grouped .grouped__programme > th {
  padding-inline-start: 2rem;
}

.grouped .grouped__item > :deep(th) {
  padding-inline-start: 3.25rem;
}

.grouped__count {
  color: var(--color-subtle);
  font-weight: var(--font-weight-normal);
}
</style>
