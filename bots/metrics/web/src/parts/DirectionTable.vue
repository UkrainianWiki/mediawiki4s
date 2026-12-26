<script setup lang="ts">
import { computed } from 'vue'

import type { DirectionData } from '../api/types'
import { decimalText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import FigureCells from './FigureCells.vue'
import MeasureName from './MeasureName.vue'
import { metricsOf, metricText } from './reportTexts'
import TableBox from './TableBox.vue'

const props = defineProps<{ directions: DirectionData[]; labelledby: string }>()

const metrics = computed(() => metricsOf(props.directions.map((row) => row.figures)))
</script>

<template>
  <table-box :labelledby="labelledby">
    <thead>
      <tr>
        <th scope="col">{{ msg('column-direction') }}</th>
        <th scope="col">{{ msg('role-programmes') }}</th>
        <th scope="col">{{ msg('column-people-by') }}</th>
        <th scope="col">{{ msg('column-organisers-by') }}</th>
        <th scope="col">{{ msg('column-partnerships-by') }}</th>
        <th scope="col">{{ msg('column-partnerships-to') }}</th>
        <th v-for="metric in metrics" :key="metric" scope="col" :abbr="metricText(metric)">
          <measure-name :metric="metric" />
        </th>
      </tr>
    </thead>
    <tbody>
      <tr v-for="row in directions" :key="row.id">
        <th scope="row">{{ row.name }}</th>
        <td>{{ row.programmes.join(', ') }}</td>
        <td>{{ decimalText(row.people) }}</td>
        <td>{{ decimalText(row.organisers) }}</td>
        <td>{{ decimalText(row.partnerships) }}</td>
        <td>{{ decimalText(row.partnershipsTo) }}</td>
        <figure-cells :metrics="metrics" :figures="row.figures" />
      </tr>
    </tbody>
  </table-box>
</template>
