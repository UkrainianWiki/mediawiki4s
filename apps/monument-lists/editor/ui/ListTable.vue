<script setup lang="ts">
/**
 * The rows of a page as a grid, under the headings of its tables. Only the lines near the window
 * are mounted, and the rows that hold the focus or an input; `aria-rowcount` and `aria-rowindex`
 * tell the rest to a screen reader. The keys move as in the ARIA grid pattern.
 */
import { computed, nextTick, onBeforeUnmount, onMounted, onUpdated, shallowRef, useTemplateRef, watch } from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import { useMessages } from '../i18n/messages.ts'
import { nextId } from '../ids.ts'
import type { Sign } from '../signs.ts'
import type { ListFinding, Offer, RowView } from '../state/useList.ts'
import { unlinked } from '../parts.ts'
import type { Span } from '../wikitext/page.ts'
import type { Action } from './actions.ts'
import { brokenHeight, fixLabel, signLines } from './broken.ts'
import type { Draft } from './BrokenRow.vue'
import { columnsOf, labelIn, sizeColumns } from './columns.ts'
import { belowOf, rowLayout, type RowLayout } from './layout.ts'
import type { Ending } from './ListCell.vue'
import ListRow from './ListRow.vue'
import { framed, widthTaker } from './measure.ts'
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
  /** Whether every field has a column, not only those shown at first. */
  all: boolean
  /** Whether the page takes no change now. */
  readonly: boolean
  wikitext: (row: number) => string
  /** Where a row of the page as read begins in its text. */
  offset: (row: number) => number
  /** The fixes of a finding that is a sign. */
  offers: (finding: ListFinding) => Offer[]
}>()
const emit = defineEmits<{
  commit: [key: number, field: string, value: string]
  /** The person asks for the whole of a row, by its number. */
  open: [key: number]
  apply: [offers: Offer[]]
  mend: [key: number, span?: Span]
  /** `done` closes the person's text, once it is taken. */
  rewrite: [key: number, text: string, done: () => void]
  /** A row is gone to that the search has left out. */
  reveal: []
}>()

const msg = useMessages()

const columns = computed(() => columnsOf(props.config, props.language, props.all))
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

// Read, never set: the page that holds the editor decides the size of the text.
const rem = parseFloat(getComputedStyle(document.documentElement).fontSize) || 16

/** The room across the table in rem: that of a wide screen until it can be measured. */
const room = shallowRef(80)
const narrow = computed(() => room.value < 40)

const numberWidth = computed(() => (narrow.value ? 2.5 : 3))
const warned = computed(
  () => new Set([...notes.value.values()].flatMap(note => Object.keys(note.cells)))
)
const widths = computed(() =>
  sizeColumns(
    columns.value,
    props.rows,
    warned.value,
    room.value - numberWidth.value,
    narrow.value
  )
)
const template = computed(() =>
  [numberWidth.value, ...widths.value].map(width => `${width}rem`).join(' ')
)
const total = computed(
  () => `${widths.value.reduce((sum, width) => sum + width, numberWidth.value)}rem`
)

/** What the id columns take, which lie over whatever is scrolled under them. */
const idsWidth = computed(() =>
  columns.value.reduce((sum, column, at) => sum + (column.id ? widths.value[at]! : 0), 0)
)

/** The broken rows whose whole wikitext was asked for. */
const whole = shallowRef<ReadonlySet<number>>(new Set())
function showAll(key: number): void {
  const next = new Set(whole.value)
  if (!next.delete(key)) next.add(key)
  whole.value = next
}

/** The name of a monument, to tell which row is broken: the first field of text that is no id. */
const nameColumn = computed(() =>
  columns.value.find(column => !column.id && column.field.kind === 'text')
)

const signsOfRows = computed(() => {
  const made = new Map<number, Sign[]>()
  for (const { row, sign } of props.findings) {
    if (row === undefined || !sign) continue
    const of = made.get(row)
    if (of) of.push(sign)
    else made.set(row, [sign])
  }
  return made
})

