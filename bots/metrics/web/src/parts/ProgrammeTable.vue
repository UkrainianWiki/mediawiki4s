<script setup lang="ts">
import { computed } from 'vue'

import type { ProgrammeData } from '../api/types'
import { decimalText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import FigureCells from './FigureCells.vue'
import MeasureName from './MeasureName.vue'
import { metricsOf, metricText } from './reportTexts'
import TableBox from './TableBox.vue'

const props = defineProps<{ programmes: ProgrammeData[]; labelledby: string }>()

const metrics = computed(() => metricsOf(props.programmes.map((row) => row.figures)))
</script>

<template>
  <table-box :labelledby="labelledby">
    <thead>
      <tr>
        <th scope="col">{{ msg('column-programme') }}</th>
        <th scope="col">{{ msg('column-coefficient') }}</th>
        <th v-for="metric in metrics" :key="metric" scope="col" :abbr="metricText(metric)">
          <measure-name :metric="metric" />
        </th>
      </tr>
    </thead>
    <tbody>
      <tr v-for="row in programmes" :key="row.id">
        <th scope="row">{{ row.name }}</th>
        <td>{{ decimalText(row.overlap) }}</td>
        <figure-cells :metrics="metrics" :figures="row.figures" />
      </tr>
    </tbody>
  </table-box>
</template>
