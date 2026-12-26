<script setup lang="ts">
/**
 * A row of a monument. It is given only what is its own, so that it is drawn again only when that
 * changes. A row with broken markup shows its wikitext and has no inputs.
 */
import { CdxIcon } from '@wikimedia/codex'
import { cdxIconAlert, cdxIconError } from '@wikimedia/codex-icons'
import { computed } from 'vue'

import { useMessages } from '../i18n/messages.ts'
import type { RowView } from '../state/useList.ts'
import BrokenRow from './BrokenRow.vue'
import type { Column } from './columns.ts'
import { belowOf, type RowLayout } from './layout.ts'
import ListCell, { type Ending } from './ListCell.vue'
import type { RowNotes } from './notes.ts'
import NoteText from './NoteText.vue'
import type { Fix, Sign } from './standin.ts'

const props = defineProps<{
  view: RowView
  /** Its place among the rows of the page, from 1. */
  number: number
  /** Its line in the grid, from 1, the header being the first. */
  line: number
  columns: Column[]
  template: string
  height: number
  notes?: RowNotes
  /** The column of the cell that Tab reaches, when it is in this row. */
  active: number | null
  editing: number | null
  language: string
  /** The language of the wiki's text. */
  lang: string
  layout: RowLayout
  broken?: {
    wikitext: string
    offset: number
    signs: Sign[]
    known: string
    whole: boolean
    most: number
  }
  narrow: boolean
  /** Whether its form is open. */
  current?: boolean
}>()
const emit = defineEmits<{
  activate: [key: number, col: number]
  edit: [key: number, col: number]
  commit: [key: number, field: string, value: string]
  done: [key: number, col: number, how: Ending]
  open: [key: number]
  showAll: [key: number]
  fix: [key: number, sign: Sign, fix?: Fix]
  go: [key: number]
  told: [text: string]
}>()

const msg = useMessages()

const stops = computed(() => props.notes?.row.some(note => note.stops) === true)
const words = computed(() => props.notes?.row.map(note => note.text).join(' '))
const below = computed(() =>
  props.narrow
    ? belowOf(props.notes, props.columns, (label, text) => msg('row-word', label, text))
    : []
)

const activate = (col: number): void => emit('activate', props.view.key, col)
const edit = (col: number): void => emit('edit', props.view.key, col)
const commit = (field: string, value: string): void => emit('commit', props.view.key, field, value)
const done = (col: number, how: Ending): void => emit('done', props.view.key, col, how)
</script>

<template>
  <div
    class="ml-row"
    :class="{
      'ml-row--added': view.added,
      'ml-row--current': current,
      'ml-row--broken': view.problem,
      'ml-row--editing': editing !== null
    }"
    role="row"
    :aria-rowindex="line"
    :data-key="view.key"
    :style="{
      gridTemplateColumns: template,
      gridTemplateRows: layout.below
        ? `calc(100% - ${layout.below}rem) ${layout.below}rem`
        : undefined,
      height: `${height}px`
    }"
  >
    <div
      class="ml-cell ml-cell--number"
      :class="{ 'ml-cell--stops': stops }"
      role="rowheader"
      aria-colindex="1"
      data-col="0"
      :tabindex="active === 0 ? 0 : -1"
      @focus="activate(0)"
      @click="emit('open', view.key)"
    >
      <div class="ml-cell__content">
        <span class="ml-cell__value">{{ number }}</span>
        <span v-if="view.added" class="ml-tag">{{ msg('row-new') }}</span>
        <span v-else-if="view.moved" class="ml-tag">{{ msg('row-moved') }}</span>
        <template v-if="words">
          <span v-if="narrow" class="ml-cell__value">
            <CdxIcon :icon="stops ? cdxIconError : cdxIconAlert" size="x-small" />
            <span class="ml-hidden">{{ words }}</span>
          </span>
          <span v-else class="ml-note" :style="{ '--ml-lines': layout.words }">
            <CdxIcon :icon="stops ? cdxIconError : cdxIconAlert" size="x-small" />
            <span>
              <NoteText
                v-for="(note, at) in notes!.row"
                :key="at"
                :note="note"
                :tabbable="active === 0"
                @go="emit('go', $event)"
              />
            </span>
          </span>
        </template>
      </div>
    </div>
    <div
      v-if="view.problem && broken"
      class="ml-cell ml-broken"
      role="gridcell"
      aria-colindex="2"
      :aria-colspan="columns.length"
      data-col="1"
      :tabindex="active !== null && active > 0 ? 0 : -1"
      @focusin="activate(1)"
    >
      <BrokenRow
        v-bind="broken"
        :lang="lang"
        :ui-lang="language"
        :label="msg('broken-wikitext', number)"
        :tabbable="active !== null && active > 0"
        @show-all="emit('showAll', view.key)"
        @fix="(sign, fix) => emit('fix', view.key, sign, fix)"
      />
    </div>
    <template v-else>
      <ListCell
        v-for="(column, at) in columns"
        :key="column.field.name"
        :column="column"
        :index="at + 1"
        :value="view.values.get(column.field.name) ?? ''"
        :changed="!view.added && view.changed.has(column.field.name)"
        :notes="notes?.cells[column.field.name]"
        :lines="layout.values[at]!"
        :note-lines="layout.notes[at]!"
        :narrow="narrow"
        :active="active === at + 1"
        :editing="editing === at + 1"
        :language="language"
        :lang="lang"
        @activate="activate"
        @edit="edit"
        @commit="commit"
        @done="done"
        @told="emit('told', $event)"
        @go="emit('go', $event)"
      />
    </template>
    <div v-if="below.length" class="ml-below" data-below role="gridcell">
      <p
        v-for="(note, at) in below"
        :key="at"
        class="ml-note"
        :class="{ 'ml-note--stops': note.stops }"
      >
        <CdxIcon :icon="note.stops ? cdxIconError : cdxIconAlert" size="x-small" />
        <span><NoteText :note="note" :tabbable="active !== null" @go="emit('go', $event)" /></span>
      </p>
    </div>
  </div>
</template>