/** The fixes of one finding, each found again as it is taken, the page being another by then. */
function fixesFor(finding: ListFinding): Action[] {
  const same = ({ fix }: Offer) => JSON.stringify([fix.kind, fix.values])
  // By what it says: its places move as the page is mended above it.
  const told = ({ row, kind, field, sign }: ListFinding) =>
    JSON.stringify([row, kind, field, sign?.kind, sign?.text])
  const anew = () => props.findings.find(one => told(one) === told(finding))
  return props.offers(finding).map(offer => ({
    label: fixLabel(msg, offer.sign, offer.fix),
    // Not said again where the label says what goes.
    description: ((): string | undefined => {
      const { loses } = offer.fix
      if (loses === undefined || fixLabel(msg, offer.sign, offer.fix).includes(loses)) return undefined
      return msg('fix-loses', loses)
    })(),
    safe: offer.fix.safe,
    preview: offer.fix,
    run: () => {
      const found = anew()
      const now = found && props.offers(found).find(one => same(one) === same(offer))
      // Nothing where the fault is gone, which the person is told.
      emit('apply', now ? [now] : [])
    }
  }))
}

function twiceActions({ row, field, other }: ListFinding): Action[] {
  const goes = { label: msg('fix-go', msg('row-ref', numberOf(other!))), safe: false, run: () => void go(other!) }
  const idOf = (view: RowView): string => view.values.get(field!) ?? ''
  const freeNow = (): string | undefined => {
    const view = props.rows.find(one => one.key === row)
    return view && nextId(idOf(view), props.rows.map(idOf), props.config)
  }
  const free = freeNow()
  if (free === undefined) return [goes]
  const run = (): void => {
    const still = props.findings.some(one => one.row === row && one.kind === 'id-twice')
    if (still && freeNow() === free) commit(row!, field!, free)
    else emit('apply', [])
  }
  const takes = { label: msg('fix-next-id', free), safe: false, run }
  return [goes, takes]
}

/** The ways to mend what is told at a cell, or without a field at the row's number. */
function ask(key: number, field?: string): Action[] {
  const shown = new Set(columns.value.map(column => column.field.name))
  const here = (finding: ListFinding): boolean =>
    field === undefined
      ? finding.field === undefined || !shown.has(finding.field)
      : finding.field === field
  return props.findings
    .filter(finding => finding.row === key && here(finding))
    .flatMap(finding =>
      finding.sign ? fixesFor(finding) : finding.kind === 'id-twice' ? twiceActions(finding) : []
    )
}

// By what it says and not by itself: a row that looks the same keeps the sign it was drawn with.
const askSign = (key: number, sign: Sign): Action[] => {
  const told = JSON.stringify(sign)
  const finding = props.findings.find(
    one => one.row === key && one.sign && JSON.stringify(one.sign) === told
  )
  return finding ? fixesFor(finding) : []
}

/** What a broken row shows. */
function brokenOf(row: RowView) {
  const at = row.row!
  const wikitext = props.wikitext(at)
  const offset = props.offset(at)
  // A row that the reader refuses for what the signs do not name says why in general.
  const signs = signsOfRows.value.get(row.key) ?? [
    { kind: row.problem!, row: at, text: '', at: [] }
  ]
  const known = [...columns.value.filter(column => column.id), nameColumn.value]
    .flatMap(column => {
      const value = column && row.values.get(column.field.name)
      if (!value) return []
      // The value of an unclosed row may run on over the fields that follow it.
      const line = value.split(/\n/)[0]!
      const short = line.length > 40 ? `${line.slice(0, 39)}…` : line
      return [`${labelIn(column.field.label, props.language)}: ${short}`]
    })
    .join(' · ')
  // As many characters as the box holds, so that the fault is never out of sight to the side.
  const most = Math.max(24, Math.min(120, Math.floor((room.value - numberWidth.value - 3) / 0.46)))
  const across = room.value - numberWidth.value
  return {
    wikitext,
    offset,
    signs,
    known,
    whole: whole.value.has(row.key),
    most,
    lines: signs.map(sign => signLines(msg, sign, across, narrow.value)),
    draft: drafts.value.get(row.key)
  }
}

/** The wikitext that the person is writing, by the key of its row. */
const drafts = shallowRef<ReadonlyMap<number, Draft>>(new Map())
function setDraft(key: number, draft?: Draft): void {
  const next = new Map(drafts.value)
  if (draft) next.set(key, draft)
  else next.delete(key)
  drafts.value = next
}

interface Line {
  layout: RowLayout
  broken?: ReturnType<typeof brokenOf>
}

