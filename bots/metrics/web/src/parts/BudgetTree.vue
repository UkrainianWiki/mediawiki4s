<script setup lang="ts">
import { CdxButton, CdxCheckbox, CdxIcon } from '@wikimedia/codex'
import { cdxIconAlert } from '@wikimedia/codex-icons'
import { computed, nextTick, useId, useTemplateRef } from 'vue'

import type {
  BudgetAnswer,
  BudgetFills,
  BudgetFindingView,
  BudgetFundView,
  BudgetLineView,
  BudgetTotalView,
  FundInYearView,
  ReportView
} from '../api/types'
import { dayText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { paymentsId } from '../state/spending'
import {
  afterRefusal,
  allLines,
  detailsId,
  isOverBudget,
  isSame,
  lineId,
  type LineSaid,
  lineSaid,
  lineWithChanges,
  totalKey,
  useBudget
} from '../state/useBudget'
import type { Tree } from '../state/useTree'
import BudgetFinding from './BudgetFinding.vue'
import BudgetLineForm from './BudgetLineForm.vue'
import { resultsOf } from './budgetResults'
import {
  activityText,
  allColumns,
  allPaysText,
  columnText,
  lineSaidText,
  lineText,
  paysTexts,
  sourceText,
  sumText
} from './budgetTexts'
import GroupToggle from './GroupToggle.vue'
import { isAddress } from './links'
import LineSpending from './LineSpending.vue'
import SpentReach from './SpentReach.vue'
import TableBox from './TableBox.vue'
import { paymentColumns, paymentHeading, type PaymentColumn, paymentText } from './paymentColumns'

/**
 * The lines of a fund with their sums, in its currency. A line opens to those under it, and by a
 * button of its own to where its sums are from, what it pays for and what came of that.
 */
const props = defineProps<{
  view: BudgetAnswer
  fund: BudgetFundView
  shown: FundInYearView
  /** The report of the year, when there is one. */
  report?: ReportView
  /** Whether it is known that there is none. */
  noReport: boolean
  /** What is open in it, by `lineId`; the details of a line by that with a word before. */
  tree: Tree
}>()
/** To where it is told why payments are not counted. */
const emit = defineEmits<{ why: []; put: [] }>()

/** A line in its place, or the total, which has no `line`. */
interface Row {
  key: string
  id: string
  name: string
  depth: number
  sums: BudgetLineView | BudgetTotalView
  note: string | null
  line?: BudgetLineView
  /** The columns in which a line above has a sum of its own, not made of those under it. */
  parted: BudgetFills[]
  /** The line above that says what this one pays for. */
  from?: BudgetLineView
  /** What the lines above pay for, in words. */
  above?: string
}

const { lines: changes, setLine } = useBudget()
const id = useId()
const root = useTemplateRef('root')

const all = computed(() => [...allLines(props.shown.lines), props.shown.total])
const columns = computed(() =>
  allColumns.filter((column) => all.value.some((one) => one[column] !== null))
)
const paymentsKey = computed(() => paymentsId(props.view.year, props.shown.fund))
/** Whether the year has a report, which holds then in place of the single payments. */
const isReported = computed(
  () => columns.value.includes('reported') && props.shown.spentNotCompared !== 'year-not-over'
)
const showsPayments = computed(() => !isReported.value || props.tree.isOpen(paymentsKey.value))
/** Those that payments and moves make, each only where a line has something in it. A person says what
 * was moved, so that is there also where a report holds. */
const payments = computed(() => paymentColumns(all.value))
/** All in their places: what was reported stands last. */
const shownColumns = computed(() => [
  ...columns.value.filter((column) => column !== 'reported').map(sumColumn),
  ...payments.value.filter((one) => showsPayments.value || !isOfPayments(one)).map(paymentColumn),
  ...columns.value.filter((column) => column === 'reported').map(sumColumn)
])
const hasTables = computed(() => props.view.tables.chosen.length > 0)
const isAtLeast = computed(() => all.value.some(({ spent }) => spent?.atLeast))

function isOfPayments({ key }: PaymentColumn): boolean {
  return key !== 'moved'
}

/** What was said of lines over their budget, with the reason where a person explained it, by the key
 * of the line. */
const overs = computed(() => {
  const { findings, explained } = props.shown
  const all: { finding: BudgetFindingView; reason?: string }[] = [
    ...findings.map((finding) => ({ finding })),
    ...explained
  ]
  const own = all.filter(({ finding }) => isOverBudget(finding))
  return new Map(own.map((one) => [one.finding.line ?? totalKey, one]))
})
/** The lines over their budget by themselves: those that nobody explained yet, and the others. */
const open = computed(() => overLines(props.shown.lines).filter((line) => !isExplained(line)))
const said = computed(() => overLines(props.shown.lines).filter(isExplained))
const isFundOver = computed(() => {
  const own = overs.value.get(totalKey)
  return own !== undefined && own.reason === undefined
})

function overLines(lines: BudgetLineView[]): BudgetLineView[] {
  return allLines(lines).filter(({ key }) => overs.value.has(key))
}

/** One that is over by those under it alone is explained with them, at whatever depth they are: one
 * between may have enough left for its own. */
function isExplained(line: BudgetLineView): boolean {
  const own = overs.value.get(line.key)
  if (own) return own.reason !== undefined
  const under = overLines(line.under)
  return under.length > 0 && under.every(isExplained)
}

/** Where the payments are hidden it is told that it goes by them, and not by what was reported. */
function overText({ key, line }: Row): string | undefined {
  const own = overs.value.get(key)
  if (!(line ? line.over : own)) return undefined
  const isSaid = line ? isExplained(line) : own?.reason !== undefined
  const shows = showsPayments.value
  if (isSaid) return msg(shows ? 'spent-over-explained' : 'spent-over-explained-hidden')
  if (own) return msg(shows ? 'spent-over' : 'spent-over-hidden')
  return msg(shows ? 'spent-over-under' : 'spent-over-under-hidden')
}

/** Opens the tree down to all of these lines, with the focus on the first. */
async function showOver(lines: BudgetLineView[]): Promise<void> {
  const above = lines.flatMap(({ key }) => (pathTo(key, props.shown.lines) ?? []).slice(0, -1))
  props.tree.open([], above.map(({ key }) => idOf(key)), false)
  const [first] = lines
  if (first) await show(first.key)
}

/** The focus is lost where the form was, unless a person went elsewhere. */
async function explained(row: Row): Promise<void> {
  await nextTick()
  if (document.activeElement === document.body) await focusIn(row, '[data-explain], [data-change]')
}

interface Column {
  key: string
  name: string
  /** What stands under its name. */
  below?: string
  textOf: (row: Row) => string
  isKnown: (row: Row) => boolean
}

function sumColumn(column: BudgetFills): Column {
  return {
    key: column,
    name: columnText(column),
    textOf: (row) => cellText(row, column),
    isKnown: ({ sums }) => Boolean(sums[column])
  }
}

function paymentColumn(column: PaymentColumn): Column {
  const { until } = props.shown
  const isSpent = column.key === 'spent' && until !== null
  return {
    key: column.key,
    name: paymentHeading(column),
    below: isSpent ? msg('spent-up-to', dayText(until)) : undefined,
    textOf: ({ sums }) => paymentText(sums, column),
    isKnown: ({ sums }) => sums[column.key] !== null
  }
}

/** What stands in the table beside the sums: the name, what it pays for and the button. */
const width = computed(() => shownColumns.value.length + 3)

/** Each top line with those of its own that are open, then the total. */
const blocks = computed(() => [
  ...props.shown.lines.map((line) => ({ key: line.key, rows: rowsOf(line, []) })),
  { key: totalKey, rows: [totalRow()] }
])

function rowsOf(line: BudgetLineView, above: BudgetLineView[]): Row[] {
  const { key, note } = line
  const says = above.findLast(({ pays }) => pays !== null && !pays.inherited)
  const row: Row = {
    key,
    id: idOf(key),
    name: lineText(line),
    depth: above.length,
    sums: line,
    note,
    line,
    parted: columns.value.filter((column) =>
      above.some((one) => one[column] !== null && !one[column].atLeast)
    ),
    from: line.pays?.inherited ? says : undefined,
    above: says && allPaysText({ pays: says.pays, activity: null }, props.view)
  }
  const isOpen = line.under.length > 0 && props.tree.isOpen(row.id)
  return [row, ...(isOpen ? line.under.flatMap((one) => rowsOf(one, [...above, line])) : [])]
}

function totalRow(): Row {
  const { total } = props.shown
  const name = msg(total.own ? 'budget-total' : 'budget-total-made')
  return { key: totalKey, id: idOf(totalKey), name, depth: 0, sums: total, note: total.note, parted: [] }
}

/** A sum that is not known is so at least for the whole when a line above has one. */
function cellText({ sums, parted }: Row, column: BudgetFills): string {
  const sum = sums[column] ?? null
  return sum === null && parted.includes(column) ? msg('budget-not-parted') : sumText(sum)
}

function idOf(key: string): string {
  return lineId(props.view.year, props.shown.fund, key)
}

function detailsKey(row: Row): string {
  return detailsId(row.id)
}

/** A note tells why nothing was given; that of another sum is among the details. */
function noteOfNothing({ sums, note }: Row): string | undefined {
  const isNothing = columns.value.some((column) => /^-?0+(\.0+)?$/.test(sums[column]?.amount ?? ''))
  return isNothing && note !== null ? note : undefined
}

/** Where each sum of a line is from. */
function sourcesOf({ sums }: Row) {
  return columns.value.flatMap((column) => {
    const sum = sums[column]
    if (!sum) return []
    const sources = props.view.sources.filter((one) => sum.sources.includes(one.id))
    const name = msg('budget-sum-is', columnText(column), sumText(sum))
    return sources.length ? [{ column, name, sources }] : []
  })
}

function results({ line }: Row) {
  if (!props.report || !line) return []
  return resultsOf(props.report, line.pays, line.activity)
}

/** Whether there is something whose results may be told. */
function paysForAny({ line }: Row): boolean {
  return line !== undefined && (line.pays !== null || line.activity !== null)
}

function changeText({ line, note }: Row): string {
  if (!line) return msg(note === null ? 'budget-note-write' : 'budget-note-change')
  const isSaid = (line.pays !== null && !line.pays.inherited) || line.activity !== null
  return msg(isSaid ? 'budget-pair-change' : 'budget-pair')
}

function nameOf({ line, name }: Row): string {
  return line?.name ?? name
}

function saidOf({ line, note }: Row): LineSaid {
  return lineSaid({ pays: line?.pays ?? null, activity: line?.activity ?? null, note })
}

/** What the budget has of the line now, in words, when that is not what the form began from. */
function changedOf(row: Row): string | undefined {
  const now = saidOf(row)
  const own = changes.get(row.id)
  if (!own || own.isSaving || isSame(now, own.basis)) return undefined
  return lineSaidText(now, props.view) || msg('budget-pair-nothing')
}

/** Goes on from what the budget has now, which is taken where the person said nothing. */
function take(row: Row): void {
  const own = changes.get(row.id)!
  const now = saidOf(row)
  changes.set(row.id, { ...own, said: lineWithChanges(own.said, own.basis, now), basis: now })
}

/** Goes on from what the budget has now, with the form as it is. */
function leave(row: Row): void {
  changes.set(row.id, { ...changes.get(row.id)!, basis: saidOf(row) })
}

function change(row: Row): void {
  const said = saidOf(row)
  changes.set(row.id, { said, basis: said, title: row.name, isSaving: false })
}

async function close(row: Row): Promise<void> {
  if (changes.get(row.id)?.isSaving) return
  changes.delete(row.id)
  await focusIn(row, '[data-change]')
}

async function save(row: Row): Promise<void> {
  const now = changes.get(row.id)
  if (!now || now.isSaving) return
  const { said, basis, title } = now
  changes.set(row.id, { said, basis, title, isSaving: true })
  const problem = await setLine(props.shown.fund, row.key, said, basis)
  if (problem === undefined) changes.delete(row.id)
  else changes.set(row.id, { said, basis, title, isSaving: false, problem })
  await nextTick()
  // The focus is lost with the fields that could not be used, unless a person went elsewhere.
  if (document.activeElement !== document.body) return
  await focusIn(row, problem === undefined ? '[data-change]' : afterRefusal)
}

async function focusIn(row: Row, what: string): Promise<void> {
  await nextTick()
  const rows = [...(root.value?.querySelectorAll<HTMLElement>('[data-details]') ?? [])]
  rows
    .find((one) => one.dataset.details === row.key)
    ?.querySelector<HTMLElement>(what)
    ?.focus()
}

/** Opens all lines but not their details, of which 120 would be too much to look at. */
function openAll(): void {
  const all = allLines(props.shown.lines).filter(({ under }) => under.length)
  props.tree.open([], all.map(({ key }) => idOf(key)), false)
}

/** Closes what is open in this fund. */
function closeAll(): void {
  for (const key of [totalKey, ...allLines(props.shown.lines).map((line) => line.key)]) {
    for (const one of [idOf(key), detailsId(idOf(key))]) {
      if (props.tree.isOpen(one)) props.tree.toggle(one)
    }
  }
}

/** Brings the line `key` in sight, with the lines above it open. Tells whether it is there. */
async function show(key: string): Promise<boolean> {
  const path = pathTo(key, props.shown.lines)
  if (!path) return false
  props.tree.open([], path.slice(0, -1).map((line) => idOf(line.key)), false)
  await nextTick()
  const rows = [...(root.value?.querySelectorAll<HTMLElement>('[data-line]') ?? [])]
  const row = rows.find((one) => one.dataset.line === key)
  row?.scrollIntoView({ block: 'center' })
  row?.querySelector<HTMLElement>('th button, th [tabindex]')?.focus({ preventScroll: true })
  return true
}
defineExpose({ show })

function pathTo(key: string, lines: BudgetLineView[]): BudgetLineView[] | undefined {
  for (const line of lines) {
    if (line.key === key) return [line]
    const under = pathTo(key, line.under)
    if (under) return [line, ...under]
  }
  return undefined
}
</script>

<template>
  <div ref="root">
    <p v-if="shown.lines.some(({ under }) => under.length)" class="budget-tree__choices">
      <cdx-button weight="quiet" @click="openAll">{{ msg('open-all') }}</cdx-button>
      <cdx-button weight="quiet" @click="closeAll">{{ msg('close-all') }}</cdx-button>
    </p>
    <cdx-checkbox
      v-if="isReported && payments.some(isOfPayments)"
      :model-value="showsPayments"
      class="budget-tree__switch"
      @update:model-value="tree.toggle(paymentsKey)"
    >
      {{ msg('spent-switch') }}
    </cdx-checkbox>
    <spent-reach
      v-if="hasTables && showsPayments"
      :view="view"
      :shown="shown"
      :is-at-least="isAtLeast"
      @why="emit('why')"
      @put="emit('put')"
    />
    <p v-if="open.length || said.length || isFundOver" class="budget-tree__overs">
      <template v-if="!showsPayments">{{ msg('over-by-payments') }}{{ ' ' }}</template>
      <template v-if="isFundOver">{{ msg('fund-over') }}{{ ' ' }}</template>
      <template v-if="open.length">
        {{ msg('lines-over', open.length) }}
        <cdx-button weight="quiet" @click="showOver(open)">
          {{ msg('lines-over-show', open.length) }}
        </cdx-button>
      </template>
      <template v-if="said.length">
        {{ open.length ? msg('lines-over-more', said.length) : msg('lines-over-explained') }}
        <cdx-button weight="quiet" @click="showOver(said)">
          {{ msg(open.length ? 'lines-over-show-explained' : 'lines-over-show', said.length) }}
        </cdx-button>
      </template>
    </p>
    <div class="budget-tree__room">
      <table-box class="budget-tree" :label="msg('budget-table', fund.name, fund.currency)">
        <thead role="rowgroup">
          <tr role="row">
            <th role="columnheader" scope="col">{{ msg('budget-line') }}</th>
            <th
              v-for="column in shownColumns"
              :key="column.key"
              role="columnheader"
              scope="col"
              class="budget-tree__sum"
            >
              {{ msg('budget-in-currency', column.name, fund.currency) }}
              <span v-if="column.below !== undefined" class="budget-tree__below">{{ column.below }}</span>
            </th>
            <th role="columnheader" scope="col">{{ msg('budget-pays') }}</th>
            <th role="columnheader" scope="col">
              <span class="page__unseen">{{ msg('budget-details') }}</span>
            </th>
          </tr>
        </thead>
        <tbody v-for="({ key, rows }, block) in blocks" :key="key" role="rowgroup">
          <template v-for="(row, at) in rows" :key="row.key">
            <tr
              :id="`${id}-${block}-${at}`"
              role="row"
              :data-line="row.key"
              :class="{
                'budget-tree__row--top': row.line && row.depth === 0,
                'budget-tree__row--total': !row.line
              }"
            >
              <th
                role="rowheader"
                scope="row"
                class="budget-tree__name"
                :style="{ paddingInlineStart: `${0.75 + 1.25 * row.depth}rem` }"
              >
                <group-toggle
                  v-if="row.line?.under.length"
                  :name="row.name"
                  :open="tree.isOpen(row.id)"
                  :controls="`${id}-${block}-${at + 1}`"
                  @toggle="tree.toggle(row.id)"
                />
                <span v-else :class="{ 'budget-tree__alone': row.line }" tabindex="-1">{{
                  row.name
                }}</span>
                <span v-if="overText(row) !== undefined" class="budget-tree__exceeds">
                  <cdx-icon :icon="cdxIconAlert" size="small" />
                  {{ overText(row) }}
                </span>
                <span v-if="noteOfNothing(row) !== undefined" class="budget-tree__note">
                  {{ noteOfNothing(row) }}
                </span>
              </th>
              <td
                v-for="column in shownColumns"
                :key="column.key"
                role="cell"
                class="budget-tree__sum"
                :class="{ 'budget-tree__far': !column.isKnown(row) }"
                :data-column="column.name"
              >
                {{ column.textOf(row) }}
              </td>
              <td role="cell" class="budget-tree__pays" :data-column="msg('budget-pays')">
                <template v-if="row.line">
                  <span v-for="text in paysTexts(row.line.pays, view)" :key="text">{{ text }}{{ ' ' }}</span>
                  <span v-if="row.line.activity !== null">{{ activityText(row.line.activity, view) }}</span>
                  <span v-if="row.from" class="budget-tree__far">{{
                    msg('budget-from-above', lineText(row.from))
                  }}</span>
                </template>
              </td>
              <td role="cell" class="budget-tree__button">
                <cdx-button
                  weight="quiet"
                  :aria-label="msg('finding-act', nameOf(row), msg('budget-details'))"
                  :aria-expanded="tree.isOpen(detailsKey(row))"
                  :aria-controls="tree.isOpen(detailsKey(row)) ? `${id}-${block}-${at}-details` : undefined"
                  @click="tree.toggle(detailsKey(row))"
                >
                  {{ msg('budget-details') }}
                </cdx-button>
              </td>
            </tr>
            <tr
              v-if="tree.isOpen(detailsKey(row))"
              :id="`${id}-${block}-${at}-details`"
              role="row"
              :data-details="row.key"
            >
              <td role="cell" :colspan="width" class="budget-tree__over">
                <div class="budget-tree__details">
                  <ul
                    v-if="overs.has(row.key)"
                    class="budget-tree__findings"
                    :aria-label="overText(row) ?? msg('spent-over')"
                  >
                    <budget-finding
                      :finding="overs.get(row.key)!.finding"
                      :year="view.year"
                      :line="row.line ? row.name : ''"
                      :reason="overs.get(row.key)!.reason"
                      :saved="() => explained(row)"
                    />
                  </ul>
                  <template v-if="sourcesOf(row).length">
                    <p :id="`${id}-${block}-${at}-from`" class="budget-tree__heading">
                      {{ msg('budget-sources') }}
                    </p>
                    <ul :aria-labelledby="`${id}-${block}-${at}-from`">
                      <li v-for="{ column, name, sources } in sourcesOf(row)" :key="column">
                        {{ name }}
                        <template v-for="source in sources" :key="source.id">
                          {{ sourceText(source) }}{{ ' ' }}
                          <a
                            v-if="source.kind === 'address' && isAddress(source.where ?? '')"
                            class="page__link"
                            :href="source.where!"
                            target="_blank"
                            rel="noopener noreferrer"
                            >{{ msg('budget-open-sheet') }}</a
                          >{{ ' ' }}
                        </template>
                      </li>
                    </ul>
                  </template>
                  <p v-if="row.note !== null">{{ msg('budget-gone-note', row.note) }}</p>
                  <line-spending
                    v-if="row.line"
                    :view="view"
                    :fund="fund"
                    :shown="shown"
                    :line="row.line"
                    :shows-payments="showsPayments"
                  />
                  <template v-if="paysForAny(row)">
                    <template v-if="results(row).length">
                      <p :id="`${id}-${block}-${at}-came`" class="budget-tree__heading">
                        {{ msg('results-of', view.year) }}
                      </p>
                      <ul :aria-labelledby="`${id}-${block}-${at}-came`">
                        <li v-for="one in results(row)" :key="one.key">
                          {{ one.name }}
                          <ul :aria-label="one.name">
                            <li v-for="{ metric, text } in one.figures" :key="metric">{{ text }}</li>
                          </ul>
                        </li>
                      </ul>
                    </template>
                    <p v-else-if="noReport">{{ msg('budget-results-none', view.year) }}</p>
                    <p v-else-if="report">{{ msg('budget-results-of-none', view.year) }}</p>
                  </template>
                  <budget-line-form
                    v-if="changes.get(row.id)"
                    :model-value="changes.get(row.id)!.said"
                    :view="view"
                    :name="row.line?.name"
                    :above="row.above"
                    :is-saving="changes.get(row.id)!.isSaving"
                    :problem="changes.get(row.id)!.problem"
                    @update:model-value="changes.get(row.id)!.said = $event"
                    :changed="changedOf(row)"
                    @take="take(row)"
                    @leave="leave(row)"
                    @save="save(row)"
                    @close="close(row)"
                  />
                  <p v-else-if="!row.line && !shown.total.own">{{ msg('budget-total-no-note') }}</p>
                  <p v-else>
                    <cdx-button
                      data-change
                      :aria-label="msg('finding-act', nameOf(row), changeText(row))"
                      @click="change(row)"
                    >
                      {{ changeText(row) }}
                    </cdx-button>
                  </p>
                </div>
              </td>
            </tr>
          </template>
        </tbody>
      </table-box>
    </div>
  </div>
