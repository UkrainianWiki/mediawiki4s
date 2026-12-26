<script setup lang="ts">
/**
 * The rows of a page as a grid, under the headings of its tables. Only the lines near the window
 * are mounted, and the rows that hold the focus or an input; `aria-rowcount` and `aria-rowindex`
 * tell the rest to a screen reader. The keys move as in the ARIA grid pattern.
 */
import { computed, nextTick, shallowRef, useTemplateRef } from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import { useMessages } from '../i18n/messages.ts'
import type { ListFinding, RowView } from '../state/useList.ts'
import { unlinked } from '../parts.ts'
import { columnsOf, numberWidth, wordedNumberWidth } from './columns.ts'
import type { Ending } from './ListCell.vue'
import ListRow from './ListRow.vue'
import { rowNotes } from './notes.ts'
import { useInView } from './virtual.ts'

const props = defineProps<{
  /** Every row of the page, and those of them that the search leaves. */
  rows: RowView[]
  shown: RowView[]
  /** Whether rows are left out, so that a table without rows has no heading either. */
  filtering: boolean
  tables: { heading: string }[]
  findings: ListFinding[]
  config: ListConfig
  language: string
  label: string
  /** Whether the page takes no change now. */
  readonly: boolean
  wikitext: (row: number) => string
}>()
const emit = defineEmits<{
  commit: [key: number, field: string, value: string]
  /** The person asks for the whole of a row, by its number. */
  open: [key: number]
}>()

const msg = useMessages()

const columns = computed(() => columnsOf(props.config, props.language))
const numbers = computed(() => new Map(props.rows.map((row, i) => [row.key, i + 1])))
const numberOf = (key: number): number => numbers.value.get(key) ?? 0

const noted = rowNotes()
const notes = computed(() =>
  noted(
    props.rows,
    props.findings,
    columns.value,
    props.config,
    props.language,
    msg,
    numberOf
  )
)

const worded = computed(() => [...notes.value.values()].some(note => note.row.length > 0))
const widths = computed(() => [
  worded.value ? wordedNumberWidth : numberWidth,
  ...columns.value.map(column => column.width)
])
const template = computed(() => widths.value.map(width => `${width}rem`).join(' '))
const total = computed(() => `${widths.value.reduce((sum, width) => sum + width, 0)}rem`)

/** What the id columns take, which lie over whatever is scrolled under them. */
const idsWidth = computed(() =>
  columns.value.reduce((sum, column) => sum + (column.id ? column.width : 0), 0)
)

// Lines of one height each are what lets the rows out of view be left out. Read, never set: the
// page that holds the editor decides the size of the text.
const rem = parseFloat(getComputedStyle(document.documentElement).fontSize) || 16
const rowHeight = Math.round(3.75 * rem)
const headingHeight = Math.round(2.5 * rem)
const brokenHeight = Math.round(10 * rem)

type Item =
  | { id: string; heading: string; row?: undefined; height: number }
  | { id: number; row: RowView; height: number; heading?: undefined }

const items = computed<Item[]>(() =>
  props.tables.flatMap(({ heading }, table): Item[] => {
    const rows = props.shown.filter(row => row.table === table)
    if (props.filtering && rows.length === 0) return []
    const name = unlinked(heading) || msg('table', table + 1)
    return [
      { id: `table ${table}`, heading: name, height: headingHeight },
      ...rows.map(row => ({
        id: row.key,
        row,
        height: row.problem ? brokenHeight : rowHeight
      }))
    ]
  })
)

interface Position {
  key: number
  col: number
}

const active = shallowRef<Position>()
const editing = shallowRef<Position>()

const rowsShown = computed(() => items.value.flatMap(item => (item.row ? [item.row] : [])))

/** The one cell that Tab reaches: the last that had the focus, else the first. */
const tabbable = computed((): Position | undefined => {
  const held = active.value
  if (held && rowsShown.value.some(row => row.key === held.key)) return held
  const first = rowsShown.value[0]
  return first && { key: first.key, col: 1 }
})

