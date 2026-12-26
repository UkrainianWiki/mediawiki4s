<script setup lang="ts">
import type { PeopleData } from '../api/types'
import { msg } from '../i18n/messages'
import FigureText from './Figure.vue'
import MeasureName from './MeasureName.vue'
import { metricText } from './reportTexts'
import TableBox from './TableBox.vue'

/** The people of the year, counted in three ways. */
defineProps<{ people: PeopleData[]; labelledby: string }>()
</script>

<template>
  <table-box :labelledby="labelledby">
    <thead>
      <tr>
        <th scope="col">{{ msg('column-figure') }}</th>
        <th scope="col">{{ msg('column-sum') }}</th>
        <th scope="col">{{ msg('column-method') }}</th>
        <th scope="col">{{ msg('column-exact') }}</th>
      </tr>
    </thead>
    <tbody>
      <tr v-for="row in people" :key="row.metric">
        <th scope="row" :abbr="metricText(row.metric)"><measure-name :metric="row.metric" /></th>
        <td><figure-text :figure="row.sum" /></td>
        <td><figure-text :figure="row.method" /></td>
        <td><figure-text :figure="row.exact" /></td>
      </tr>
    </tbody>
  </table-box>
</template>
