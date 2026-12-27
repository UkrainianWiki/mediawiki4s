<script setup lang="ts">
/**
 * The rows on a phone: each a short entry with its number, id, name, settlement, photo and what is
 * wrong with it, and a button that opens its form. As in the table, only those near the window are
 * mounted.
 */
import { CdxButton, CdxIcon } from '@wikimedia/codex'
import { cdxIconAdd, cdxIconNext } from '@wikimedia/codex-icons'
import {
  computed,
  inject,
  nextTick,
  onBeforeUnmount,
  onMounted,
  shallowRef,
  useId,
  useTemplateRef,
  watch
} from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import { useMessages } from '../i18n/messages.ts'
import { unlinked } from '../parts.ts'
import type { RowView } from '../state/useList.ts'
import type { Action } from './actions.ts'
import { columnsOf, monumentOf } from '../fields.ts'
import { useEditor } from './context.ts'
import type { Draft } from './drafts.ts'
import { belowOf } from './layout.ts'
import { plain } from '../links.ts'
import { noteKeys, type Note, type RowNotes } from './notes.ts'
import { noteIcon } from './noteIcon.ts'
import QuickFix from './QuickFix.vue'
import { rowsKey } from './rowMenu.ts'
import RowMenu from './RowMenu.vue'
import { smallSize, valueSize, wrappedLines } from './text.ts'
import Thumb from './Thumb.vue'
import TickBox from './TickBox.vue'
import { useInView } from './virtual.ts'

const props = defineProps<{
  /** The rows that the search leaves. */
  rows: RowView[]
  filtering: boolean
  tables: { heading: string }[]
  notes: ReadonlyMap<number, RowNotes>
  /** What is wrong with a broken row, in words. */
  faults: (row: RowView) => string
  numberOf: (key: number) => number
  config: ListConfig
  language: string
  label: string
  /** The ways to mend what is told of a row, at a field or of the row as a whole. */
  ask: (key: number, field?: string) => Action[]
  /** The wikitext being written, by the key of its row. */
  drafts: ReadonlyMap<number, Draft>
  /** The keys of the ticked rows. */
  ticked: ReadonlySet<number>
}>()
const emit = defineEmits<{
  open: [key: number]
  tick: [key: number, range: boolean, shown: number[]]
  tickAll: [keys: number[], on: boolean]
}>()

const msg = useMessages()
const uid = useId()
const rowActions = inject(rowsKey)
const { files } = useEditor()

const columns = computed(() => columnsOf(props.config, props.language, true))
const nameField = computed(
  () => columns.value.find(column => !column.id && column.field.kind === 'text')?.field.name
)
const fieldsOf = (kind: string): string[] =>
  props.config.fields.filter(field => field.kind === kind).map(field => field.name)
const placeField = computed(() => fieldsOf('place')[0])
const photoField = computed(() => fieldsOf('photo')[0])

const body = useTemplateRef<HTMLElement>('body')

/** The size of the text, and the width of the list in it: both change what an entry takes. */
const rem = shallowRef(16)
const width = shallowRef(0)
function measure(): void {
  rem.value = parseFloat(getComputedStyle(document.documentElement).fontSize) || 16
  width.value = (body.value?.clientWidth || window.innerWidth) / rem.value
}
measure()
let observed: ResizeObserver | undefined
onMounted(() => {
  measure()
  window.addEventListener('resize', measure)
  if (typeof ResizeObserver !== 'undefined') {
    observed = new ResizeObserver(measure)
    observed.observe(body.value!)
  }
})
onBeforeUnmount(() => {
  window.removeEventListener('resize', measure)
  observed?.disconnect()
})

/** The room for a line of an entry in rem: the list without the entry's padding and its box. */
const room = computed(() => Math.max(1, width.value - 4.25))

const live = computed(() => props.rows.filter(row => !row.removed))
const keysShown = computed(() => live.value.map(row => row.key))
const keysOf = (table: number): number[] =>
  live.value.filter(row => row.table === table).map(row => row.key)
const allTicked = (keys: readonly number[]): boolean =>
  keys.length > 0 && keys.every(key => props.ticked.has(key))
const someTicked = (keys: readonly number[]): boolean => keys.some(key => props.ticked.has(key))
const tickKeys = (keys: number[]): void => emit('tickAll', keys, !allTicked(keys))
/** Bold letters are wider than the plain ones that widths are reckoned for. */
const bold = 1.08

