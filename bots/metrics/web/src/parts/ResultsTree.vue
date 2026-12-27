<script setup lang="ts">
import { CdxButton, CdxCheckbox } from '@wikimedia/codex'
import { computed, useId } from 'vue'

import type { ActivityData, FigureData, ProgrammePlace, ReportData } from '../api/types'
import { daysText } from '../i18n/formats'
import { msg, type MessageKey } from '../i18n/messages'
import type { Tree } from '../state/useTree'
import ActivityDetails from './ActivityDetails.vue'
import Bases, { type CountedFigure } from './Bases.vue'
import BudgetLinks from './BudgetLinks.vue'
import FailureReason from './FailureReason.vue'
import FigureText from './Figure.vue'
import { groupsOf, keyOf, type Part } from './groups'
import GroupToggle from './GroupToggle.vue'
import MarkWords from './MarkWords.vue'
import MeasureName from './MeasureName.vue'
import { groupText, isToCome, kindOf, metricText } from './reportTexts'
import TableBox from './TableBox.vue'
import TargetFigure from './TargetFigure.vue'
import {
  type ColumnGroup,
  hasNothing,
  mayBeBehind,
  programmeKey,
  type TargetCell,
  type TargetRow,
  type TreeActivity,
  type TreeRows
} from './targetRows'

/**
 * The figures of a report in one table: the whole year, and under the directions and the sections of
 * the affiliate's report the programmes, each of which opens to its activities, and an activity to
 * more about it. It shows the rows and the columns it is given; what is open is kept in `tree`.
 */
const props = defineProps<{
  rows: TreeRows
  places: ProgrammePlace[]
  columns: ColumnGroup[]
  tree: Tree
  /** Not there for a year that was not counted, of which only what is published is shown. */
  report?: ReportData
  /** Tells one report from another: the people of an activity are only of the report they are in. */
  reportKey: string
  /** The year of the targets, when it is another. */
  of?: number
  label: string
  /** Why the people are nowhere to be read now, when they are not. */
  noPeople?: MessageKey
  /** Whether a count still adds to it: what is behind its target is then not known yet. */
  live?: boolean
  /** Whether it has more columns than a window has room for, and scrolls by itself. */
  wide?: boolean
  /** Another tab that has a target behind, where this one has none. */
  behindIn?: { name: string; label: string }
}>()
const emit = defineEmits<{ open: [tab: string] }>()

/** A row of the table; the kind says what stands in it. */
interface Line {
  key: string
  kind: 'whole' | 'direction' | 'heading' | 'section' | 'programme' | 'more' | 'activity' | 'details'
  name: string
  /** How many steps it is set in; 0.75rem is the padding of a cell. */
  depth: number
  /** How many things it has, in words. */
  count?: string
  /** There when it opens and closes. */
  toggle?: { isOpen: boolean; level?: string; act(): void }
  /** The id of the programme that it is the row of. */
  programme?: string
  /** The figures; a row without them has its name over all columns. */
  cells?: TargetCell[]
  /** What to say of a target when nothing was there to count. */
  nothing?: string
  activity?: TreeActivity
}

/** Rows that belong together; the key stays when other rows come among them. */
interface Block {
  key: string
  lines: Line[]
}

const id = useId()
const { onlyBehind } = props.tree

const metrics = computed(() => props.columns.flatMap((group) => group.metrics))
const hasTargets = computed(() =>
  [...(props.rows.whole ? [props.rows.whole] : []), ...props.rows.programmes].some(({ cells }) =>
    cells.some(({ figure, target }) => target !== null && metrics.value.includes(figure.metric))
  )
)
/** Whether only what is behind its target is shown, which another tab may have asked for. */
const behind = computed(() => onlyBehind.value && !props.live && hasTargets.value)
const groups = computed(() => groupsOf(props.rows.programmes.filter(isShown), props.places))

/** The rows as they stand, those of a direction together. */
const blocks = computed<Block[]>(() => {
  const { whole, directions, loose } = props.rows
  const first: Line[] =
    whole && isShown(whole)
      ? [{ key: 'whole', kind: 'whole', name: whole.name, depth: 0, cells: whole.cells }]
      : []
  const others = groups.value.find(({ direction }) => direction === null)
  const untold: Line[] = others && directions.length ? [heading('programmes-no-direction')] : []
  const undirected = (others?.parts ?? []).flatMap(({ items }) => programmesLines(items, 0))
  return [
    { key: 'whole', lines: first },
    ...directions.map((one) => ({ key: keyOf('direction', one.id), lines: directionLines(one) })),
    { key: 'no-direction', lines: [...untold, ...undirected] },
    ...(behind.value ? [] : loose.map((one) => ({ key: one.key, lines: looseLines(one) })))
  ].filter(({ lines }) => lines.length)
})