const head = useTemplateRef<HTMLElement>('head')
const body = useTemplateRef<HTMLElement>('body')
const { offsets, start, end } = useInView(body, () => items.value.map(item => item.height))

/** The lines mounted, in order, each with the room left out above it. */
const mounted = computed(() => {
  const kept = [active.value?.key, editing.value?.key]
  const pinned = items.value.flatMap((item, i) =>
    (i < start.value || i >= end.value) && item.row && kept.includes(item.row.key) ? [i] : []
  )
  const near = Array.from(
    { length: Math.max(0, Math.min(end.value, items.value.length) - start.value) },
    (_, i) => start.value + i
  )
  let done = 0
  return [...pinned, ...near]
    .sort((a, b) => a - b)
    .map(at => {
      const above = offsets.value[at]! - offsets.value[done]!
      done = at + 1
      return { item: items.value[at]!, line: at + 2, above }
    })
})
const below = computed(() => {
  const last = mounted.value.at(-1)
  return offsets.value.at(-1)! - offsets.value[last ? last.line - 1 : 0]!
})

const cellOf = ({ key, col }: Position): HTMLElement | null | undefined =>
  body.value?.querySelector<HTMLElement>(`[data-key="${key}"] [data-col="${col}"]`)

/** Where the focus goes for a column of a row: a broken row has one cell for all of them. */
const colIn = (row: RowView, col: number): number => (row.problem ? Math.min(col, 1) : col)

async function focusOn(position: Position): Promise<void> {
  active.value = position
  await nextTick()
  const row = rowsShown.value.find(one => one.key === position.key)
  if (!row) return
  const cell = cellOf({ key: position.key, col: colIn(row, position.col) })
  cell?.focus({ preventScroll: true })
  cell?.scrollIntoView?.({ block: 'nearest', inline: 'nearest' })
}

function activate(key: number, col: number): void {
  const row = rowsShown.value.find(one => one.key === key)
  // Kept is the column the person was in before a broken row, which has one cell for all.
  const same = active.value?.key === key && row && colIn(row, active.value.col) === col
  if (!same) active.value = { key, col }
}

async function edit(key: number, col: number): Promise<void> {
  if (props.readonly) return
  active.value = editing.value = { key, col }
  await nextTick()
  cellOf({ key, col })?.scrollIntoView?.({ block: 'nearest', inline: 'nearest' })
}

/** The cell to edit after or before one, over headings and broken rows. */
function beside({ key, col }: Position, step: 1 | -1): Position | undefined {
  const rows = rowsShown.value.filter(row => !row.problem)
  const at = rows.findIndex(row => row.key === key)
  const last = columns.value.length
  const next = col + step
  if (next >= 1 && next <= last) return { key, col: next }
  const row = rows[at + step]
  return row && { key: row.key, col: step === 1 ? 1 : last }
}

function done(key: number, col: number, how: Ending): void {
  // A click may have begun another cell's editing already.
  if (editing.value?.key === key && editing.value.col === col) editing.value = undefined
  if (how === 'leave') return
  const next =
    how === 'next' || how === 'previous'
      ? beside({ key, col }, how === 'next' ? 1 : -1)
      : undefined
  if (next) void edit(next.key, next.col)
  else void focusOn({ key, col })
}

const commit = (key: number, field: string, value: string): void =>
  emit('commit', key, field, value)

const page = 10