const shortOf = (row: RowView) => {
  const value = (name?: string): string => (name ? (row.values.get(name) ?? '') : '')
  const wrong: Note[] = row.problem
    ? [{ text: props.faults(row), stops: false }]
    : belowOf(props.notes.get(row.key), columns.value, (label, text) =>
        msg('row-word', label, text)
      )
  const name = plain(value(nameField.value), props.config.filePrefixes).split('\n')[0]!
  return {
    id: monumentOf(row.values, props.config),
    name,
    place: plain(value(placeField.value)),
    photo: value(photoField.value),
    unfinished: props.drafts.has(row.key),
    wrong,
    keys: noteKeys(wrong)
  }
}

/** The height of an entry in rem, with every line that its texts wrap into at this width. */
function heightOf(entry: ReturnType<typeof shortOf>, number: number): number {
  // The number, the id and the tags, with the gaps between them.
  const tags = [msg('changed'), ...(entry.unfinished ? [msg('row-unfinished')] : [])].join(' ')
  const head = wrappedLines(`${number} ${entry.id} ${tags}`, room.value - 1, valueSize)
  const picture = entry.photo ? 2 : 0
  const beside = Math.max(1, room.value - picture) / bold
  const name = Math.min(2, wrappedLines(entry.name, beside, valueSize))
  const main = Math.max(entry.photo ? 1.5 : 0, (name + (entry.place ? 1 : 0)) * 1.25)
  // Each warning stands beside its icon.
  const wrong = entry.wrong.reduce(
    (sum, note) => sum + wrappedLines(note.text, Math.max(1, room.value - 1), smallSize),
    0
  )
  return 0.75 + head * 1.25 + main + wrong
}

type Item =
  | { id: string; table: number; heading: string; row?: undefined; height: number }
  | {
      id: number
      row: RowView
      entry: ReturnType<typeof shortOf>
      height: number
      heading?: undefined
    }

const items = computed<Item[]>(() =>
  props.tables.flatMap(({ heading }, table): Item[] => {
    const rows = props.rows.filter(row => row.table === table)
    if (props.filtering && rows.length === 0) return []
    const title = unlinked(heading) || msg('table', table + 1)
    return [
      {
        id: `table ${table}`,
        table,
        heading: title,
        height: Math.round(
          Math.max(2.25, 1 + 1.25 * wrappedLines(title, (width.value - 2.75) / bold, valueSize)) *
            rem.value
        )
      },
      ...rows.map(row => {
        const entry = shortOf(row)
        const height = Math.round(heightOf(entry, props.numberOf(row.key)) * rem.value)
        return { id: row.key, row, entry, height }
      })
    ]
  })
)

const { offsets, start, end } = useInView(body, () => items.value.map(item => item.height))

/** The row whose button had the focus last, which stays mounted. */
const active = shallowRef<number>()

const mounted = computed(() => {
  const near = items.value.slice(start.value, end.value).map((_, i) => start.value + i)
  const held = items.value.findIndex(item => item.row?.key === active.value)
  const all = held >= 0 && !near.includes(held) ? [...near, held].sort((a, b) => a - b) : near
  let done = 0
  return all.map(at => {
    const above = offsets.value[at]! - offsets.value[done]!
    done = at + 1
    return { item: items.value[at]!, at, above }
  })
})
const below = computed(() => {
  const last = mounted.value.at(-1)
  return offsets.value.at(-1)! - offsets.value[last ? last.at + 1 : 0]!
})

watch(
  () =>
    JSON.stringify(mounted.value.flatMap(({ item }) => (item.row ? [item.entry.photo] : []))),
  names => files.want('table', JSON.parse(names)),
  { immediate: true }
)

/** The menu key opens the menu of the entry that has the focus, which Tab passes by. */
function openMenu(event: KeyboardEvent): void {
  if (event.key !== 'ContextMenu' && !(event.key === 'F10' && event.shiftKey)) return
  const entry = event.currentTarget as HTMLElement
  const button = entry.querySelector<HTMLElement>('.ml-rowmenu button')
  event.preventDefault()
  button?.focus()
  button?.click()
}