</template>

<style scoped>
/* Whether the rows are a table or cards goes by the width that is there for them. */
.budget-tree__room {
  container: budget / inline-size;
}

.budget-tree__choices {
  display: flex;
  flex-wrap: wrap;
  gap: 0.25rem 0.75rem;
  margin: 0.75rem 0 0;
}

.budget-tree.table-box .budget-tree__sum {
  text-align: end;
}

.budget-tree.table-box td.budget-tree__sum {
  white-space: nowrap;
}

.budget-tree.table-box .budget-tree__row--top > th,
.budget-tree.table-box .budget-tree__row--total > * {
  font-weight: var(--font-weight-bold);
}

.budget-tree__row--total > * {
  background-color: var(--background-color-neutral-subtle);
}

/* As far as the name of what has the sign to open it. */
.budget-tree__alone {
  display: block;
  padding-inline-start: 1.125rem;
}

.budget-tree__note {
  display: block;
  padding-inline-start: 1.125rem;
  color: var(--color-subtle);
  font-weight: var(--font-weight-normal);
}

.budget-tree__exceeds {
  display: flex;
  gap: 0.25rem;
  padding-inline-start: 1.125rem;
  color: var(--color-error);
  font-weight: var(--font-weight-normal);
}

.budget-tree__exceeds :deep(.cdx-icon) {
  color: inherit;
}

