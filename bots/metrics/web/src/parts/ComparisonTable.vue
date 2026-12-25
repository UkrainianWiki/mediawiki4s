<script setup lang="ts">
import type { ComparisonData, ReportData } from '../api/types'
import { numberText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { metricText, ruleText, valueText } from './reportTexts'
import TableBox from './TableBox.vue'

/** What another value of a rule would give. */
const props = defineProps<{ report: ReportData; labelledby: string }>()

function nameOf(activity: string): string {
  return props.report.activities.find(({ id }) => id === activity)?.name ?? activity
}

/** The rule of who is new decides on new editors, any other on who is an editor at all. */
function counted({ rule }: ComparisonData): string {
  return metricText(rule === 'new' ? 'new_editors' : 'editors')
}

function by(rule: string, value: string, number: number): string {
  return msg('metric-number', numberText(number), valueText(rule, value))
}
</script>

<template>
  <table-box :labelledby="labelledby">
    <thead>
      <tr>
        <th scope="col">{{ msg('column-activity') }}</th>
        <th scope="col">{{ msg('column-rule') }}</th>
        <th scope="col">{{ msg('column-compared') }}</th>
        <th scope="col">{{ msg('column-by-rule') }}</th>
        <th scope="col">{{ msg('column-by-other') }}</th>
      </tr>
    </thead>
    <tbody>
      <tr v-for="(row, index) in report.comparisons" :key="index">
        <th scope="row">{{ nameOf(row.activity) }}</th>
        <td>{{ ruleText(row.rule) }}</td>
        <td>{{ counted(row) }}</td>
        <td>{{ by(row.rule, row.value, row.byValue) }}</td>
        <td>{{ by(row.rule, row.compare, row.byCompare) }}</td>
      </tr>
    </tbody>
  </table-box>
</template>
