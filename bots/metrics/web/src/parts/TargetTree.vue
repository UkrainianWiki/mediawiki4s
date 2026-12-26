<script setup lang="ts">
import { CdxCheckbox } from '@wikimedia/codex'
import { computed, ref, useId } from 'vue'

import type { ProgrammePlace } from '../api/types'
import { msg } from '../i18n/messages'
import { useClosed } from '../state/useClosed'
import FigureText from './Figure.vue'
import { groupsOf, type Part } from './groups'
import GroupToggle from './GroupToggle.vue'
import MarkWords from './MarkWords.vue'
import MeasureName from './MeasureName.vue'
import { isToCome, metricsOf, metricText } from './reportTexts'
import TableBox from './TableBox.vue'
import TargetFigure from './TargetFigure.vue'
import { isBehind, type TargetCell, type TargetRow } from './targetRows'

/**
 * What was reached of the targets: the whole year, and under the directions and the sections of the
 * affiliate's report the programmes, each of which opens to its activities. It shows the figures it
 * is given, wherever they come from.
 */
const props = defineProps<{
  whole?: TargetRow
  programmes: TargetRow[]
  places: ProgrammePlace[]
  /** The year of the figures. */
  year: number
  /** The year of the targets, when it is another. */
  of?: number
  /** The id of the element that names it. */
  labelledby?: string
  label?: string
  /** Whether a count still adds to it: what is behind its target is then not known yet. */
  live?: boolean
}>()

const id = useId()
const onlyBehind = ref(false)
/** The directions and the programmes that a person has opened. */
const opened = ref(new Set<string>())
/** The sections closed, and the directions while only what is behind is shown. */
const sections = useClosed()
const found = useClosed()

const rows = computed(() => [...(props.whole ? [props.whole] : []), ...props.programmes])
const metrics = computed(() =>
  metricsOf(rows.value.map(({ cells }) => cells.map(({ figure }) => figure)))
)
/** With the column of the name. */
const columns = computed(() => metrics.value.length + 1)

const shownWhole = computed(() => (props.whole && isShown(props.whole) ? props.whole : undefined))
const groups = computed(() => groupsOf(props.programmes.filter(isShown), props.places))

function isShown({ cells }: TargetRow): boolean {
  return !onlyBehind.value || cells.some(isBehind)
}

/** What is behind is to be seen at once. */
function isOpen({ key, name }: { key: string; name: string | null }): boolean {
  if (name === null) return true
  return onlyBehind.value ? found.isOpen(key) : opened.value.has(key)
}

function toggleDirection(key: string): void {
  if (onlyBehind.value) found.toggle(key)
  else toggle(key)
}

function toggle(key: string): void {
  if (!opened.value.delete(key)) opened.value.add(key)
}

/** Whether the part is a section; else it is a programme by itself, or those without a place. */
function isSection({ items }: Part<TargetRow>): boolean {
  const place = props.places.find((one) => one.id === items[0]?.programme)
  return (place?.section ?? null) !== null
}

function cellOf(row: TargetRow, metric: string): TargetCell | undefined {
  const cell = row.cells.find(({ figure }) => figure.metric === metric)
  // Only a target has to be told that nothing was there to count.
  return cell && hasNothing(row, cell) && cell.target === null ? undefined : cell
}

/** An activity that failed or had not begun leaves a mark. */
function hasNothing(row: TargetRow, { figure }: TargetCell): boolean {
  return (
    row.programme !== '' && !hasActivities(row) && figure.value === null && !figure.marks.length
  )
}

function hasActivities({ activities, pending }: TargetRow): boolean {
  return activities.length > 0 || Boolean(pending?.length)
}

/** What to say in place of a figure that there is not. */
function insteadOf(row: TargetRow, cell: TargetCell): string | undefined {
  if (cell.figure.value !== null) return undefined
  if (isToCome(cell.figure)) return msg('activity-waiting')
  return hasNothing(row, cell) ? msg('nothing-counted', props.year) : undefined
}
</script>