/** The figures of people in the rows that are shown; one not known counts only beside a target. */
const people = computed<CountedFigure[]>(() => {
  const isShownHere = (metric: string) => kindOf(metric) === 'people' && metrics.value.includes(metric)
  return blocks.value.flatMap(({ lines }) =>
    lines.flatMap<CountedFigure>(({ kind, name, programme, cells = [], activity }) => {
      if (kind === 'activity') {
        return (activity?.data?.figures ?? [])
          .filter(({ metric, value }) => value !== null && isShownHere(metric))
          .map(({ metric }) => ({ metric, row: name, level: kind }))
      }
      if (kind !== 'whole' && kind !== 'direction' && kind !== 'programme') return []
      return cells
        .filter(({ figure, target }) => (figure.value ?? target) !== null)
        .filter(({ figure }) => isShownHere(figure.metric))
        .map(({ figure, basis, isEstimate }) => ({
          metric: figure.metric,
          row: programme === undefined ? name : fullName(programme, name),
          level: kind,
          basis,
          isEstimate
        }))
    })
  )
})

/** The name of a programme, after that of its direction where another has the same name. */
function fullName(programme: string, name: string): string {
  const isAlone = props.rows.programmes.filter((one) => one.name === name).length === 1
  const place = props.places.find(({ id }) => id === programme)
  return isAlone || !place ? name : `${place.directionName}: ${name}`
}

/** Whether a direction has no figure in some columns only since such are not counted for it. */
const lacksPages = computed(
  () =>
    props.rows.directions.length > 0 &&
    props.columns.some(
      ({ kind, metrics }) =>
        kind === 'pages' &&
        !props.rows.directions.some(({ cells }) =>
          cells.some(({ figure }) => metrics.includes(figure.metric))
        )
    )
)

function isShown({ cells }: TargetRow): boolean {
  if (!behind.value) return true
  return cells.some((cell) => metrics.value.includes(cell.figure.metric) && mayBeBehind(cell))
}

function heading(name: MessageKey): Line {
  return { key: name, kind: 'heading', name: msg(name), depth: 0 }
}

function directionLines({ id, name, cells }: TreeRows['directions'][number]): Line[] {
  const group = groups.value.find(({ direction }) => direction === id)
  const line: Line = { key: keyOf(id), kind: 'direction', name, depth: 0, cells }
  if (!group) return behind.value ? [] : [line]
  const { key, count } = group
  const isOpen = props.tree.isDirectionOpen(key, behind.value)
  const act = (): void => props.tree.toggleDirection(key, behind.value)
  const toggle = { isOpen, level: msg('column-direction'), act }
  const parts = isOpen ? group.parts.flatMap(partLines) : []
  const folded = group.parts.flatMap(({ items }) => items.filter(hasNothing))
  return [
    { ...line, count: msg('group-programmes', count), toggle },
    ...parts,
    ...(isOpen ? foldedLines(folded, key) : [])
  ]
}

/**
 * The programmes of a section below its name, which is there also when they are all folded, or a
 * programme that is in none.
 */
function partLines({ key, name, items }: Part<TargetRow>): Line[] {
  const place = props.places.find((one) => one.id === items[0]?.programme)
  const shown = items.filter((row) => !hasNothing(row))
  if (place?.section === null) return programmesLines(shown, 1)
  return [{ key, kind: 'section', name: name ?? '', depth: 1 }, ...programmesLines(shown, 2)]
}

/** The programmes of a direction that have nothing to show, as one row that opens to them. */
function foldedLines(rows: TargetRow[], direction: string): Line[] {
  if (!rows.length) return []
  const key = foldedKey(direction)
  const isOpen = props.tree.isOpen(key)
  const name = msg('programmes-folded', rows.length)
  const toggle = { isOpen, act: () => props.tree.toggle(key) }
  return [
    { key, kind: 'more', name, depth: 1, toggle },
    ...(isOpen ? programmesLines(rows, 2) : [])
  ]
}

function foldedKey(direction: string): string {
  return keyOf('folded', direction)
}

