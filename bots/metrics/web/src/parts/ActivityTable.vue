<script setup lang="ts">
import { computed, ref, useId } from 'vue'

import type { ReportData } from '../api/types'
import { daysText } from '../i18n/formats'
import { msg, type MessageKey } from '../i18n/messages'
import { useClosed } from '../state/useClosed'
import ActivityDetails from './ActivityDetails.vue'
import FigureCells from './FigureCells.vue'
import { groupsOf, placesOf } from './groups'
import GroupToggle from './GroupToggle.vue'
import MarkWords from './MarkWords.vue'
import MeasureName from './MeasureName.vue'
import { metricsOf, metricText } from './reportTexts'
import TableBox from './TableBox.vue'

/**
 * The activities counted, under the directions and the parts of the affiliate's report. Each opens
 * to more about it.
 */
const props = defineProps<{
  report: ReportData
  labelledby: string
  /** Why its people are nowhere to be read now, when they are not. */
  noPeople?: MessageKey
  /** Whether the report is that of the count that runs, which then has its people. */
  live?: boolean
}>()

const id = useId()
const opened = ref(new Set<string>())
const { isOpen, toggle: toggleGroup } = useClosed()

const places = computed(() => placesOf(props.report.whole))
const groups = computed(() => groupsOf(props.report.activities, places.value))

const metrics = computed(() => metricsOf(props.report.activities.map((row) => row.figures)))
/** With the columns of the name and the days. */
const columns = computed(() => metrics.value.length + 2)

function toggle(activity: string): void {
  if (!opened.value.delete(activity)) opened.value.add(activity)
}

function nameOf({ name }: { name: string | null }): string {
  return name ?? msg('no-programme')
}

/** Unlike a row that is not displayed, one of a closed group still counts for the columns' widths. */
function shownIf(open: boolean): { visibility?: 'collapse' } {
  return open ? {} : { visibility: 'collapse' }
}
</script>

<template>
  <table-box :labelledby="labelledby">
    <thead>
      <tr>
        <th scope="col">{{ msg('column-activity') }}</th>
        <th scope="col">{{ msg('column-days') }}</th>
        <th v-for="metric in metrics" :key="metric" scope="col" :abbr="metricText(metric)">
          <measure-name :metric="metric" />
        </th>
      </tr>
    </thead>
    <template v-for="(group, at) in groups" :key="group.key">
      <tbody v-if="group.name !== null">
        <tr>
          <th scope="rowgroup" :colspan="columns" class="activities__group">
            <group-toggle
              class="activities__sticky"
              :name="group.name"
              :open="isOpen(group.key)"
              @toggle="toggleGroup(group.key)"
            >
              <span class="activities__count">{{ msg('group-activities', group.count) }}</span>
            </group-toggle>
          </th>
        </tr>
      </tbody>
      <tbody v-for="(part, of) in group.parts" :key="part.key">
        <tr v-if="places.length" :style="shownIf(isOpen(group.key))">
          <th scope="rowgroup" :colspan="columns" class="activities__part">
            <group-toggle
              class="activities__sticky"
              :name="nameOf(part)"
              :open="isOpen(part.key)"
              @toggle="toggleGroup(part.key)"
            >
              <span class="activities__count">
                {{ msg('group-activities', part.items.length) }}
              </span>
            </group-toggle>
          </th>
        </tr>
        <template v-for="(activity, index) in part.items" :key="activity.id">
          <tr :style="shownIf(isOpen(group.key) && isOpen(part.key))">
            <th scope="row">
              <group-toggle
                :name="activity.name"
                :open="opened.has(activity.id)"
                :controls="`${id}-${at}-${of}-${index}`"
                @toggle="toggle(activity.id)"
              />
              {{ ' ' }}<mark-words :marks="activity.marks" />
            </th>
            <td class="activities__days">{{ daysText(activity.start, activity.end) }}</td>
            <figure-cells :metrics="metrics" :figures="activity.figures" />
          </tr>
          <tr
            v-if="opened.has(activity.id)"
            :id="`${id}-${at}-${of}-${index}`"
            :style="shownIf(isOpen(group.key) && isOpen(part.key))"
          >
            <td :colspan="columns" class="activities__more">
              <activity-details
                :live="live"
                class="activities__details"
                :activity="activity"
                :report="report"
                :no-people="noPeople"
              />
            </td>
          </tr>
        </template>
      </tbody>
    </template>
  </table-box>
</template>

<style scoped>
.table-box .activities__group,
.table-box .activities__part {
  max-width: none;
  font-weight: var(--font-weight-bold);
}

.table-box .activities__group {
  background-color: var(--background-color-neutral-subtle);
}

/* It stays in sight while the table is scrolled; 0.75rem is the padding of a cell. */
.activities__sticky {
  position: sticky;
  left: 0.75rem;
  width: fit-content;
}

.activities__count {
  flex: none;
  color: var(--color-subtle);
  font-weight: var(--font-weight-normal);
}

.activities__days {
  min-width: 9rem;
}

.table-box .activities__more {
  max-width: none;
}

/* It stays in sight while the table is scrolled; 0.75rem is the padding of a cell. */
.activities__details {
  position: sticky;
  left: 0.75rem;
  box-sizing: border-box;
  width: calc(100cqi - 1.5rem);
}
</style>
