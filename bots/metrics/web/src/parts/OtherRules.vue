<script setup lang="ts">
import { computed } from 'vue'

import type { ComparisonData, ReportData } from '../api/types'
import { numberText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import GroupedTable from './GroupedTable.vue'
import { placesOf } from './groups'
import { isDifferent, metricText, ruleText, valueText } from './reportTexts'

/** What another value of a rule would give, where that is not the same. */
const props = defineProps<{ report: ReportData }>()

const places = computed(() => placesOf(props.report.whole))
const items = computed(() =>
  props.report.comparisons.filter(isDifferent).map((comparison, index) => {
    const activity = props.report.activities.find(({ id }) => id === comparison.activity)
    return {
      ...comparison,
      key: `${index}`,
      name: activity?.name ?? comparison.activity,
      programme: activity?.programme ?? ''
    }
  })
)
const same = computed(() => props.report.comparisons.length - items.value.length)
const columns = computed(() => [
  msg('column-activity'),
  msg('column-rule'),
  msg('column-compared'),
  msg('column-by-rule'),
  msg('column-by-other')
])

/** The rule of who is new decides on new editors, any other on who is an editor at all. */
function counted({ rule }: ComparisonData): string {
  return metricText(rule === 'new' ? 'new_editors' : 'editors')
}

function by(rule: string, value: string, number: number): string {
  return msg('metric-number', numberText(number), valueText(rule, value))
}
</script>

<template>
  <grouped-table
    v-if="items.length"
    :items="items"
    :places="places"
    :columns="columns"
    :label="msg('heading-compared')"
    :count="(n) => msg('group-comparisons', n)"
  >
    <template #default="{ item }">
      <th scope="row">{{ item.name }}</th>
      <td>{{ ruleText(item.rule) }}</td>
      <td>{{ counted(item) }}</td>
      <td>{{ by(item.rule, item.value, item.byValue) }}</td>
      <td>{{ by(item.rule, item.compare, item.byCompare) }}</td>
    </template>
  </grouped-table>
  <p v-if="same">{{ msg('comparisons-same', same) }}</p>
</template>
