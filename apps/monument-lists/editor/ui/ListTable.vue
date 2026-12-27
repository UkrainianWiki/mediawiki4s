<script setup lang="ts">
/**
 * The rows of a page as a grid, under the headings of its tables. Only the lines near the window
 * are mounted, and the rows that hold the focus or an input; `aria-rowcount` and `aria-rowindex`
 * tell the rest to a screen reader. The keys move as in the ARIA grid pattern.
 */
import { CdxButton, CdxIcon } from '@wikimedia/codex'
import { cdxIconAdd } from '@wikimedia/codex-icons'
import {
  computed,
  inject,
  nextTick,
  onBeforeUnmount,
  onMounted,
  onUpdated,
  shallowRef,
  useId,
  useTemplateRef,
  watch
} from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import { useMessages } from '../i18n/messages.ts'
import type { ListFinding, Offer, RowView } from '../state/useList.ts'
import { pastedLines } from '../paste.ts'
import { unlinked } from '../parts.ts'
import type { Span } from '../wikitext/page.ts'
import type { Action } from './actions.ts'
import { asking } from './asking.ts'
import { brokenHeight, brokenRow, signLines, signsByRow } from './broken.ts'
import { outdated, type Draft } from './drafts.ts'
import { sizeColumns } from './columns.ts'
import { columnsOf, monumentOf } from '../fields.ts'
import { belowOf, rowLayout, type RowLayout } from './layout.ts'
import type { Ending } from './ListCell.vue'
import ListRow from './ListRow.vue'
import { framed, widthTaker } from './measure.ts'
import { rowNotes } from './notes.ts'
import { rowsKey } from './rowMenu.ts'
import type { Pasted } from './PasteDialog.vue'
import TickBox from './TickBox.vue'
import { useEditor } from './context.ts'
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
  /** The row whose form is open beside the table. */
  current?: number
  /** The wikitext being written, by the key of its row. */
  drafts: ReadonlyMap<number, Draft>
  /** The keys of the ticked rows. */
  ticked: ReadonlySet<number>
  /** The fixes of a finding that is a sign. */
  offers: (finding: ListFinding) => Offer[]
}>()
const emit = defineEmits<{
  commit: [key: number, field: string, value: string]
  /** The person asks for the whole of a row, by its number. */
  open: [key: number]
  apply: [offers: Offer[]]
  mend: [key: number, span?: Span]
  draft: [key: number, draft?: Draft]
  /** `done` closes the person's text, once it is taken. */
  rewrite: [key: number, text: string, done: () => void]
  /** A row is gone to that the search has left out. */
  reveal: []
  /** What was done to a value pasted or typed in a cell. */
  told: [text: string]
  /** A row's tick is turned over; `shown` is the order a range is taken in. */
  tick: [key: number, range: boolean, shown: number[]]
  tickAll: [keys: number[], on: boolean]
  /** Several lines were pasted: they are to be shown as a column before anything is written. */
  paste: [pasted: Pasted]
}>()

const msg = useMessages()
const uid = useId()
const rowActions = inject(rowsKey)

const columns = computed(() => columnsOf(props.config, props.language, props.all))
// Those of the page as it will be saved: a removed row has none.
const numbers = computed(
  () => new Map(props.rows.filter(row => !row.removed).map((row, i) => [row.key, i + 1]))
)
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

// The tick box stands beside the number; four figures take more.
const numberWidth = computed(
  () => (narrow.value ? 4.75 : 5) + (props.rows.length > 999 ? 0.5 : 0)
)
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

const signsOfRows = computed(() => signsByRow(props.findings))

const asked = asking({
  findings: () => props.findings,
  rows: () => props.rows,
  config: props.config,
  msg,
  numberOf: key => numberOf(key),
  offers: finding => props.offers(finding),
  apply: offers => emit('apply', offers),
  commit: (key, field, value) => commit(key, field, value),
  go: key => void go(key)
})
const askSign = asked.askSign
/** The ways to mend what is told at a cell, or without a field at the row's number. */
function ask(key: number, field?: string): Action[] {
  return asked.ask(key, new Set(columns.value.map(column => column.field.name)), field)
}

