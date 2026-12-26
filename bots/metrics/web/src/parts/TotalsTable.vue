<script setup lang="ts">
import type { FigureData } from '../api/types'
import { msg } from '../i18n/messages'
import FigureText from './Figure.vue'
import MeasureName from './MeasureName.vue'
import { metricText } from './reportTexts'
import TableBox from './TableBox.vue'

/** The totals of the year that are not of people who took part. */
defineProps<{ figures: FigureData[]; labelledby: string }>()
</script>

<template>
  <table-box :labelledby="labelledby">
    <thead>
      <tr>
        <th scope="col">{{ msg('column-figure') }}</th>
        <th scope="col">{{ msg('column-total') }}</th>
      </tr>
    </thead>
    <tbody>
      <tr v-for="figure in figures" :key="figure.metric">
        <th scope="row" :abbr="metricText(figure.metric)">
          <measure-name :metric="figure.metric" />
        </th>
        <td><figure-text :figure="figure" /></td>
      </tr>
    </tbody>
  </table-box>
</template>