function programmesLines(rows: TargetRow[], depth: number): Line[] {
  return rows.flatMap((row) => {
    const { programme, name, cells, activities } = row
    const key = programmeKey(programme)
    const line: Line = { key, kind: 'programme', name, depth, programme, cells }
    if (!activities.length) {
      return [{ ...line, nothing: msg('nothing-counted', props.report?.year ?? '') }]
    }
    const isOpen = props.tree.isOpen(key)
    const toggle = { isOpen, level: msg('column-programme'), act: () => props.tree.toggle(key) }
    return [
      { ...line, count: msg('group-activities', activities.length), toggle },
      ...(isOpen ? activitiesLines(activities, depth + 1) : [])
    ]
  })
}

function looseLines({ key, name, activities }: TreeRows['loose'][number]): Line[] {
  if (name === undefined) return activitiesLines(activities, 0)
  const isOpen = props.tree.isOpen(key)
  const count = msg('group-activities', activities.length)
  const toggle = { isOpen, act: () => props.tree.toggle(key) }
  return [
    { key, kind: 'more', name, depth: 0, count, toggle },
    ...(isOpen ? activitiesLines(activities, 1) : [])
  ]
}

function activitiesLines(activities: TreeActivity[], depth: number): Line[] {
  return activities.flatMap((activity) => {
    const { id, name, data } = activity
    const key = keyOf('activity', id)
    const line: Line = { key, kind: 'activity', name, depth, activity }
    if (!data) return [line]
    const isOpen = props.tree.isOpen(key)
    const toggle = { isOpen, level: msg('column-activity'), act: () => props.tree.toggle(key) }
    const details: Line = { ...line, key: keyOf('details', props.reportKey, id), kind: 'details' }
    return [{ ...line, toggle }, ...(isOpen ? [details] : [])]
  })
}

/** All that opens but the activities: more about each is asked for one by one. */
function openAll(): void {
  const { programmes, loose } = props.rows
  const directions = groups.value.map(({ key }) => key)
  const others = [
    ...programmes.map(({ programme }) => programmeKey(programme)),
    ...loose.map(({ key }) => key),
    ...directions.map(foldedKey)
  ]
  props.tree.open(directions, others, behind.value)
}

function closeAll(): void {
  props.tree.closeAll(
    groups.value.map(({ key }) => key),
    behind.value
  )
}

function cellOf({ cells }: Line, metric: string): TargetCell | undefined {
  return cells?.find(({ figure }) => figure.metric === metric)
}

function figureOf({ figures }: ActivityData, metric: string): FigureData | undefined {
  return figures.find((figure) => figure.metric === metric)
}

/** What to say in place of a figure that there is not. */
function insteadOf({ nothing }: Line, cell: TargetCell): string | undefined {
  const { figure, target, published } = cell
  if (figure.value !== null) return undefined
  if (published && !figure.marks.length) return msg('cell-not-counted')
  if (isToCome(figure)) return msg('activity-waiting')
  // An activity that failed or had not begun leaves a mark.
  return target !== null && !figure.marks.length ? nothing : undefined
}
</script>