/** What a broken row shows. */
function brokenOf(row: RowView) {
  const told = brokenRow(row, columns.value, props.language, {
    wikitext: props.wikitext,
    offset: props.offset,
    signs: key => signsOfRows.value.get(key)
  })
  // As many characters as the box holds, so that the fault is never out of sight to the side.
  const most = Math.max(24, Math.min(120, Math.floor((room.value - numberWidth.value - 3) / 0.46)))
  const across = room.value - numberWidth.value
  return {
    ...told,
    whole: whole.value.has(row.key),
    most,
    lines: told.signs.map(sign => signLines(msg, sign, across, narrow.value)),
    draft: props.drafts.get(row.key)
  }
}

/** Whether a row is shown as its wikitext: a broken one, or one whose text is being written. */
// A removed one takes no text: it is shown as it was read.
const asText = (row: RowView): boolean =>
  !row.removed && (row.problem !== undefined || props.drafts.has(row.key))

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
      asText(row) ? [] : columns.value,
      widths.value,
      note,
      // A warning about a row as a whole stands under it; a narrow screen puts all of them there.
      narrow.value ? belowOf(note, columns.value, word) : (note?.row ?? []),
      narrow.value,
      room.value,
      msg('yes')
    )
    // Its button and its tags, one under the other.
    if (row.removed) {
      layout.height = Math.max(layout.height, props.drafts.has(row.key) ? 4.5 : 3.5)
    }
    const broken = asText(row) ? brokenOf(row) : undefined
    if (broken) {
      const across = room.value - numberWidth.value
      const stale = outdated(broken.draft, broken.wikitext) ? (narrow.value ? 2.25 : 1.25) : 0
      const height = brokenHeight(msg, broken, across, narrow.value, !!broken.draft) + stale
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
  | { id: string; table: number; heading: string; row?: undefined; height: number }
  | { id: number; row: RowView; height: number; heading?: undefined }

const items = computed<Item[]>(() =>
  props.tables.flatMap(({ heading }, table): Item[] => {
    const rows = props.shown.filter(row => row.table === table)
    if (props.filtering && rows.length === 0) return []
    const name = unlinked(heading) || msg('table', table + 1)
    return [
      { id: `table ${table}`, table, heading: name, height: pixels(2.5) },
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
const live = computed(() => rowsShown.value.filter(row => !row.removed))
const keysShown = computed(() => live.value.map(row => row.key))

const keysOfTable = computed(() => {
  const tables = new Map<number, number[]>()
  for (const row of live.value) {
    const keys = tables.get(row.table)
    if (keys) keys.push(row.key)
    else tables.set(row.table, [row.key])
  }
  return tables
})
const allTicked = (keys: readonly number[] = []): boolean =>
  keys.length > 0 && keys.every(key => props.ticked.has(key))
const someTicked = (keys: readonly number[] = []): boolean =>
  keys.some(key => props.ticked.has(key))
const tickKeys = (keys: number[] = []): void => emit('tickAll', keys, !allTicked(keys))

const tick = (key: number, range: boolean): void => emit('tick', key, range, keysShown.value)

/** A click on a box leaves the focus on it, where the arrows would not move. */
function clicked(key: number, range: boolean): void {
  tick(key, range)
  void focusOn({ key, col: 0 })
}

/**
 * Several lines pasted into a cell, or into its input, are a column. One line is pasted as
 * anywhere, and so is anything into a box whose value has lines already.
 */
function pasted(event: ClipboardEvent): void {
  const target = event.target as HTMLElement
  const cell = target.closest<HTMLElement>('[data-col]')
  const line = cell?.closest<HTMLElement>('[data-key]')
  if (props.readonly || !cell || !line) return
  const key = Number(line.dataset.key)
  const row = rowsShown.value.find(one => one.key === key)
  if (!row || row.removed || asText(row)) return
  const text = event.clipboardData?.getData('text/plain') ?? ''
  if (pastedLines(text).length < 2) return
  const box =
    target instanceof HTMLTextAreaElement ||
    (target instanceof HTMLInputElement && target.type !== 'checkbox')
      ? target
      : undefined
  if (box?.value.includes('\n')) return
  event.preventDefault()
  event.stopPropagation()
  const field = columns.value[Number(cell.dataset.col) - 1]?.field.name
  const from: Pasted = {
    text,
    key,
    down: !props.ticked.has(key),
    ...(field !== undefined && { field }),
    ...(box && {
      before: box.value.slice(0, box.selectionStart ?? 0),
      after: box.value.slice(box.selectionEnd ?? box.value.length)
    })
  }
  // The cell is closed first, so that what was typed in it is taken before anything is shown.
  editing.value = undefined
  void nextTick(() => emit('paste', from))
}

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

// The pictures and the files of the rows near the window are asked of the wiki, and no others.
const { files } = useEditor()
const photos = computed(() =>
  props.config.fields.filter(field => field.kind === 'photo').map(field => field.name)
)
watch(
  () =>
    JSON.stringify(
      mounted.value.flatMap(({ item }) =>
        item.row ? photos.value.map(name => item.row.values.get(name) ?? '') : []
      )
    ),
  names => files.want('table', JSON.parse(names)),
  { immediate: true }
)

// A row whose form is opened or gone to is brought into sight beside it.
watch(
  () => props.current,
  async key => {
    if (key === undefined) return
    if (active.value?.key !== key) active.value = { key, col: 0 }
    await nextTick()
    cellOf({ key, col: 0 })?.scrollIntoView?.({ block: 'nearest', inline: 'nearest' })
  }
)

const cellOf = ({ key, col }: Position): HTMLElement | null | undefined =>
  body.value?.querySelector<HTMLElement>(`[data-key="${key}"] [data-col="${col}"]`)

/** Where the focus goes for a column of a row: a broken row has one cell for all of them. */
const colIn = (row: RowView, col: number): number => (asText(row) ? Math.min(col, 1) : col)

async function focusOn(position: Position): Promise<void> {
  active.value = position
  await nextTick()
  const row = rowsShown.value.find(one => one.key === position.key)
  if (!row) return
  const cell = cellOf({ key: position.key, col: colIn(row, position.col) })
  cell?.focus({ preventScroll: true })
  cell?.scrollIntoView?.({ block: 'nearest', inline: 'nearest' })
  if (cell) keepInSight(cell)
}

// Rows above the one gone to may still grow, as their notes and pictures come, and push it out of
// the window. It is brought back for a while, until the person does anything themselves.
const followFor = 3000
const theirs = ['wheel', 'touchstart', 'pointerdown', 'keydown']
let followed: HTMLElement | undefined
let following: ReturnType<typeof setTimeout> | undefined

function letGo(): void {
  followed = undefined
  clearTimeout(following)
  for (const type of theirs) window.removeEventListener(type, letGo, true)
}
function keepInSight(cell: HTMLElement): void {
  letGo()
  followed = cell
  following = setTimeout(letGo, followFor)
  for (const type of theirs) window.addEventListener(type, letGo, true)
}
onBeforeUnmount(letGo)
watch(
  offsets,
  () => {
    if (followed === undefined || followed !== document.activeElement) return
    followed.scrollIntoView?.({ block: 'nearest', inline: 'nearest' })
  },
  { flush: 'post' }
)

function activate(key: number, col: number): void {
  const row = rowsShown.value.find(one => one.key === key)
  // Kept is the column the person was in before a broken row, which has one cell for all.
  const same = active.value?.key === key && row && colIn(row, active.value.col) === col
  if (!same) active.value = { key, col }
}

async function edit(key: number, col: number): Promise<void> {
  if (props.readonly) return
  const row = rowsShown.value.find(one => one.key === key)
  // A row shown as text has no cell to type in, and nothing would end the editing begun.
  if (row && asText(row)) return
  if (row?.removed) return void focusOn({ key, col })
  const locked = row?.locked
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
  const rows = live.value.filter(row => !asText(row))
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

/** The cell that a row's menu was opened from by its key. */
let opener: HTMLElement | undefined

// The menu keeps the key that closes it: once it has, the focus goes back to that cell.
function escaped(event: KeyboardEvent): void {
  const from = opener
  if (!(event.target as HTMLElement).closest('.ml-rowmenu') || !from?.isConnected) return
  opener = undefined
  setTimeout(() => from.focus())
}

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
  if (
    ['PRE', 'BUTTON', 'TEXTAREA', 'INPUT'].includes(target.tagName) ||
    target.closest('.ml-quickfix, .ml-rowmenu')
  ) {
    if (event.key === 'Escape') cell.focus()
    return
  }
  if (event.key === 'ContextMenu' || (event.key === 'F10' && event.shiftKey)) {
    const button = line.querySelector<HTMLElement>('.ml-rowmenu button')
    event.preventDefault()
    if (!button) return
    opener = cell
    button.focus()
    button.click()
    return
  }
  const last = asText(row) ? 1 : columns.value.length
  const far = event.ctrlKey

  const to = (index: number, column: number): void => {
    const next = rows[Math.max(0, Math.min(rows.length - 1, index))]!
    void focusOn({ key: next.key, col: column })
  }
  // The column held, which a broken row on the way may show as its only cell.
  const held = active.value?.col ?? col
  const moves: Partial<Record<string, () => void>> = {
    ' ': () => {
      if (row.removed) return
      if (event.ctrlKey) tickKeys(keysOfTable.value.get(row.table))
      else tick(row.key, event.shiftKey)
    },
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
    if (col === 0) {
      if (!row!.removed) emit('open', row!.key)
    }
    else if (asText(row!)) cell!.querySelector<HTMLElement>('pre, textarea')?.focus()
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

/** How high what a search told of was when it was last brought into sight. */
const brought = new WeakMap<Element, number>()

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
  // A scrollbar under a wide table takes of its height, and none of it is room for the rows.
  const box = table.getBoundingClientRect()
  // Its own heights are whole numbers: their difference is taken from where it really ends.
  const seen = box.bottom - Math.max(0, table.offsetHeight - table.clientHeight - table.clientTop)
  const bottom = seen - (parseFloat(table.style.paddingBottom) || 0)
  // Where the lowest of them stands, however far the box has scrolled itself to the caret.
  const lowest =
    table.scrollTop + Math.max(...[...grown].map(one => one.getBoundingClientRect().bottom))
  under.value = Math.max(0, Math.ceil(lowest - bottom))
  // What a search told of hangs under its cell, on a low row out of the window: the person asked
  // for it, so it is brought there, once the room for it is made.
  const told = [...grown].find(one => one.querySelector('.ml-found, .ml-photo__said:not(:empty)'))
  const results = told?.querySelector('.ml-found, .ml-photo__said:not(:empty)')
  if (told && results) {
    // Only as they come or grow: each key typed makes room anew, and would pull the page back.
    const height = results.getBoundingClientRect().height
    if (height > (brought.get(results) ?? -1)) {
      void nextTick(() => told.scrollIntoView?.({ block: 'nearest', inline: 'nearest' }))
    }
    brought.set(results, height)
  }
  // With the room made there is nothing to scroll to: the rows go back to their place.
  if (table.scrollTop && under.value) void nextTick(() => (table.scrollTop = 0))
}

/** The focus goes to the cell it was last in, as after what took it away. */
function refocus(): void {
  const held = tabbable.value
  if (held) void focusOn(held)
}
/** The focus goes to a row's number, as when its form is closed. */
const focusRow = (key: number): Promise<void> => focusOn({ key, col: 0 })
/** To a row's cell of a field, or to its number where the field has no column. */
const focusCell = (key: number, field?: string): Promise<void> =>
  focusOn({ key, col: columns.value.findIndex(column => column.field.name === field) + 1 })
/** To a row's first column that holds nothing, where a new one is filled in. */
function focusEmpty(key: number): Promise<void> {
  const row = rowsShown.value.find(one => one.key === key)
  const at = columns.value.findIndex(column => !row?.values.get(column.field.name))
  return focusOn({ key, col: at < 0 ? 0 : at + 1 })
}
/** To a row in the column the person was in. */
const focusKept = (key: number): Promise<void> => focusOn({ key, col: active.value?.col ?? 0 })
defineExpose({ refocus, focusRow, focusCell, focusEmpty, focusKept })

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
    aria-multiselectable="true"
    :aria-describedby="`${uid}-keys`"
    :style="{ '--ml-number': `${numberWidth}rem`, '--ml-ids': `${idsWidth}rem` }"
    @keydown="keydown"
    @keydown.escape.capture="escaped"
  >
    <span :id="`${uid}-keys`" class="ml-hidden">{{ msg('tick-keys') }} {{ msg('row-keys') }}</span>
    <div ref="head" class="ml-head" role="rowgroup" tabindex="-1" @scroll="follow">
      <div
        class="ml-row"
        role="row"
        aria-rowindex="1"
        :style="{ gridTemplateColumns: template, width: total }"
      >
        <div class="ml-cell ml-cell--number" role="columnheader" aria-colindex="1">
          <TickBox
            :checked="allTicked(keysShown)"
            :some="someTicked(keysShown)"
            :label="msg('tick-shown')"
            @tick="tickKeys(keysShown)"
          />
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
      @paste.capture="pasted"
    >
      <div :style="{ width: total }" role="presentation">
        <template v-for="{ item, line, above } in mounted" :key="item.id">
          <div v-if="above" :style="{ height: `${above}px` }" role="presentation" />
          <div
            v-if="!item.row"
            class="ml-heading"
            role="row"
            :data-table="item.table"
            :aria-rowindex="line"
            :style="{ height: `${item.height}px` }"
          >
            <div role="gridcell" :aria-colspan="columns.length + 1">
              <TickBox
                :checked="allTicked(keysOfTable.get(item.table))"
                :some="someTicked(keysOfTable.get(item.table))"
                :label="msg('tick-section', item.heading)"
                skipped
                @tick="tickKeys(keysOfTable.get(item.table))"
              />
              <span :lang="config.lang">{{ item.heading }}</span>
              <CdxButton
                class="ml-add"
                weight="quiet"
                :disabled="readonly"
                :title="rowActions!.closed()"
                :aria-label="msg('row-add-to', item.heading)"
                :tabindex="keysOfTable.has(item.table) ? -1 : 0"
                @click="rowActions!.addAtEnd(item.table)"
              >
                <CdxIcon :icon="cdxIconAdd" size="x-small" />
                {{ msg('row-add') }}
              </CdxButton>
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
            :readonly="readonly"
            :monument="monumentOf(item.row.values, config)"
            :current="current === item.row.key"
            :ticked="ticked.has(item.row.key)"
            :unfinished="drafts.has(item.row.key)"
            @tick="clicked"
            @told="emit('told', $event)"
            :ask="ask"
            :ask-sign="askSign"
            @activate="activate"
            @edit="edit"
            @commit="commit"
            @done="done"
            @open="emit('open', $event)"
            @show-all="showAll"
            @mend="(key: number, span?: Span) => emit('mend', key, span)"
            @rewrite="(key: number, text: string) => emit('rewrite', key, text, () => emit('draft', key))"
            @draft="(key: number, draft?: Draft) => emit('draft', key, draft)"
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
  /* The rows below show where the two are scrolled to. */
  scrollbar-width: none;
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

/* Room for the menu of a row on a page of few rows. */
.ml-body:has(.ml-rowmenu [aria-expanded='true']) {
  min-height: 24rem;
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

.ml-grid .ml-row--current .ml-cell:not(.ml-cell--noted) {
  background-color: var(--background-color-progressive-subtle, #e8eeff);
}

.ml-grid .ml-row--current .ml-cell--number {
  box-shadow: inset 4px 0 0 var(--color-progressive, #36c);
}

.ml-grid .ml-cell--number {
  position: sticky;
  left: 0;
  z-index: 2;
  color: var(--color-subtle, #54595d);
  text-align: end;
  cursor: pointer;
}

/* A disabled button keeps its clicks from the cell, and the caret would go: let them through. */
.ml-grid .ml-cell__input button:disabled {
  pointer-events: none;
}

/* A row's menu stands between its box and its number, out of the flow too. In sight where the
   pointer or the focus is, and always on a screen with none. */
.ml-grid .ml-cell--number .ml-rowmenu {
  position: absolute;
  top: 0.5rem;
  inset-inline-start: 1.75rem;
  z-index: 1;
}

@media (hover: hover) {
  .ml-grid .ml-row:not(:hover, :focus-within, .ml-row--removed)
    .ml-rowmenu:not(:has([aria-expanded='true'])) {
    opacity: 0;
  }
}

/* A removed row has no box: its button to bring it back takes that place, its tags stand below. */
.ml-grid .ml-row--removed .ml-cell--number .ml-rowmenu {
  inset-inline-start: 0.25rem;
}

.ml-grid .ml-row--removed .ml-cell--number .ml-cell__content {
  padding-top: 2rem;
}

/* The open menu lies over the rows below, whose own numbers would else cover it. */
.ml-grid .ml-cell--number:has([aria-expanded='true']) {
  z-index: 5;
}

.ml-grid .ml-row--removed .ml-cell__value {
  color: var(--color-subtle, #54595d);
  text-decoration: line-through;
}

.ml-grid .ml-add {
  margin-inline-start: 0.75rem;
}

/* The box is out of the flow, so that no row is higher for it. */
.ml-grid .ml-cell--number .ml-tick {
  position: absolute;
  top: 0.5rem;
  inset-inline-start: 0.25rem;
  z-index: 1;
}

.ml-grid .ml-head .ml-cell--number {
  padding-inline: 0.25rem;
}

.ml-grid .ml-head .ml-cell--number .ml-tick {
  top: 0.25rem;
}

.ml-grid .ml-row--ticked .ml-cell--number {
  background-color: var(--background-color-progressive-subtle, #e8eeff);
}

.ml-grid .ml-cell--digits {
  text-align: end;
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
.ml-grid .ml-cell--digits .ml-cell__value,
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
  box-shadow: 0 2px 6px var(--box-shadow-color-alpha-base, rgba(0, 0, 0, 0.06));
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
.ml-grid .ml-cell--photo .ml-cell__input,
.ml-grid .ml-cell--place .ml-cell__input,
.ml-grid .ml-cell--reference .ml-cell__input {
  width: max(calc(100% - 0.5rem), 14rem);
  max-width: calc(100cqw - var(--ml-number) - var(--ml-ids) - 0.5rem);
}

.ml-grid--narrow .ml-cell__input {
  max-width: calc(100cqw - var(--ml-ids) - 0.5rem);
}

/* A photo's input with its search lies over the rows below, as a menu does. */
.ml-grid .ml-cell__input:has(.ml-photo__search) {
  top: 0;
  inset-inline-start: 0;
  box-sizing: border-box;
  width: max(100%, 15rem);
  max-width: calc(100cqw - var(--ml-number) - var(--ml-ids));
  padding: 0.25rem;
  box-shadow: 0 2px 6px var(--box-shadow-color-alpha-base, rgba(0, 0, 0, 0.06));
}

.ml-grid .ml-cell__input:has(.ml-found) {
  width: max(100%, 24rem);
}

.ml-grid--narrow .ml-cell__input:has(.ml-photo__search) {
  max-width: calc(100cqw - var(--ml-ids));
}

/* In a corner of the empty cell, out of the flow, so that the row is no higher for it. */
.ml-grid .ml-cell__find {
  position: absolute;
  top: 0.125rem;
  inset-inline-end: 0.125rem;
  opacity: 0;
}

.ml-grid .ml-row:hover .ml-cell__find,
.ml-grid .ml-row:focus-within .ml-cell__find {
  opacity: 1;
}

/* A screen that is touched has nothing to hover with. */
@media (hover: none) {
  .ml-grid .ml-cell__find {
    opacity: 1;
  }
}

.ml-grid .ml-cell__content .ml-thumb {
  float: left;
  margin: -0.125rem 0.375rem 0 0;
}

.ml-grid .ml-cell__content .ml-note {
  clear: left;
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
  display: flex;
  align-items: center;
  gap: 0.5rem;
  padding: 0 0.5rem 0 0.25rem;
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

/* Out of the flow it stands where it would have, which under the last value is a pixel past the
   table, and the table scrolls for that pixel. */
.ml-grid .ml-cell .ml-hidden {
  top: 0;
}
</style>
