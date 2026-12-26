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
import type { Column } from './columns.ts'
import ListCell, { type Ending } from './ListCell.vue'
import type { RowNotes } from './notes.ts'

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
  wikitext?: string
}>()
const emit = defineEmits<{
  activate: [key: number, col: number]
  edit: [key: number, col: number]
  commit: [key: number, field: string, value: string]
  done: [key: number, col: number, how: Ending]
  open: [key: number]
}>()

const msg = useMessages()

const stops = computed(() => props.notes?.row.some(note => note.stops) === true)
const words = computed(() => props.notes?.row.map(note => note.text).join(' '))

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
      'ml-row--broken': view.problem,
      'ml-row--editing': editing !== null
    }"
    role="row"
    :aria-rowindex="line"
    :data-key="view.key"
    :style="{ gridTemplateColumns: template, height: `${height}px` }"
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
        <span v-if="words" class="ml-note">
          <CdxIcon :icon="stops ? cdxIconError : cdxIconAlert" size="x-small" />
          <span>{{ words }}</span>
        </span>
      </div>
    </div>
    <div
      v-if="view.problem"
      class="ml-cell ml-broken"
      role="gridcell"
      aria-colindex="2"
      :aria-colspan="columns.length"
      data-col="1"
      :tabindex="active !== null && active > 0 ? 0 : -1"
      @focus="activate(1)"
    >
      <div class="ml-broken__inner">
        <p class="ml-note">
          <CdxIcon :icon="cdxIconAlert" size="x-small" />
          <span>{{ msg(`broken-${view.problem}`) }}</span>
        </p>
        <pre :aria-label="msg('broken-wikitext', number)" tabindex="-1">{{ wikitext }}</pre>
      </div>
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
        :active="active === at + 1"
        :editing="editing === at + 1"
        :language="language"
        @activate="activate"
        @edit="edit"
        @commit="commit"
        @done="done"
      />
    </template>
  </div>
</template>