<template>
  <div class="tree__choices">
    <cdx-button weight="quiet" @click="openAll">{{ msg('open-all') }}</cdx-button>
    <cdx-button weight="quiet" @click="closeAll">{{ msg('close-all') }}</cdx-button>
    <cdx-checkbox v-if="hasTargets && !live" v-model="onlyBehind">
      {{ msg('targets-behind') }}
    </cdx-checkbox>
  </div>
  <p v-if="!blocks.length">
    {{ msg('targets-none-behind') }}
    <template v-if="behindIn">
      {{ msg('targets-behind-elsewhere') }}
      <a
        class="page__link"
        :href="`#results/${behindIn.name}`"
        @click.prevent="emit('open', behindIn.name)"
        >{{ behindIn.label }}</a
      >
    </template>
  </p>
  <div v-else class="tree__room">
    <table-box class="tree" :class="wide ? 'tree--wide' : 'tree--fitted'" :label="label">
      <thead role="rowgroup">
        <tr role="row">
          <th
            role="columnheader"
            scope="col"
            class="tree__first"
            :rowspan="columns.length > 1 ? 2 : undefined"
          >
            {{ msg(rows.programmes.length ? 'column-tree' : 'column-activity') }}
          </th>
          <template v-if="columns.length > 1">
            <th
              v-for="group in columns"
              :key="group.kind"
              role="columnheader"
              scope="colgroup"
              class="tree__kind"
              :colspan="group.metrics.length"
            >
              <span class="tree__sticky">{{ groupText(group) }}</span>
            </th>
          </template>
          <template v-else>
            <th
              v-for="metric in metrics"
              :key="metric"
              role="columnheader"
              scope="col"
              :abbr="metricText(metric)"
            >
              <measure-name :metric="metric" />
            </th>
          </template>
        </tr>
        <tr v-if="columns.length > 1" role="row">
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
      <tbody v-for="({ key, lines }, block) in blocks" :key="key" role="rowgroup">
        <tr
          v-for="(line, at) in lines"
          :id="`${id}-${block}-${at}`"
          :key="line.key"
          role="row"
          :data-row="line.key"
          :class="`tree__row--${line.kind}`"
        >
          <td
            v-if="line.kind === 'details'"
            role="cell"
            :colspan="metrics.length + 1"
            class="tree__over"
          >
            <activity-details
              class="tree__details"
              :live="live"
              :activity="line.activity!.data!"
              :report="report!"
              :no-people="noPeople"
            />
          </td>
          <template v-else>
            <th
              role="rowheader"
              :scope="line.cells || line.activity ? 'row' : 'rowgroup'"
              :colspan="line.cells || line.activity ? undefined : metrics.length + 1"
              :class="['tree__name', { tree__over: !line.cells && !line.activity }]"
              :style="{ paddingInlineStart: `${0.75 + 1.25 * line.depth}rem` }"
            >
              <div class="tree__sticky">
                <group-toggle
                  v-if="line.toggle"
                  :name="line.name"
                  :open="line.toggle.isOpen"
                  :level="line.toggle.level"
                  :stacked="line.kind !== 'more'"
                  :controls="`${id}-${block}-${at + 1}`"
                  @toggle="line.toggle.act()"
                >
                  <span v-if="line.count" class="tree__count">{{ line.count }}</span>
                </group-toggle>
                <span
                  v-else
                  class="tree__alone"
                  :data-lost="line.activity?.lost && ''"
                  :tabindex="line.cells || line.activity?.lost ? -1 : undefined"
                  >{{ line.name }}</span
                >
                <span v-if="line.activity?.data" class="tree__days">
                  {{ ' ' }}<mark-words :marks="line.activity.data.marks" />{{ ' ' }}
                  {{ daysText(line.activity.data.start, line.activity.data.end) }}
                </span>
                <budget-links
                  v-if="line.programme !== undefined || line.activity"
                  :programme="line.programme"
                  :activity="line.activity?.id"
                  :whose="line.name"
                  :year="report?.year"
                />
              </div>
            </th>
            <template v-if="line.cells || line.activity?.data">
              <td
                v-for="metric in metrics"
                :key="metric"
                role="cell"
                :data-measure="metricText(metric)"
              >
                <target-figure
                  v-if="cellOf(line, metric)"
                  :cell="cellOf(line, metric)!"
                  :whose="line.name"
                  :of="of"
                  :nothing="insteadOf(line, cellOf(line, metric)!)"
                />
                <figure-text
                  v-else-if="line.activity?.data && figureOf(line.activity.data, metric)"
                  :figure="figureOf(line.activity.data, metric)!"
                />
              </td>
            </template>
            <td
              v-else-if="line.activity"
              role="cell"
              :colspan="metrics.length || undefined"
              class="tree__over tree__far"
            >
              <span class="tree__sticky">
                <template v-if="!line.activity.lost">{{ line.activity.far }}</template>
                <template v-else-if="line.activity.lost.why === null">
                  {{ msg('activity-not-begun') }}
                </template>
                <template v-else>
                  <template v-if="line.activity.lost.failure !== 'skipped'">
                    {{ msg('not-counted-why') }}{{ ' ' }}
                  </template>
                  <failure-reason
                    :why="line.activity.lost.why"
                    :failure="line.activity.lost.failure"
                  />
                </template>
              </span>
            </td>
          </template>
        </tr>
      </tbody>
    </table-box>
  </div>
  <template v-if="blocks.length">
    <bases :figures="people" />
    <p>{{ msg('targets-empty-cell') }}</p>
    <p v-if="lacksPages">{{ msg('directions-no-pages') }}</p>
  </template>
</template>

<style scoped>
/* Whether the rows are a table or cards goes by the width that is there for them. */
.tree__room {
  container: results / inline-size;
}

.tree__choices {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.25rem 0.75rem;
  margin-top: 0.75rem;
}

.tree__choices > * {
  margin: 0;
}

.tree.table-box .tree__over {
  max-width: none;
}

.tree.table-box .tree__row--whole > th,
.tree.table-box .tree__row--direction > th,
.tree.table-box .tree__row--heading > th,
.tree.table-box .tree__row--section > th {
  font-weight: var(--font-weight-bold);
}

