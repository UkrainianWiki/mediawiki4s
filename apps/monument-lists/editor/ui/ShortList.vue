<script setup lang="ts">
/**
 * The rows on a phone: each a short entry with its number, id, name, settlement, photo and what is
 * wrong with it, and a button that opens its form. As in the table, only those near the window are
 * mounted.
 */
import { CdxIcon } from '@wikimedia/codex'
import { cdxIconAlert, cdxIconError, cdxIconNext } from '@wikimedia/codex-icons'
import { computed, nextTick, shallowRef, useId, useTemplateRef, watch } from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import { useMessages } from '../i18n/messages.ts'
import { unlinked } from '../parts.ts'
import type { RowView } from '../state/useList.ts'
import { columnsOf } from './columns.ts'
import { useEditor } from './context.ts'
import { belowOf } from './layout.ts'
import { plain } from './links.ts'
import type { RowNotes } from './notes.ts'
import { linesIn, textWidth, valueSize } from './text.ts'
import Thumb from './Thumb.vue'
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
}>()
const emit = defineEmits<{ open: [key: number] }>()

const msg = useMessages()
const uid = useId()
const { files } = useEditor()

const columns = computed(() => columnsOf(props.config, props.language, true))
const nameField = computed(
  () => columns.value.find(column => !column.id && column.field.kind === 'text')?.field.name
)
const fieldsOf = (kind: string): string[] =>
  props.config.fields.filter(field => field.kind === kind).map(field => field.name)
const placeField = computed(() => fieldsOf('place')[0])
const photoField = computed(() => fieldsOf('photo')[0])

const rem = parseFloat(getComputedStyle(document.documentElement).fontSize) || 16

const body = useTemplateRef<HTMLElement>('body')

/** The room for a line of text in rem: the screen without the picture and the margins. */
const room = shallowRef(window.innerWidth / rem - 5)

const shortOf = (row: RowView) => {
  const value = (name?: string): string => (name ? (row.values.get(name) ?? '') : '')
  const wrong = row.problem
    ? [{ text: props.faults(row), stops: false }]
    : belowOf(props.notes.get(row.key), columns.value, (label, text) =>
        msg('row-word', label, text)
      )
  const name = plain(value(nameField.value), props.config.filePrefixes).split('\n')[0]!
  return {
    id: props.config.idFields.map(value).filter(part => part !== '').join('-'),
    name,
    place: plain(value(placeField.value)),
    photo: value(photoField.value),
    wrong
  }
}

/** The height of an entry in rem, reckoned as the table reckons its rows. */
function heightOf(entry: ReturnType<typeof shortOf>): number {
  const name = textWidth(entry.name, valueSize) > room.value ? 2 : 1
  const wrong = entry.wrong.reduce((sum, note) => sum + linesIn(note.text, room.value, 3), 0)
  return 2.25 + name * 1.25 + (entry.place ? 1.25 : 0) + wrong
}

type Item =
  | { id: string; heading: string; row?: undefined; height: number }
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
    return [
      {
        id: `table ${table}`,
        heading: unlinked(heading) || msg('table', table + 1),
        height: Math.round(2.25 * rem)
      },
      ...rows.map(row => {
        const entry = shortOf(row)
        return { id: row.key, row, entry, height: Math.round(heightOf(entry) * rem) }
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

/** The focus goes to a row's button, as when its form is closed. */
async function focusRow(key: number): Promise<void> {
  active.value = key
  await nextTick()
  const button = body.value?.querySelector<HTMLElement>(`[data-key="${key}"] .ml-short__open`)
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
  <div ref="body" class="ml-short" role="list" :aria-label="label">
    <template v-for="{ item, above } in mounted" :key="item.id">
      <div v-if="above" :style="{ height: `${above}px` }" role="presentation" />
      <div
        v-if="!item.row"
        class="ml-short__heading"
        :style="{ height: `${item.height}px` }"
        role="listitem"
      >
        <span :lang="config.lang">{{ item.heading }}</span>
      </div>
      <div
        v-else
        class="ml-short__entry"
        role="listitem"
        :data-key="item.row.key"
        :style="{ height: `${item.height}px` }"
        @focusin="active = item.row.key"
      >
        <div class="ml-short__head">
          <span class="ml-short__number">{{ numberOf(item.row.key) }}</span>
          <span class="ml-short__id" :lang="config.lang">{{ item.entry.id }}</span>
          <span v-if="item.row.added" class="ml-short__tag">{{ msg('row-new') }}</span>
          <span v-else-if="item.row.changed.size" class="ml-short__tag">{{ msg('changed') }}</span>
        </div>
        <div :id="`${uid}-${item.row.key}`" class="ml-short__main">
          <Thumb v-if="item.entry.photo" :name="item.entry.photo" />
          <div class="ml-short__text" :lang="config.lang">
            <div class="ml-short__name">{{ item.entry.name }}</div>
            <div v-if="item.entry.place" class="ml-short__place">{{ item.entry.place }}</div>
          </div>
        </div>
        <p
          v-for="(note, at) in item.entry.wrong"
          :key="at"
          class="ml-short__wrong"
          :class="{ 'ml-short__wrong--stops': note.stops }"
        >
          <CdxIcon :icon="note.stops ? cdxIconError : cdxIconAlert" size="x-small" />
          <span>{{ note.text }}</span>
        </p>
        <!-- Laid over the whole entry: a tap anywhere opens the row, by one button. -->
        <button
          type="button"
          class="ml-short__open"
          :aria-label="msg('open-row', numberOf(item.row.key))"
          :aria-describedby="`${uid}-${item.row.key}`"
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
  box-sizing: border-box;
  padding: 0 0.5rem;
  border-bottom: 1px solid var(--border-color-base, #a2a9b1);
  background-color: var(--background-color-interactive-subtle, #f8f9fa);
  font-weight: 700;
}

.ml-short__entry {
  position: relative;
  display: flex;
  flex-direction: column;
  box-sizing: border-box;
  padding: 0.25rem 2rem 0.25rem 0.5rem;
  overflow: hidden;
  border-bottom: 1px solid var(--border-color-muted, #dadde3);
}

.ml-short__head {
  display: flex;
  align-items: center;
  gap: 0.5rem;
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

.ml-short__wrong .cdx-icon {
  color: var(--color-warning, #886425);
}

.ml-short__wrong--stops .cdx-icon {
  color: var(--color-error, #bf3c2c);
}
</style>