// Kept while they say the same, so that the other rows are not drawn again.
let drawn = new Map<number, { signature: string; line: Line }>()
const lines = computed(() => {
  const next: typeof drawn = new Map()
  const word = (label: string, text: string): string => msg('row-word', label, text)
  for (const row of props.rows) {
    const note = notes.value.get(row.key)
    const layout = rowLayout(
      row,
      row.problem ? [] : columns.value,
      widths.value,
      note,
      // A warning about a row as a whole stands under it; a narrow screen puts all of them there.
      narrow.value ? belowOf(note, columns.value, word) : (note?.row ?? []),
      narrow.value,
      room.value,
      msg('yes')
    )
    const broken = row.problem ? brokenOf(row) : undefined
    if (broken) {
      const across = room.value - numberWidth.value
      const height = brokenHeight(msg, broken, across, narrow.value, !!broken.draft)
      layout.height = Math.max(layout.height, height + layout.below)
    }
    const line = { layout, broken }
    const signature = JSON.stringify(line)
    const old = drawn.get(row.key)
    next.set(row.key, old?.signature === signature ? old : { signature, line })
  }
  drawn = next
  return next
})

const pixels = (height: number): number => Math.round(height * rem)

type Item =
  | { id: string; heading: string; row?: undefined; height: number }
  | { id: number; row: RowView; height: number; heading?: undefined }