.tree.table-box .tree__row--direction > * {
  background-color: var(--background-color-neutral-subtle);
}

.tree__count,
.tree__days,
.tree__far {
  color: var(--color-subtle);
  font-weight: var(--font-weight-normal);
}

.tree__days {
  display: block;
  padding-inline-start: 1.125rem;
}

/* As far as the name of what has the sign to open it. */
.tree__alone {
  display: block;
  padding-inline-start: 1.125rem;
}

.tree__row--whole .tree__alone,
.tree__row--heading .tree__alone,
.tree__row--section .tree__alone {
  padding-inline-start: 0;
}

/* It stays in sight while the table is scrolled; 0.75rem is the padding of a cell. */
.tree__details {
  position: sticky;
  left: 0.75rem;
  box-sizing: border-box;
  width: calc(100cqi - 1.5rem);
}

/* All columns at once, in a window that has room for them. */
@container results (min-width: 56rem) {
  .tree--fitted > :deep(table) {
    font-size: var(--font-size-small);
  }

  /* Not those of a table in an open activity. */
  .tree--fitted.table-box > :deep(table > * > tr > th),
  .tree--fitted.table-box > :deep(table > * > tr > td) {
    min-width: 0;
    padding-inline-end: 0.25rem;
  }

  .tree--fitted.table-box > table > thead > tr > .tree__first {
    width: 14rem;
    min-width: 12rem;
  }

  .tree--fitted > :deep(table > thead .measure-name__end) {
    white-space: normal;
  }
}

/* The names stay at the left and the headings at the top, so it scrolls both ways by itself. */
@container results (width > 32rem) {
  .tree--wide {
    max-height: 85vh;
    overflow: auto;
  }

  .tree--wide thead {
    position: sticky;
    top: 0;
    z-index: 2;
    background-color: var(--background-color-base);
  }

  .tree--wide thead th {
    background-color: var(--background-color-base);
  }

  .tree--wide .tree__name:not(.tree__over),
  .tree--wide .tree__first {
    position: sticky;
    left: 0;
    z-index: 1;
  }

  .tree--wide.table-box .tree__name:not(.tree__over),
  .tree--wide.table-box .tree__first {
    box-sizing: border-box;
    width: 17.5rem;
    min-width: 17.5rem;
    max-width: 17.5rem;
  }

  .tree--wide .tree__name:not(.tree__over) {
    background-color: var(--background-color-base);
  }

  .tree--wide .tree__row--direction .tree__name:not(.tree__over) {
    background-color: var(--background-color-neutral-subtle);
  }

  .tree--wide .tree__kind .tree__sticky,
  .tree--wide .tree__over .tree__sticky {
    position: sticky;
    left: 0.75rem;
    display: inline-block;
  }

  /* Past the column of the names, and as far as the figures. */
  .tree--wide .tree__kind .tree__sticky,
  .tree--wide .tree__far .tree__sticky {
    left: 18.25rem;
  }

  .tree--wide .tree__kind {
    border-inline-start: 1px solid var(--border-color-subtle);
  }
}

/*
 * In a narrow window the cells are under each other in their row, each with its measure's name. A
 * table's parts shown as blocks lose their roles in some browsers, so the template writes them out.
 */
@container results (width <= 32rem) {
  .tree thead {
    display: none;
  }

  .tree tbody,
  .tree tr,
  .tree th,
  .tree td {
    display: block;
  }

  .tree.table-box th,
  .tree.table-box td {
    max-width: none;
    border-width: 0;
  }

  .tree tr {
    padding-block: 0.25rem;
    border-bottom: 1px solid var(--border-color-subtle);
  }

  /* The figures stand as far as the names, one in a line with its marks. */
  .tree tr {
    padding-inline: 1.875rem 0.75rem;
    font-size: var(--font-size-small);
  }

  .tree .tree__row--direction {
    background-color: var(--background-color-neutral-subtle);
  }

  .tree.table-box .tree__name {
    margin-inline-start: -1.875rem;
    padding-block: 0.25rem;
    font-size: var(--font-size-medium);
  }

  .tree.table-box td {
    padding: 0;
  }

  .tree.table-box td[data-measure] {
    display: flex;
    flex-wrap: wrap;
    align-items: baseline;
    justify-content: flex-end;
    column-gap: 0.5rem;
  }

  .tree .tree__details {
    position: static;
    width: auto;
  }

  .tree td[data-measure]::before {
    content: attr(data-measure);
    margin-inline-end: auto;
    color: var(--color-subtle);
  }

  .tree.table-box td:empty {
    display: none;
  }
}
</style>
