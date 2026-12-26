<script setup lang="ts">
import { CdxAccordion } from '@wikimedia/codex'
import { computed, useId } from 'vue'

import type { ReportData } from '../api/types'
import { instantText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import CoefficientTable from './CoefficientTable.vue'
import FailureReason from './FailureReason.vue'
import GroupedTable from './GroupedTable.vue'
import { placesOf } from './groups'
import NoteText from './NoteText.vue'
import PeopleTable from './PeopleTable.vue'
import RulesTable from './RulesTable.vue'
import TableBox from './TableBox.vue'

/** How the figures of a report came to be, and what is not in them. */
const props = defineProps<{ report: ReportData; zone: string; live: boolean }>()

const id = useId()
const whole = computed(() => props.report.whole)
/** Not of a count that has no activity yet: every one would only wait. */
const people = computed(() =>
  props.live && !props.report.activities.length ? [] : (whole.value?.people ?? [])
)
const notFollowed = computed(() =>
  props.report.notFollowed.map((one) => ({
    ...one,
    key: one.id,
    programme:
      one.programme ?? props.report.activities.find(({ id }) => id === one.id)?.programme ?? ''
  }))
)
const isMadeOf = computed(
  () => (props.report.oldestAnswer !== null && !props.live) || props.report.historyVersion !== null
)
</script>

<template>
  <!-- What is seldom looked for is folded. -->
  <section v-if="people.length">
    <h3 :id="`${id}-people`">{{ msg('heading-people') }}</h3>
    <people-table :people="people" :labelledby="`${id}-people`" />
    <p>{{ msg('people-means') }}</p>
  </section>
  <section v-if="whole?.notes.length">
    <h3 :id="`${id}-notes`">{{ msg('heading-notes') }}</h3>
    <!-- The bot writes these, unlike those of an activity, in the language of the report. -->
    <ul class="counted__list" :lang="report.from.language ?? 'en'" :aria-labelledby="`${id}-notes`">
      <li v-for="(note, index) in whole.notes" :key="index"><note-text :note="note" /></li>
    </ul>
  </section>
  <p v-if="live">{{ msg('live-later') }}</p>
  <section v-if="isMadeOf">
    <h3 :id="`${id}-made-of`">{{ msg('heading-made-of') }}</h3>
    <ul class="counted__list" :aria-labelledby="`${id}-made-of`">
      <li v-if="report.oldestAnswer !== null && !live">
        {{ msg('oldest-answer', instantText(report.oldestAnswer, zone)) }}
      </li>
      <li v-if="report.historyVersion !== null">
        {{ msg('history-version', report.historyVersion) }}
      </li>
    </ul>
  </section>
  <cdx-accordion v-if="report.elsewhere.length" class="counted__fold" heading-level="h3">
    <template #title>{{ msg('heading-elsewhere') }}</template>
    <template #description>{{ msg('group-activities', report.elsewhere.length) }}</template>
    <!-- The report does not tell their programmes. -->
    <table-box :label="msg('heading-elsewhere')">
      <thead>
        <tr>
          <th scope="col">{{ msg('column-activity') }}</th>
          <th scope="col">{{ msg('column-year') }}</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="one in report.elsewhere" :key="one.id">
          <th scope="row">{{ one.name }}</th>
          <td>{{ one.year }}</td>
        </tr>
      </tbody>
    </table-box>
  </cdx-accordion>
  <cdx-accordion v-if="notFollowed.length" class="counted__fold" heading-level="h3">
    <template #title>{{ msg('heading-not-followed') }}</template>
    <template #description>{{ msg('group-activities', notFollowed.length) }}</template>
    <grouped-table
      :items="notFollowed"
      :places="placesOf(whole)"
      :columns="[msg('column-activity'), msg('column-why')]"
      :label="msg('heading-not-followed')"
      :count="(n) => msg('group-activities', n)"
    >
      <template #default="{ item }">
        <th scope="row">{{ item.name }}</th>
        <td><failure-reason :why="item.why ?? ''" :failure="item.failure" /></td>
      </template>
    </grouped-table>
  </cdx-accordion>
  <cdx-accordion
    v-if="whole && (whole.directions.length || whole.programmes.length)"
    class="counted__fold"
    heading-level="h3"
  >
    <template #title>{{ msg('heading-coefficients') }}</template>
    <coefficient-table :whole="whole" :label="msg('heading-coefficients')" />
    <p>{{ msg('programmes-mean') }}</p>
  </cdx-accordion>
  <cdx-accordion v-if="report.rules.length" class="counted__fold" heading-level="h3">
    <template #title>{{ msg('heading-rules') }}</template>
    <rules-table :report="report" />
  </cdx-accordion>
</template>

<style scoped>
.counted__list {
  margin: 0.5rem 0;
  padding-inline-start: 1.25rem;
}

section > h3 {
  margin: 1.5rem 0 0.5rem;
  font-size: var(--font-size-large);
}

section + .counted__fold,
p + .counted__fold {
  margin-top: 1.5rem;
}
</style>
