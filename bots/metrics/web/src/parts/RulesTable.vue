<script setup lang="ts">
import type { ReportData } from '../api/types'
import { msg } from '../i18n/messages'
import { ruleText, valueText } from './reportTexts'
import TableBox from './TableBox.vue'

/** The rules by which the year was counted. */
const props = defineProps<{ report: ReportData }>()

/** The programme or the activity that a rule is of. */
function scopeText(scope: string): string {
  if (scope === '') return msg('all-activities')
  const { activities, notCounted, elsewhere, whole } = props.report
  const named = [...(whole?.programmes ?? []), ...activities, ...notCounted, ...elsewhere]
  return named.find(({ id }) => id === scope)?.name ?? scope
}
</script>

<template>
  <table-box :label="msg('heading-rules')">
    <thead>
      <tr>
        <th scope="col">{{ msg('column-scope') }}</th>
        <th scope="col">{{ msg('column-rule') }}</th>
        <th scope="col">{{ msg('column-setting') }}</th>
        <th scope="col">{{ msg('column-origin') }}</th>
      </tr>
    </thead>
    <tbody>
      <tr v-for="(row, index) in report.rules" :key="index">
        <th scope="row">{{ scopeText(row.scope) }}</th>
        <td>{{ ruleText(row.rule) }}</td>
        <td>{{ valueText(row.rule, row.value) }}</td>
        <td>{{ msg(row.builtIn ? 'rule-built-in' : 'rule-own') }}</td>
      </tr>
    </tbody>
  </table-box>
</template>
