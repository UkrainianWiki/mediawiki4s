<script setup lang="ts">
import { CdxIcon } from '@wikimedia/codex'
import { cdxIconCollapse, cdxIconExpand } from '@wikimedia/codex-icons'
import { computed, ref, useId } from 'vue'

import type { ReportData } from '../api/types'
import { daysText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import ActivityDetails from './ActivityDetails.vue'
import FigureCells from './FigureCells.vue'
import MarkWords from './MarkWords.vue'
import { metricsOf, metricText } from './reportTexts'
import TableBox from './TableBox.vue'

/** The activities counted, each of which opens to more about it. */
const props = defineProps<{ report: ReportData; labelledby: string }>()

const id = useId()
const opened = ref(new Set<string>())

const metrics = computed(() => metricsOf(props.report.activities.map((row) => row.figures)))
/** With the columns of the name and the days. */
const columns = computed(() => metrics.value.length + 2)

function toggle(activity: string): void {
  if (!opened.value.delete(activity)) opened.value.add(activity)
}
</script>

<template>
  <table-box :labelledby="labelledby">
    <thead>
      <tr>
        <th scope="col">{{ msg('column-activity') }}</th>
        <th scope="col">{{ msg('column-days') }}</th>
        <th v-for="metric in metrics" :key="metric" scope="col">{{ metricText(metric) }}</th>
      </tr>
    </thead>
    <tbody>
      <template v-for="(activity, index) in report.activities" :key="activity.id">
        <tr>
          <th scope="row">
            <button
              type="button"
              class="activities__name"
              :aria-expanded="opened.has(activity.id)"
              :aria-controls="opened.has(activity.id) ? `${id}-${index}` : undefined"
              @click="toggle(activity.id)"
            >
              <cdx-icon
                :icon="opened.has(activity.id) ? cdxIconCollapse : cdxIconExpand"
                size="x-small"
                class="activities__icon"
              />
              <span>{{ activity.name }}</span>
            </button>
            {{ ' ' }}<mark-words :marks="activity.marks" />
          </th>
          <td class="activities__days">{{ daysText(activity.start, activity.end) }}</td>
          <figure-cells :metrics="metrics" :figures="activity.figures" />
        </tr>
        <tr v-if="opened.has(activity.id)" :id="`${id}-${index}`">
          <td :colspan="columns" class="activities__more">
            <activity-details class="activities__details" :activity="activity" :report="report" />
          </td>
        </tr>
      </template>
    </tbody>
  </table-box>
</template>

<style scoped>
.activities__name {
  display: flex;
  gap: 0.375rem;
  max-width: 100%;
  padding: 0;
  border: 0;
  color: var(--color-progressive, #36c);
  background: none;
  font: inherit;
  text-align: start;
  cursor: pointer;
}

.activities__name span {
  min-width: 0;
  overflow-wrap: anywhere;
}

.activities__icon {
  flex: none;
  /* The height of a line, so that it stands at the first one. */
  height: 1lh;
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