function keydown(event: KeyboardEvent): void {
  if (editing.value || event.altKey || event.metaKey) return
  const cell = (event.target as HTMLElement).closest<HTMLElement>('[data-col]')
  const line = cell?.closest<HTMLElement>('[data-key]')
  if (!cell || !line) return
  const rows = rowsShown.value
  const at = rows.findIndex(row => row.key === Number(line.dataset.key))
  const row = rows[at]
  if (!row) return
  const col = Number(cell.dataset.col)
  // In the wikitext of a broken row the keys are its own, to scroll it.
  if ((event.target as HTMLElement).tagName === 'PRE') {
    if (event.key === 'Escape') cell.focus()
    return
  }
  const last = row.problem ? 1 : columns.value.length
  const whole = event.ctrlKey

  const to = (index: number, column: number): void => {
    const next = rows[Math.max(0, Math.min(rows.length - 1, index))]!
    void focusOn({ key: next.key, col: column })
  }
  // The column held, which a broken row on the way may show as its only cell.
  const held = active.value?.col ?? col
  const moves: Partial<Record<string, () => void>> = {
    ArrowUp: () => to(at - 1, held),
    ArrowDown: () => to(at + 1, held),
    ArrowLeft: () => to(at, Math.max(0, col - 1)),
    ArrowRight: () => to(at, Math.min(last, col + 1)),
    Home: () => to(whole ? 0 : at, 0),
    End: () => to(whole ? rows.length - 1 : at, columns.value.length),
    PageUp: () => to(at - page, held),
    PageDown: () => to(at + page, held),
    Enter: () => begin(),
    F2: () => begin()
  }
  function begin(): void {
    if (col === 0) emit('open', row!.key)
    else if (row!.problem) cell!.querySelector('pre')?.focus()
    else void edit(row!.key, col)
  }
  const move = moves[event.key]
  if (!move) return
  event.preventDefault()
  move()
}

/** The header and the rows are scrolled sideways together. */
function follow(event: Event): void {
  const from = event.target as HTMLElement
  const to = from === head.value ? body.value : head.value
  if (to && to.scrollLeft !== from.scrollLeft) to.scrollLeft = from.scrollLeft
}
</script>

<template>
  <div
    class="ml-grid"
    role="grid"
    :aria-label="label"
    :aria-rowcount="items.length + 1"
    :aria-colcount="columns.length + 1"
    :aria-readonly="readonly || undefined"
    :style="{ '--ml-number': `${widths[0]}rem`, '--ml-ids': `${idsWidth}rem` }"
    @keydown="keydown"
  >
    <div ref="head" class="ml-head" role="rowgroup" @scroll="follow">
      <div
        class="ml-row"
        role="row"
        aria-rowindex="1"
        :style="{ gridTemplateColumns: template, width: total }"
      >
        <div class="ml-cell ml-cell--number" role="columnheader" aria-colindex="1">
          {{ msg('row-number') }}
        </div>
        <div
          v-for="(column, at) in columns"
          :key="column.field.name"
          class="ml-cell"
          :class="{ 'ml-cell--id': column.id }"
          role="columnheader"
          :aria-colindex="at + 2"
        >
          {{ column.label }}
        </div>
      </div>
    </div>
    <div
      ref="body"
      data-body
      class="ml-body"
      :class="{ 'ml-body--editing': editing }"
      role="rowgroup"
      @scroll="follow"
    >
      <div :style="{ width: total }" role="presentation">
        <template v-for="{ item, line, above } in mounted" :key="item.id">
          <div v-if="above" :style="{ height: `${above}px` }" role="presentation" />
          <div
            v-if="!item.row"
            class="ml-heading"
            role="row"
            :aria-rowindex="line"
            :style="{ height: `${item.height}px` }"
          >
            <div role="gridcell" :aria-colspan="columns.length + 1">
              <span>{{ item.heading }}</span>
            </div>
          </div>
          <ListRow
            v-else
            :view="item.row"
            :number="numberOf(item.row.key)"
            :line="line"
            :columns="columns"
            :template="template"
            :height="item.height"
            :notes="notes.get(item.row.key)"
            :active="
              tabbable?.key === item.row.key ? colIn(item.row, tabbable.col) : null
            "
            :editing="editing?.key === item.row.key ? editing.col : null"
            :language="language"
            :wikitext="item.row.problem ? wikitext(item.row.row!) : undefined"
            @activate="activate"
            @edit="edit"
            @commit="commit"
            @done="done"
            @open="emit('open', $event)"
          />
        </template>
        <div v-if="below" :style="{ height: `${below}px` }" role="presentation" />
      </div>
    </div>
  </div>
