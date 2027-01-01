<script setup lang="ts">
import { CdxTab, CdxTabs } from '@wikimedia/codex'
import { computed, nextTick, useTemplateRef } from 'vue'

import type { ReportData, ReportFile, ReportView } from '../api/types'
import { msg, type MessageKey } from '../i18n/messages'
import { useAddress } from '../state/address'
import { shared } from '../state/shared'
import { useTabFocus } from '../state/useTabFocus'
import { useShownTab, useTabPanels } from '../state/useTabPanels'
import type { Tree } from '../state/useTree'
import { placesOf } from './groups'
import HowCounted from './HowCounted.vue'
import OtherRules from './OtherRules.vue'
import PublishedTab from './PublishedTab.vue'
import ReportFiles from './ReportFiles.vue'
import { groupText, isDifferent } from './reportTexts'
import ResultsTree from './ResultsTree.vue'
import {
  type ColumnGroup,
  columnsOf,
  keysOfLost,
  mayBeBehind,
  type SoFar,
  type TreeRows,
  treeRowsOf
} from './targetRows'

/**
 * What a report has, one part at a time: its figures in a tree with all columns or with those of one
 * kind, and what else there is to know of them. The tab is the second part of the address, and is
 * there only when it has something to show; that of the published report always is, also for a year
 * without a count.
 */
const props = defineProps<{
  year: number
  /** Not there for a report that the page cannot read, which has only its files. */
  report?: ReportData
  /** Tells one report from another. */
  reportKey: string
  files: ReportFile[]
  /** Which figures of the programmes are estimates. */
  estimated: ReportView['estimated']
  /** The saved report of the year, with which the published one is compared. */
  saved?: ReportView
  tree: Tree
  /** Beside a report that lacks activities. */
  soFar?: SoFar
  /** The year of the targets, when it is another. */
  of?: number
  noPeople?: MessageKey
  live: boolean
  zone: string
}>()

type Name = 'everything' | 'people' | 'pages' | 'published' | 'rules' | 'counted' | 'files'

interface ResultsTab {
  name: Name
  label: string
  /** There for the tabs that show the tree. */
  columns?: ColumnGroup[]
}

const { parts, go } = useAddress()
const tabList = useTemplateRef('tabList')

/** While a count runs they are made each time the page asks for it, and little of them changes. */
const rows = computed<TreeRows | undefined>(
  (before) => props.report && shared(before, treeRowsOf(props.report, props.soFar, props.estimated))
)
const places = computed(() => placesOf(props.report?.whole ?? null))
const columns = computed(() => (rows.value ? columnsOf(rows.value) : []))

const tabs = computed<ResultsTab[]>(() => {
  const { report, files } = props
  const only = (kind: ColumnGroup['kind']) => columns.value.filter((group) => group.kind === kind)
  const labelOf = (groups: ColumnGroup[]) => groups.map(groupText).join('')
  const people = only('people')
  const pages = only('pages')
  const isTree = rows.value && (rows.value.whole || rows.value.loose.length)
  return [
    ...(isTree
      ? [{ name: 'everything' as const, label: msg('tab-everything'), columns: columns.value }]
      : []),
    ...(people.length
      ? [{ name: 'people' as const, label: labelOf(people), columns: people }]
      : []),
    ...(pages.length ? [{ name: 'pages' as const, label: labelOf(pages), columns: pages }] : []),
    { name: 'published', label: msg('tab-published') },
    ...(report?.comparisons.length
      ? [
          {
            name: 'rules' as const,
            label: msg('tab-rules', report.comparisons.filter(isDifferent).length)
          }
        ]
      : []),
    ...(report && isExplained(report)
      ? [{ name: 'counted' as const, label: msg('tab-counted') }]
      : []),
    ...(files.length ? [{ name: 'files' as const, label: msg('tab-files') }] : [])
  ]
})

/** The tab that the address names, else the first of the count, where there is one. */
const tab = computed(
  () =>
    tabs.value.find(({ name }) => name === parts.value[1]) ??
    tabs.value.find(({ name }) => name !== 'published') ??
    tabs.value[0]
)