const items = computed<Item[]>(() =>
  props.tables.flatMap(({ heading }, table): Item[] => {
    const rows = props.shown.filter(row => row.table === table)
    if (props.filtering && rows.length === 0) return []
    const name = unlinked(heading) || msg('table', table + 1)
    return [
      { id: `table ${table}`, heading: name, height: pixels(2.5) },
      ...rows.map(row => ({
        id: row.key,
        row,
        height: pixels(lines.value.get(row.key)!.line.layout.height)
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

// The table's own width and not that of its rows: a scroll bar of theirs would make the width
// depend on how high they came out.
const grid = useTemplateRef<HTMLElement>('grid')
const take = widthTaker()
function measure(): void {
  const width = take(grid.value?.clientWidth ?? 0, window.innerWidth)
  if (width !== undefined) room.value = width / rem
}
const measured = framed(measure)
let sized: ResizeObserver | undefined
onMounted(() => {
  measure()
  window.addEventListener('resize', measured.ask)
  if (typeof ResizeObserver !== 'undefined') {
    sized = new ResizeObserver(measured.ask)
    sized.observe(grid.value!)
  }
})
onUpdated(measured.ask)
onBeforeUnmount(() => {
  window.removeEventListener('resize', measured.ask)
  sized?.disconnect()
  measured.cancel()
})

// The columns are other ones now, and a cell is known by its place among them.
watch(
  () => props.all,
  () => (active.value = editing.value = undefined)
)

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
  const locked = rowsShown.value.find(one => one.key === key)?.locked
  const field = columns.value[col - 1]?.field.name
  if (locked && field !== undefined && (locked.fields === undefined || locked.fields.has(field))) {
    await focusOn({ key, col })
    return
  }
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

/** To the row a warning names, in the column the person was in. */
async function go(key: number): Promise<void> {
  const col = active.value?.col ?? 1
  if (!rowsShown.value.some(row => row.key === key)) {
    emit('reveal')
    await nextTick()
  }
  await focusOn({ key, col })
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
  // In the wikitext of a broken row, on a button and in a menu the keys are their own.
  const target = event.target as HTMLElement
  if (['PRE', 'BUTTON', 'TEXTAREA'].includes(target.tagName) || target.closest('.ml-quickfix')) {
    if (event.key === 'Escape') cell.focus()
    return
  }
  const last = row.problem ? 1 : columns.value.length
  const far = event.ctrlKey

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
    Home: () => to(far ? 0 : at, 0),
    End: () => to(far ? rows.length - 1 : at, columns.value.length),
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

// A value that grows past the last row would give the rows a scrolling box of their own, with a
// second scroll bar beside the page's: room is made under them instead.
const under = shallowRef(0)

// A text area grows after it is opened, and as it is typed in: the room follows what is grown.
let watched: ResizeObserver | undefined
onBeforeUnmount(() => watched?.disconnect())

async function makeRoom(): Promise<void> {
  await nextTick()
  const table = body.value
  const cell = table?.contains(document.activeElement)
    ? document.activeElement!.closest('.ml-cell')
    : null
  const grown = cell?.querySelectorAll<HTMLElement>(
    // Not the menus: the library places them and sets their height, within the room there is.
    ':scope > .ml-cell__content, :scope > .ml-cell__input'
  )
  watched?.disconnect()
  if (!table || !grown?.length) {
    under.value = 0
    return
  }
  if (typeof ResizeObserver !== 'undefined') {
    watched = new ResizeObserver(() => measureRoom(table, grown))
    grown.forEach(one => watched!.observe(one))
  }
  measureRoom(table, grown)
}

function measureRoom(table: HTMLElement, grown: NodeListOf<HTMLElement>): void {
  // The bottom of the rows without the room already made: that which stands in the page, since the
  // observer may tell again before a new one is put there.
  const bottom = table.getBoundingClientRect().bottom - (parseFloat(table.style.paddingBottom) || 0)
  // Where the lowest of them stands, however far the box has scrolled itself to the caret.
  const lowest =
    table.scrollTop + Math.max(...[...grown].map(one => one.getBoundingClientRect().bottom))
  under.value = Math.max(0, Math.ceil(lowest - bottom))
  // With the room made there is nothing to scroll to: the rows go back to their place.
  if (table.scrollTop && under.value) void nextTick(() => (table.scrollTop = 0))
}

/** The focus goes to the cell it was last in, as after what took it away. */
function refocus(): void {
  const held = tabbable.value
  if (held) void focusOn(held)
}
defineExpose({ refocus })

/** The header and the rows are scrolled sideways together. */
function follow(event: Event): void {
  const from = event.target as HTMLElement
  const to = from === head.value ? body.value : head.value
  if (to && to.scrollLeft !== from.scrollLeft) to.scrollLeft = from.scrollLeft
}
</script>

<template>
  <div
    ref="grid"
    class="ml-grid"
    :class="{ 'ml-grid--narrow': narrow }"
    role="grid"
    :aria-label="label"
    :aria-rowcount="items.length + 1"
    :aria-colcount="columns.length + 1"
    :aria-readonly="readonly || undefined"
    :style="{ '--ml-number': `${numberWidth}rem`, '--ml-ids': `${idsWidth}rem` }"
    @keydown="keydown"
  >
    <div ref="head" class="ml-head" role="rowgroup" tabindex="-1" @scroll="follow">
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
      :style="{ paddingBottom: under ? `${under}px` : undefined }"
      role="rowgroup"
      @scroll="follow"
      @focusin="makeRoom"
      @focusout="makeRoom"
      @input="makeRoom"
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
              <span :lang="config.lang">{{ item.heading }}</span>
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
            :lang="config.lang"
            :layout="lines.get(item.row.key)!.line.layout"
            :broken="lines.get(item.row.key)!.line.broken"
            :narrow="narrow"
            :ask="ask"
            :ask-sign="askSign"
            @activate="activate"
            @edit="edit"
            @commit="commit"
            @done="done"
            @open="emit('open', $event)"
            @show-all="showAll"
            @mend="(key: number, span?: Span) => emit('mend', key, span)"
            @rewrite="(key: number, text: string) => emit('rewrite', key, text, () => setDraft(key))"
            @draft="setDraft"
            @go="go"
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
  /* The rows left out are made up for exactly; a browser that holds its place by a row would move
     the page again, and by a row that is soon left out. */
  overflow-anchor: none;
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
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  background-color: var(--background-color-neutral-subtle, #f8f9fa);
  overflow-wrap: break-word;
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
.ml-grid--narrow .ml-cell--number {
  position: relative;
}

.ml-grid--narrow .ml-cell--id {
  left: 0;
}

.ml-grid--narrow .ml-body .ml-cell--id .ml-cell__value {
  font-size: 0.75rem;
}

.ml-grid--narrow .ml-body .ml-cell {
  scroll-margin-inline-start: var(--ml-ids);
}

/* The warnings under the values, as wide as the screen. */
.ml-grid .ml-below {
  position: sticky;
  left: 0;
  grid-column: 1 / -1;
  box-sizing: border-box;
  width: 100cqw;
  padding: 0 0.5rem;
  overflow: hidden;
}

/* Its content lies over the cell, so that on focus it can grow over the rows below. */
.ml-grid .ml-cell__content {
  position: absolute;
  inset: 0;
  box-sizing: border-box;
  padding: 0.5rem 0.5rem 0;
  overflow: hidden;
  overflow-wrap: anywhere;
  background-color: inherit;
}

.ml-grid .ml-cell__value {
  display: block;
  overflow: hidden;
  line-height: 1.25rem;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ml-grid .ml-cell__value--two {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  white-space: pre-line;
}

/* In the colour of a link, and no link: a click edits the cell. */
.ml-grid .ml-link {
  color: var(--color-progressive, #36c);
}

.ml-grid .ml-cell__value .cdx-icon {
  margin-inline-end: 0.25rem;
  color: var(--color-warning, #886425);
}

.ml-grid .ml-cell--stops .ml-cell__value .cdx-icon {
  color: var(--color-error, #bf3c2c);
}

/* What a choice stands for: in the title, to a screen reader, and on focus. */
.ml-grid .ml-cell__label {
  position: absolute;
  overflow: hidden;
  width: 1px;
  height: 1px;
  clip-path: inset(50%);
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
  color: var(--color-subtle, #54595d);
  font-size: 0.75rem;
  line-height: 1rem;
}

.ml-grid .ml-tag {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ml-grid .ml-note {
  display: flex;
  gap: 0.25rem;
  margin: 0;
  color: var(--color-base, #202122);
  font-size: 0.75rem;
  line-height: 1rem;
  text-align: start;
}

.ml-grid .ml-note > span:last-child {
  display: -webkit-box;
  min-width: 0;
  overflow: hidden;
  overflow-wrap: anywhere;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: var(--ml-lines, 2);
}

/* A menu of fixes is not cut by its cell, and lies over the cells around it. */
.ml-grid .ml-cell:has(.ml-quickfix [aria-expanded='true']) {
  z-index: 4;
}

.ml-grid .ml-cell:has(.ml-quickfix [aria-expanded='true']) > .ml-cell__content {
  overflow: visible;
}

.ml-grid .ml-below:has(.ml-quickfix [aria-expanded='true']) {
  z-index: 4;
  overflow: visible;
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

.ml-grid .ml-cell:focus > .ml-cell__content :is(.ml-cell__value, .ml-tag) {
  display: block;
  overflow: visible;
  -webkit-line-clamp: none;
  white-space: pre-wrap;
}

.ml-grid .ml-cell:focus > .ml-cell__content .ml-note > span:last-child {
  display: block;
  overflow: visible;
  -webkit-line-clamp: none;
}

.ml-grid .ml-cell:focus > .ml-cell__content .ml-cell__label {
  position: static;
  width: auto;
  height: auto;
  clip-path: none;
}

/* A long value is read the easier across more than its column. */
.ml-grid .ml-cell:focus > .ml-cell__content:has(.ml-cell__value--two) {
  right: auto;
  width: max(100%, 18rem);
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

/* A column is only as wide as what it holds; a choice or a text takes more room to be made. */
.ml-grid .ml-cell--choice .ml-cell__input,
.ml-grid .ml-cell--text .ml-cell__input,
.ml-grid .ml-cell--place .ml-cell__input,
.ml-grid .ml-cell--reference .ml-cell__input {
  width: max(calc(100% - 0.5rem), 14rem);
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
.ml-grid .ml-broken .ml-broken__inner {
  position: sticky;
  max-height: 100%;
  overflow: hidden;
  left: var(--ml-number);
  width: calc(100cqw - var(--ml-number) - 1.5rem);
}

.ml-grid--narrow .ml-broken .ml-broken__inner {
  left: 0;
}

/* The button of a fix under its message, where there is no room beside it. */
.ml-grid--narrow .ml-broken .ml-sign {
  flex-direction: column;
  align-items: flex-start;
  gap: 0;
}

/* The menu of fixes lies over the rows around. */
.ml-grid .ml-broken:has(.ml-quickfix [aria-expanded='true']) {
  z-index: 5;
}

.ml-grid .ml-broken:has(.ml-quickfix [aria-expanded='true']) .ml-broken__inner {
  overflow: visible;
}

.ml-grid .ml-goto {
  padding: 0;
  border: 0;
  color: var(--color-progressive, #36c);
  background: none;
  font: inherit;
  text-decoration: underline;
  cursor: pointer;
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