</template>

<style>
/* Under the classes of the editor alone, so that nothing of the wiki's page is touched. */
.ml-grid {
  color: var(--color-base, #202122);
  background-color: var(--background-color-base, #fff);
  border: 1px solid var(--border-color-subtle, #c8ccd1);
  font-size: 0.875rem;
  line-height: 1.4;
}

.ml-head {
  position: sticky;
  top: 0;
  z-index: 3;
  overflow-x: auto;
  scrollbar-width: thin;
  background-color: var(--background-color-neutral-subtle, #f8f9fa);
  border-bottom: 1px solid var(--border-color-base, #a2a9b1);
}

.ml-body {
  overflow-x: auto;
  container-type: inline-size;
}

/* Room for the menu of a choice on a short page. */
.ml-body--editing {
  min-height: 18rem;
}

.ml-grid .ml-row {
  display: grid;
  box-sizing: border-box;
  border-bottom: 1px solid var(--border-color-muted, #dadde3);
}

.ml-grid .ml-head .ml-row {
  border-bottom: 0;
  font-weight: 700;
}

.ml-grid .ml-cell {
  position: relative;
  box-sizing: border-box;
  min-width: 0;
  padding: 0.25rem 0.5rem;
  background-color: var(--background-color-base, #fff);
  cursor: text;
}

.ml-grid .ml-row--broken {
  grid-template-rows: 100%;
}

/* A cell brought into view stands clear of the header and of the columns that stay. */
.ml-grid .ml-body .ml-cell {
  scroll-margin-top: 3rem;
  scroll-margin-inline-start: calc(var(--ml-number) + var(--ml-ids));
}

.ml-grid .ml-head .ml-cell {
  overflow: hidden;
  background-color: var(--background-color-neutral-subtle, #f8f9fa);
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: default;
}

.ml-grid .ml-cell--number {
  position: sticky;
  left: 0;
  z-index: 2;
  color: var(--color-subtle, #54595d);
  text-align: end;
  cursor: pointer;
}

.ml-grid .ml-cell--id {
  position: sticky;
  left: var(--ml-number);
  z-index: 2;
  border-inline-end: 1px solid var(--border-color-subtle, #c8ccd1);
}

/* On a narrow screen the id alone stays. */
@media (max-width: 640px) {
  .ml-grid .ml-cell--number {
    position: relative;
  }

  .ml-grid .ml-cell--id {
    left: 0;
  }

  .ml-grid .ml-body .ml-cell {
    scroll-margin-inline-start: var(--ml-ids);
  }
}

/* Its content lies over the cell, so that on focus it can grow over the rows below. */
.ml-grid .ml-cell__content {
  position: absolute;
  inset: 0;
  box-sizing: border-box;
  padding: 0.25rem 0.5rem;
  overflow: hidden;
  overflow-wrap: anywhere;
  background-color: inherit;
}

.ml-grid .ml-cell__value {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ml-grid .ml-cell__value--alone {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  white-space: pre-line;
}

.ml-grid .ml-cell--id .ml-cell__value,
.ml-grid .ml-cell--number .ml-cell__value,
.ml-grid .ml-cell--wikidata .ml-cell__value,
.ml-grid .ml-cell--lat .ml-cell__value,
.ml-grid .ml-cell--lon .ml-cell__value {
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}

.ml-grid .ml-cell__label,
.ml-grid .ml-tag {
  display: block;
  overflow: hidden;
  color: var(--color-subtle, #54595d);
  font-size: 0.75rem;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ml-grid .ml-note {
  display: flex;
  gap: 0.25rem;
  margin: 0;
  color: var(--color-base, #202122);
  font-size: 0.75rem;
  line-height: 1.25;
  text-align: start;
}

.ml-grid .ml-note > span:last-child {
  display: -webkit-box;
  min-width: 0;
  overflow: hidden;
  overflow-wrap: break-word;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.ml-grid .ml-note .cdx-icon {
  color: var(--color-warning, #886425);
}

.ml-grid .ml-cell--stops .ml-note .cdx-icon {
  color: var(--color-error, #bf3c2c);
}

.ml-grid .ml-cell--noted {
  background-color: var(--background-color-warning-subtle, #fdf2d5);
}

.ml-grid .ml-cell--stops.ml-cell--noted {
  background-color: var(--background-color-error-subtle, #ffe9e5);
}

/* A bar beside the value and not a colour alone. */
.ml-grid .ml-cell--changed {
  box-shadow: inset 4px 0 0 var(--color-progressive, #36c);
}

.ml-grid .ml-cell--changed .ml-cell__content {
  box-shadow: inset 4px 0 0 var(--color-progressive, #36c);
  font-weight: 700;
}

.ml-grid .ml-row--added .ml-cell {
  border-top: 1px dashed var(--color-progressive, #36c);
  border-bottom: 1px dashed var(--color-progressive, #36c);
}

.ml-grid .ml-cell:focus {
  z-index: 4;
  outline: 2px solid var(--color-progressive, #36c);
  outline-offset: -2px;
}

/* The whole of what the cell holds. */
.ml-grid .ml-cell:focus > .ml-cell__content {
  bottom: auto;
  min-height: 100%;
  overflow: visible;
  outline: 2px solid var(--color-progressive, #36c);
  outline-offset: -2px;
  box-shadow: 0 2px 6px var(--box-shadow-color-alpha-base, rgba(0, 0, 0, 0.2));
}

.ml-grid .ml-cell:focus > .ml-cell__content * {
  display: block;
  overflow: visible;
  -webkit-line-clamp: none;
  white-space: pre-wrap;
}

.ml-grid .ml-cell:focus > .ml-cell__content .ml-note {
  display: flex;
}

.ml-grid .ml-cell:focus > .ml-cell__content .ml-hidden {
  display: none;
}

.ml-grid .ml-cell--editing {
  z-index: 5;
}

.ml-grid .ml-cell__input {
  position: absolute;
  top: 0.25rem;
  inset-inline-start: 0.25rem;
  width: calc(100% - 0.5rem);
  background-color: var(--background-color-base, #fff);
}

.ml-grid .ml-cell__input .cdx-combobox,
.ml-grid .ml-cell__input .cdx-text-input {
  width: 100%;
  min-width: 0;
}

.ml-grid .ml-heading {
  display: flex;
  align-items: center;
  box-sizing: border-box;
  border-bottom: 1px solid var(--border-color-base, #a2a9b1);
  background-color: var(--background-color-interactive-subtle, #f8f9fa);
  font-weight: 700;
}

.ml-grid .ml-heading [role='gridcell'] {
  position: sticky;
  left: 0;
  padding: 0 0.5rem;
}

.ml-grid .ml-broken {
  grid-column: 2 / -1;
  min-height: 0;
  cursor: default;
}

/* In sight however far the table is scrolled sideways. */
.ml-grid .ml-broken__inner {
  position: sticky;
  left: var(--ml-number);
  display: flex;
  flex-direction: column;
  gap: 0.25rem;
  width: calc(100cqw - var(--ml-number) - 1.5rem);
  height: 100%;
}

.ml-grid .ml-broken .ml-note > span:last-child {
  -webkit-line-clamp: 4;
}

.ml-grid .ml-broken pre {
  flex: 1;
  min-height: 0;
  margin: 0;
  padding: 0.25rem 0.5rem;
  overflow: auto;
  border: 1px solid var(--border-color-subtle, #c8ccd1);
  background-color: var(--background-color-neutral-subtle, #f8f9fa);
  font-size: 0.75rem;
  white-space: pre-wrap;
}

.ml-hidden {
  position: absolute;
  overflow: hidden;
  width: 1px;
  height: 1px;
  clip-path: inset(50%);
  white-space: nowrap;
}
</style>