<template>
  <cdx-checkbox v-if="!live" v-model="onlyBehind">{{ msg('targets-behind') }}</cdx-checkbox>
  <p v-if="!shownWhole && !groups.length">{{ msg('targets-none-behind') }}</p>
  <table-box v-else class="targets" :labelledby="labelledby" :label="label">
    <thead role="rowgroup">
      <tr role="row">
        <th role="columnheader" scope="col">{{ msg('column-programme') }}</th>
        <th
          v-for="metric in metrics"
          :key="metric"
          role="columnheader"
          scope="col"
          :abbr="metricText(metric)"
        >
          <measure-name :metric="metric" />
        </th>
      </tr>
    </thead>
    <tbody v-if="shownWhole" role="rowgroup">
      <tr role="row">
        <th role="rowheader" scope="row" class="targets__whole">{{ shownWhole.name }}</th>
        <td
          v-for="metric in metrics"
          :key="metric"
          role="cell"
          :data-measure="metricText(metric)"
        >
          <target-figure
            v-if="cellOf(shownWhole, metric)"
            :cell="cellOf(shownWhole, metric)!"
            :whose="shownWhole.name"
            :of="of"
            :nothing="insteadOf(shownWhole, cellOf(shownWhole, metric)!)"
          />
        </td>
      </tr>
    </tbody>
    <template v-for="(group, at) in groups" :key="group.key">
      <tbody v-if="places.length" role="rowgroup">
        <tr role="row">
          <th role="rowheader" scope="rowgroup" :colspan="columns" class="targets__direction">
            <group-toggle
              v-if="group.name !== null"
              class="targets__sticky"
              :name="group.name"
              :open="isOpen(group)"
              @toggle="toggleDirection(group.key)"
            >
              <span class="targets__count">{{ msg('group-programmes', group.count) }}</span>
            </group-toggle>
            <template v-else>{{ msg('no-programme') }}</template>
          </th>
        </tr>
      </tbody>
      <template v-if="isOpen(group)">
        <tbody v-for="(part, nthPart) in group.parts" :key="part.key" role="rowgroup">
          <tr v-if="isSection(part)" role="row">
            <th role="rowheader" scope="rowgroup" :colspan="columns" class="targets__section">
              <group-toggle
                class="targets__sticky"
                :name="part.name ?? ''"
                :open="sections.isOpen(part.key)"
                @toggle="sections.toggle(part.key)"
              >
                <span class="targets__count">{{ msg('group-programmes', part.items.length) }}</span>
              </group-toggle>
            </th>
          </tr>
          <template v-if="sections.isOpen(part.key)">
            <template v-for="(row, index) in part.items" :key="row.programme">
              <tr role="row">
                <th role="rowheader" scope="row" class="targets__programme">
                  <group-toggle
                    v-if="hasActivities(row)"
                    :name="row.name"
                    :open="opened.has(row.programme)"
                    :controls="`${id}-${at}-${nthPart}-${index}-0`"
                    @toggle="toggle(row.programme)"
                  />
                  <span v-else class="targets__alone">{{ row.name }}</span>
                </th>
                <td
                  v-for="metric in metrics"
                  :key="metric"
                  role="cell"
                  :data-measure="metricText(metric)"
                >
                  <target-figure
                    v-if="cellOf(row, metric)"
                    :cell="cellOf(row, metric)!"
                    :whose="row.name"
                    :of="of"
                    :nothing="insteadOf(row, cellOf(row, metric)!)"
                  />
                </td>
              </tr>
              <template v-if="opened.has(row.programme)">
                <tr
                  v-for="(activity, nth) in row.activities"
                  :id="`${id}-${at}-${nthPart}-${index}-${nth}`"
                  :key="activity.id"
                  role="row"
                >
                  <th role="rowheader" scope="row" class="targets__activity">
                    {{ activity.name }}{{ ' ' }}<mark-words :marks="activity.marks" />
                  </th>
                  <td
                    v-for="metric in metrics"
                    :key="metric"
                    role="cell"
                    :data-measure="metricText(metric)"
                  >
                    <template v-for="figure in activity.figures" :key="figure.metric">
                      <figure-text v-if="figure.metric === metric" :figure="figure" />
                    </template>
                  </td>
                </tr>
                <tr
                  v-for="(activity, nth) in row.pending"
                  :id="`${id}-${at}-${nthPart}-${index}-${row.activities.length + nth}`"
                  :key="activity.id"
                  role="row"
                >
                  <th role="rowheader" scope="row" class="targets__activity">{{ activity.name }}</th>
                  <td role="cell" :colspan="metrics.length" class="targets__far">
                    {{ activity.far }}
                  </td>
                </tr>
              </template>
            </template>
          </template>
        </tbody>
      </template>
    </template>
  </table-box>
  <p v-if="shownWhole || groups.length">{{ msg('targets-empty-cell') }}</p>
</template>

<style scoped>
.table-box .targets__direction,
.table-box .targets__section {
  max-width: none;
  font-weight: var(--font-weight-bold);
}

.table-box .targets__direction {
  background-color: var(--background-color-neutral-subtle);
}

.table-box th.targets__whole {
  font-weight: var(--font-weight-bold);
}

.table-box .targets__section {
  padding-inline-start: 1.25rem;
}

.table-box .targets__programme {
  padding-inline-start: 2rem;
}

/* As far as the name of a programme that has the sign to open it. */
.targets__alone {
  display: block;
  padding-inline-start: 1.125rem;
}

.table-box .targets__activity {
  padding-inline-start: 3.75rem;
  color: var(--color-subtle);
}

.table-box .targets__far {
  max-width: none;
  color: var(--color-subtle);
}

/* It stays in sight while the table is scrolled; 0.75rem is the padding of a cell. */
.targets__sticky {
  position: sticky;
  left: 0.75rem;
  width: fit-content;
}

.targets__count {
  flex: none;
  color: var(--color-subtle);
  font-weight: var(--font-weight-normal);
}

/*
 * In a narrow window the cells are under each other in their row, each with its measure's name. A
 * table's parts shown as blocks lose their roles in some browsers, so the template writes them out.
 */
@container (max-width: 32rem) {
  .targets :deep(thead) {
    display: none;
  }

  .targets tr,
  .targets tbody,
  .targets th,
  .targets td {
    display: block;
  }

  .targets.table-box th,
  .targets.table-box td {
    max-width: none;
    border-width: 0;
  }

  .targets tr {
    border-bottom: 1px solid var(--border-color-subtle);
  }

  .targets.table-box td {
    padding-block: 0.25rem;
    padding-inline-start: 3rem;
  }

  .targets td::before {
    content: attr(data-measure);
    display: block;
    color: var(--color-subtle);
  }

  .targets td:empty {
    display: none;
  }
}
</style>