.budget-tree__overs {
  margin: 0.75rem 0 0;
}

.budget-tree__details .budget-tree__findings {
  margin: 0.25rem 0 0.75rem;
  padding: 0;
  list-style: none;
}

.budget-tree__below {
  display: block;
  color: var(--color-subtle);
  font-weight: var(--font-weight-normal);
}

.budget-tree__switch {
  margin: 0.75rem 0 0;
}

/* On the line of the name; the button is higher than a line. */
.budget-tree__button > button {
  margin-block: -0.3125rem;
}

.budget-tree__pays > span {
  display: block;
}

.budget-tree__far {
  color: var(--color-subtle);
}

.budget-tree.table-box .budget-tree__over {
  max-width: none;
}

/* It stays in sight while the table is scrolled; 0.75rem is the padding of a cell. */
.budget-tree__details {
  position: sticky;
  left: 0.75rem;
  box-sizing: border-box;
  width: calc(100cqi - 1.5rem);
  padding-inline-start: 1.125rem;
  overflow-wrap: anywhere;
}

.budget-tree__details p {
  margin: 0.25rem 0;
}

.budget-tree__details ul {
  margin: 0.25rem 0;
  padding-inline-start: 1.25rem;
}

.budget-tree__details .budget-tree__heading {
  font-weight: var(--font-weight-bold);
}