/** The first other tab that shows a target which may be behind, one with fewer columns before all. */
const behindIn = computed(() => {
  const { whole, programmes = [] } = rows.value ?? {}
  const behind = new Set(
    [...(whole ? [whole] : []), ...programmes]
      .flatMap(({ cells }) => cells.filter(mayBeBehind))
      .map(({ figure }) => figure.metric)
  )
  const [all, ...others] = tabs.value.filter((one) => one.columns)
  return [...others, ...(all ? [all] : [])].find(
    ({ name, columns }) =>
      name !== tab.value?.name &&
      columns?.some(({ metrics }) => metrics.some((metric) => behind.has(metric)))
  )
})

const lost = computed(
  () => props.report?.notCounted.filter(({ failure }) => failure !== 'waiting').length ?? 0
)
/** The tab in which the activities that were not counted are to be seen. */
const lostIn = computed<Name>(() => (tab.value?.columns ? tab.value.name : 'everything'))

/** Whether there is anything to say of how the report was counted. */
function isExplained(report: ReportData): boolean {
  const { whole, rules, notFollowed, elsewhere, oldestAnswer, historyVersion } = report
  return (
    [whole?.directions, whole?.programmes, rules, notFollowed, elsewhere].some((one) => one?.length) ||
    oldestAnswer !== null ||
    historyVersion !== null
  )
}

function open(name: string): void {
  if (name !== parts.value[1]) go('results', name)
}

/** Opens what they are in and goes to the first of them. */
async function showLost(): Promise<void> {
  if (!rows.value) return
  if (tab.value?.name !== lostIn.value) open(lostIn.value)
  props.tree.onlyBehind.value = false
  const { directions, others } = keysOfLost(rows.value, places.value)
  props.tree.open(directions, others, false)
  await nextTick()
  ;(tabList.value?.$el as HTMLElement).querySelector<HTMLElement>('[data-lost]')?.focus()
}

const { toPanel } = useTabPanels(tabList, () => tabs.value.map(({ name }) => name), tabs)

// Not at every new report, which would take the tabs from under a person who scrolls them.
useShownTab(tabList, () => [tab.value?.name, ...tabs.value.map(({ label }) => label)].join('\n'))
useTabFocus(() => tab.value?.name ?? '', tabList)
</script>

<template>
  <p v-if="lost">
    {{ msg('activities-lost', lost) }}{{ ' ' }}
    <a class="page__link" :href="`#results/${lostIn}`" @click.prevent="showLost">{{
      msg('show-in-table')
    }}</a>
  </p>
  <cdx-tabs
    v-if="tab"
    ref="tabList"
    class="results-tabs"
    :active="tab.name"
    @update:active="open"
    @keydown.down.capture="toPanel"
  >
    <cdx-tab v-for="one in tabs" :key="one.name" :name="one.name" :label="one.label">
      <template v-if="one.name === tab.name">
        <results-tree
          v-if="one.columns && rows && report"
          :rows="rows"
          :places="places"
          :columns="one.columns"
          :tree="tree"
          :report="report"
          :report-key="reportKey"
          :of="of"
          :label="one.label"
          :no-people="noPeople"
          :live="live"
          :wide="one.name === 'everything'"
          :behind-in="behindIn"
          @open="open"
        />
        <published-tab
          v-else-if="one.name === 'published'"
          :year="year"
          :saved="saved"
          :is-other="report !== undefined && report !== saved?.report"
          :tree="tree"
          :zone="zone"
        />
        <other-rules v-else-if="one.name === 'rules' && report" :report="report" />
        <how-counted
          v-else-if="one.name === 'counted' && report"
          :report="report"
          :zone="zone"
          :live="live"
        />
        <report-files
          v-else-if="one.name === 'files'"
          :year="year"
          :files="files"
          :report="report"
          :report-key="reportKey"
        />
      </template>
    </cdx-tab>
  </cdx-tabs>
</template>

<style scoped>
.results-tabs {
  margin-top: 1rem;
}

/* Else a part of a pixel is left at the end, and Codex's arrow stays over the last tab. */
.results-tabs :deep(.cdx-tabs__list) {
  padding-inline-end: 1px;
}
</style>