/** The focus goes to a row's button, as when its form is closed. */
async function focusRow(key: number): Promise<void> {
  active.value = key
  await nextTick()
  const entry = body.value?.querySelector<HTMLElement>(`[data-key="${key}"]`)
  // A removed row is not opened: the focus goes to the button that restores it.
  const button =
    entry?.querySelector<HTMLElement>('.ml-short__open') ??
    entry?.querySelector<HTMLElement>('.ml-rowmenu button')
  button?.focus({ preventScroll: true })
  button?.scrollIntoView?.({ block: 'nearest' })
}
/** The focus goes back into the list, as after what took it away. */
function refocus(): void {
  const key = active.value ?? props.rows[0]?.key
  if (key !== undefined) void focusRow(key)
}
defineExpose({ focusRow, refocus })
</script>

<template>
  <div v-if="rows.length" class="ml-short__all">
    <TickBox
      :checked="allTicked(keysShown)"
      :some="someTicked(keysShown)"
      :label="msg('tick-shown')"
      @tick="tickKeys(keysShown)"
    />
    <span aria-hidden="true">{{ msg('tick-shown') }}</span>
  </div>
  <div ref="body" class="ml-short" role="list" :aria-label="label">
    <template v-for="{ item, above } in mounted" :key="item.id">
      <div v-if="above" :style="{ height: `${above}px` }" role="presentation" />
      <div
        v-if="!item.row"
        class="ml-short__heading"
        :data-table="item.table"
        :style="{ height: `${item.height}px` }"
        role="listitem"
      >
        <TickBox
          :checked="allTicked(keysOf(item.table))"
          :some="someTicked(keysOf(item.table))"
          :label="msg('tick-section', item.heading)"
          @tick="tickKeys(keysOf(item.table))"
        />
        <span :lang="config.lang">{{ item.heading }}</span>
        <CdxButton
          class="ml-add"
          weight="quiet"
          :disabled="!!rowActions!.closed()"
          :title="rowActions!.closed()"
          :aria-label="msg('row-add-to', item.heading)"
          @click="rowActions!.addAtEnd(item.table)"
        >
          <CdxIcon :icon="cdxIconAdd" size="small" />
        </CdxButton>
      </div>
      <div
        v-else
        class="ml-short__entry"
        :class="{ 'ml-short__entry--removed': item.row.removed }"
        role="listitem"
        :data-key="item.row.key"
        :style="{ height: `${item.height}px` }"
        @focusin="active = item.row.key"
        @keydown="openMenu"
      >
        <TickBox
          v-if="!item.row.removed"
          :checked="ticked.has(item.row.key)"
          :label="msg('tick-row', numberOf(item.row.key))"
          @tick="shift => emit('tick', item.row!.key, shift, keysShown)"
        />
        <div class="ml-short__head">
          <span v-if="item.row.removed" class="ml-short__tag">{{ msg('row-removed') }}</span>
          <span v-else class="ml-short__number">{{ numberOf(item.row.key) }}</span>
          <span class="ml-short__id" :lang="config.lang">{{ item.entry.id }}</span>
          <span v-if="item.row.added" class="ml-short__tag">{{ msg('row-new') }}</span>
          <span v-else-if="item.row.changed.size" class="ml-short__tag">{{ msg('changed') }}</span>
          <span v-if="item.entry.unfinished" class="ml-short__tag">{{ msg('row-unfinished') }}</span>
        </div>
        <div :id="`${uid}-${item.row.key}`" class="ml-short__main">
          <Thumb v-if="item.entry.photo" :name="item.entry.photo" />
          <div class="ml-short__text" :lang="config.lang">
            <div class="ml-short__name">{{ item.entry.name }}</div>
            <div v-if="item.entry.place" class="ml-short__place">{{ item.entry.place }}</div>
          </div>
        </div>
        <div :id="`${uid}-${item.row.key}-wrong`">
          <p
            v-for="(note, at) in item.entry.wrong"
            :key="item.entry.keys[at]"
            class="ml-short__wrong"
            :class="{ 'ml-short__wrong--stops': note.stops }"
          >
            <QuickFix
              v-if="note.fix"
              :ask="() => ask(item.row.key, note.field)"
              :of="note"
              :icon="noteIcon([note])"
              :manual="() => emit('open', item.row.key)"
            />
            <CdxIcon v-else :icon="noteIcon([note])" size="x-small" />
            <span>{{ note.text }}</span>
          </p>
        </div>
        <RowMenu
          :row="item.row.key"
          :number="numberOf(item.row.key)"
          :removed="item.row.removed"
          :skipped="!item.row.removed"
        />
        <!-- Laid over the whole entry: a tap anywhere opens the row, by one button. -->
        <button
          v-if="!item.row.removed"
          type="button"
          class="ml-short__open"
          :aria-label="msg('open-row', numberOf(item.row.key))"
          :aria-describedby="`${uid}-${item.row.key} ${uid}-${item.row.key}-wrong`"
          @click="emit('open', item.row.key)"
        >
          <CdxIcon :icon="cdxIconNext" size="small" />
        </button>
      </div>
    </template>
    <div v-if="below" :style="{ height: `${below}px` }" role="presentation" />
  </div>