@container budget (width > 32rem) {
  .budget-tree.table-box tbody + tbody > tr:first-child > * {
    border-top: 1px solid var(--border-color-subtle);
  }
}

/*
 * In a narrow window the cells are under each other in their row, each with its column's name. A
 * table's parts shown as blocks lose their roles in some browsers, so the template writes them out.
 */
@container budget (width <= 32rem) {
  .budget-tree thead {
    display: none;
  }

  .budget-tree tbody,
  .budget-tree tr,
  .budget-tree th,
  .budget-tree td {
    display: block;
  }

  .budget-tree.table-box th,
  .budget-tree.table-box td {
    max-width: none;
    border-width: 0;
  }

  .budget-tree tr {
    padding-block: 0.25rem;
    border-bottom: 1px solid var(--border-color-subtle);
  }

  .budget-tree.table-box td {
    padding: 0.125rem 0.75rem 0.125rem 1.875rem;
  }

  .budget-tree.table-box td[data-column] {
    display: flex;
    flex-wrap: wrap;
    justify-content: flex-end;
    column-gap: 0.5rem;
  }

  .budget-tree td[data-column]::before {
    content: attr(data-column);
    margin-inline-end: auto;
    color: var(--color-subtle);
    font-weight: var(--font-weight-normal);
  }

  .budget-tree.table-box td.budget-tree__pays:not(:has(span)) {
    display: none;
  }

  .budget-tree__details {
    position: static;
    width: auto;
    padding-inline-start: 0;
  }
}
</style>
