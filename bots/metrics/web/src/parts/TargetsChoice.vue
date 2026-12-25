<script setup lang="ts">
import { CdxField, CdxSelect } from '@wikimedia/codex'
import { computed } from 'vue'

import { listText } from '../i18n/formats'
import { msg } from '../i18n/messages'

/**
 * The year whose targets a count of `year` is compared with, chosen among the `years` that have
 * some: `null` for its own, or for none when it has none.
 */
const props = defineProps<{ year: number; years: number[] }>()
const targetsOf = defineModel<number | null>({ required: true })

const hasOwn = computed(() => props.years.includes(props.year))
const label = computed(() =>
  hasOwn.value ? msg('role-targets') : msg('year-without-targets', props.year)
)

/** What is chosen, its value being that of the count's own year when there is no other. */
const items = computed(() => {
  const years = props.years.map((value) => ({
    value,
    label: hasOwn.value ? msg('targets-year', value) : msg('compare-with-targets', value)
  }))
  return hasOwn.value ? years : [{ value: props.year, label: msg('compare-with-none') }, ...years]
})

function choose(year: number): void {
  targetsOf.value = year === props.year ? null : year
}
</script>

<template>
  <p v-if="hasOwn && years.length === 1">{{ msg('targets-of-own', year) }}</p>
  <cdx-field v-else>
    <template #label>{{ label }}</template>
    <cdx-select
      :selected="targetsOf ?? year"
      :menu-items="items"
      :aria-label="label"
      @update:selected="choose"
    />
    <template #help-text>{{ msg('targets-years', listText(years.map(String))) }}</template>
  </cdx-field>
</template>