</template>

<style>
.ml-short {
  overflow-anchor: none;
  font-size: 0.875rem;
  line-height: 1.25rem;
}

.ml-short__heading {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  box-sizing: border-box;
  padding: 0 0.5rem;
  border-bottom: 1px solid var(--border-color-base, #a2a9b1);
  background-color: var(--background-color-interactive-subtle, #f8f9fa);
  font-weight: 700;
}

.ml-short__all {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  padding: 0.25rem 0.5rem;
  font-size: 0.875rem;
}

.ml-short__entry--removed .ml-short__text,
.ml-short__entry--removed .ml-short__id {
  color: var(--color-subtle, #54595d);
  text-decoration: line-through;
}

/* Under the box, above the button that is laid over the entry. */
.ml-short__entry > .ml-rowmenu {
  position: absolute;
  bottom: 0.25rem;
  inset-inline-start: 0.5rem;
  z-index: 2;
}

/* The entry is no higher than what it says: its open menu reaches out of it. */
.ml-short__entry:has([aria-expanded='true']) {
  z-index: 3;
  overflow: visible;
}

.ml-short__heading .ml-add {
  margin-inline-start: auto;
}

/* The box of an entry stands above the button that is laid over the whole of it. */
.ml-short__entry > .ml-tick {
  position: absolute;
  top: 0.25rem;
  inset-inline-start: 0;
  z-index: 2;
  padding: 0 0.5rem 0.75rem;
}

.ml-short__entry {
  position: relative;
  display: flex;
  flex-direction: column;
  box-sizing: border-box;
  padding: 0.25rem 2rem 0.25rem 2.25rem;
  overflow: hidden;
  border-bottom: 1px solid var(--border-color-muted, #dadde3);
}

.ml-short__head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  column-gap: 0.5rem;
  overflow-wrap: anywhere;
  flex: none;
}

.ml-short__number {
  color: var(--color-subtle, #54595d);
}

.ml-short__id {
  font-variant-numeric: tabular-nums;
}

.ml-short__tag {
  color: var(--color-subtle, #54595d);
  font-size: 0.75rem;
}

.ml-short .ml-short__open {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: flex-end;
  padding: 0 0.5rem;
  border: 0;
  color: var(--color-subtle, #54595d);
  background: transparent;
  cursor: pointer;
}

.ml-short .ml-short__open:focus-visible {
  outline: 2px solid var(--color-progressive, #36c);
  outline-offset: -2px;
}

.ml-short__main {
  display: flex;
  gap: 0.5rem;
  min-width: 0;
}

.ml-short__text {
  min-width: 0;
}

.ml-short__name {
  display: -webkit-box;
  overflow: hidden;
  font-weight: 700;
  overflow-wrap: anywhere;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.ml-short__place {
  overflow: hidden;
  color: var(--color-subtle, #54595d);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ml-short__wrong {
  display: flex;
  gap: 0.25rem;
  margin: 0;
  font-size: 0.75rem;
  line-height: 1rem;
  overflow-wrap: anywhere;
}

/* The sign that opens a menu is above the button that is laid over the entry. */
.ml-short__wrong .ml-quickfix {
  position: relative;
  z-index: 1;
}

.ml-short__entry:has(.ml-quickfix [aria-expanded='true']) {
  z-index: 3;
  overflow: visible;
}

.ml-short__wrong .cdx-icon {
  color: var(--color-warning, #886425);
}

.ml-short__wrong--stops .cdx-icon {
  color: var(--color-error, #bf3c2c);
}
</style>
