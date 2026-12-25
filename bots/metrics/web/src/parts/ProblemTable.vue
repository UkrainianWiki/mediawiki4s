<script setup lang="ts">
import { CdxButton, CdxIcon } from '@wikimedia/codex'
import { cdxIconError } from '@wikimedia/codex-icons'
import { computed, ref, useId } from 'vue'

import type { DocumentView, ProblemView, TableRow } from '../api/types'
import { msg } from '../i18n/messages'

/** The problems of one file, at their rows of its table where there is one. */
const props = defineProps<{
  file: string
  problems: ProblemView[]
  table?: DocumentView
  /** The folder of the report, for a file that is in it. */
  folder?: string
}>()

/** A list of accounts is to be shown, by the name that the file gives it. */
const emit = defineEmits<{ names: [file: string] }>()

/** A problem of a row, at the column `at` of the table on the page, whose first is the line. */
interface AtCell {
  id: string
  line: string
  at: number
  message: string
}

const id = useId()
const whole = ref(false)

const isNames = computed(() => props.problems.some((problem) => problem.role === 'names'))

const lines = computed(() => new Set(props.table?.rows.map((row) => String(row.line))))

/** Those that no row of the table can show. */
const above = computed(() =>
  props.problems.filter((problem) => problem.line === null || !lines.value.has(String(problem.line)))
)

/** Those of rows, from the left. */
const inRows = computed(() => {
  const columns = props.table?.columns ?? []
  return props.problems
    .map((problem, index): AtCell => ({
      id: `${id}-${index}`,
      line: String(problem.line),
      // The whole row, told at its line, when the column is not named or not there.
      at: problem.column === null ? 0 : columns.indexOf(problem.column) + 1,
      message: problem.message
    }))
    .sort((one, other) => one.at - other.at)
})

const faulty = computed(() => (props.table?.rows ?? []).filter((row) => problemsOf(row).length))
const rows = computed(() => (whole.value ? (props.table?.rows ?? []) : faulty.value))
const hasMore = computed(() => (props.table?.rows.length ?? 0) > faulty.value.length)

function problemsOf(row: TableRow): AtCell[] {
  return inRows.value.filter((problem) => problem.line === String(row.line))
}

function describedBy(row: TableRow, at: number): string | undefined {
  const ids = problemsOf(row).filter((problem) => problem.at === at)
  return ids.map((problem) => problem.id).join(' ') || undefined
}

/**
 * The cells of a message's row: it begins below its cell and goes on to the right, or, in the right
 * half of the table, ends there, so that it has room.
 */
function spans(at: number): { before: number; message: number; after: number; atEnd: boolean } {
  const all = (props.table?.columns.length ?? 0) + 1
  const atEnd = at * 2 >= all
  return atEnd
    ? { before: 0, message: at + 1, after: all - at - 1, atEnd }
    : { before: at, message: all - at, after: 0, atEnd }
}

/** Whether the cell of the register names a list of accounts. */
function namesAccounts(row: TableRow, column: number): boolean {
  if (props.table?.role !== 'register' || props.table.columns[column] !== 'value') return false
  const source = row.cells[props.table.columns.indexOf('source')]
  return source?.trim() === 'accounts' && row.cells[column]?.trim() !== ''
}

function where(problem: ProblemView): string | undefined {
  const { line, column } = problem
  if (line !== null && column !== null) return msg('at-line-and-column', line, column)
  if (line !== null) return msg('at-line', line)
  return column === null ? undefined : msg('at-column', column)
}
</script>

<template>
  <section class="problems">
    <h3 :id="`${id}-name`" class="problems__name">
      {{ msg('problems-in-file', problems.length, file) }}
    </h3>
    <p v-if="folder">{{ msg('file-in-folder', folder) }}</p>
    <ul v-if="above.length" class="problems__above" :aria-labelledby="`${id}-name`">
      <li v-for="(problem, index) in above" :key="index" class="problems__message">
        <cdx-icon :icon="cdxIconError" size="small" class="problems__icon" />
        <span>
          <template v-if="where(problem)">{{ where(problem) }}{{ ' ' }}</template>
          <span lang="en">{{ problem.message }}</span>
        </span>
      </li>
    </ul>
    <cdx-button v-if="isNames" @click="emit('names', file)">{{ msg('show-names') }}</cdx-button>
    <template v-if="table && faulty.length">
      <!-- It can be scrolled by keyboard, as the whole page is never as wide as the table. -->
      <div class="cdx-table problems__box" role="region" tabindex="0" :aria-labelledby="`${id}-name`">
        <table class="cdx-table__table">
          <thead>
            <tr>
              <th scope="col">{{ msg('line') }}</th>
              <th v-for="(column, index) in table.columns" :key="index" scope="col">
                {{ column }}
              </th>
            </tr>
          </thead>
          <tbody>
            <template v-for="row in rows" :key="row.line">
              <tr>
                <th
                  scope="row"
                  :class="{ 'problems__cell--wrong': describedBy(row, 0) }"
                  :aria-describedby="describedBy(row, 0)"
                >
                  {{ row.line }}
                </th>
                <td
                  v-for="(cell, index) in row.cells"
                  :key="index"
                  :class="{ 'problems__cell--wrong': describedBy(row, index + 1) }"
                  :aria-describedby="describedBy(row, index + 1)"
                >
                  <cdx-button
                    v-if="namesAccounts(row, index)"
                    size="small"
                    :aria-label="msg('show-names-of', cell.trim())"
                    @click="emit('names', cell.trim())"
                  >
                    {{ cell }}
                  </cdx-button>
                  <template v-else>{{ cell }}</template>
                </td>
              </tr>
              <tr v-for="problem in problemsOf(row)" :key="problem.id" class="problems__below">
                <td v-if="spans(problem.at).before" :colspan="spans(problem.at).before" />
                <td :colspan="spans(problem.at).message">
                  <span
                    class="problems__message"
                    :class="{ 'problems__message--end': spans(problem.at).atEnd }"
                  >
                    <cdx-icon :icon="cdxIconError" size="small" class="problems__icon" />
                    <span :id="problem.id" lang="en">{{ problem.message }}</span>
                  </span>
                </td>
                <td v-if="spans(problem.at).after" :colspan="spans(problem.at).after" />
              </tr>
            </template>
          </tbody>
        </table>
      </div>
      <cdx-button v-if="hasMore" @click="whole = !whole">
        {{ msg(whole ? 'show-problems-only' : 'show-whole-table') }}
      </cdx-button>
    </template>
  </section>
</template>

<style scoped>
.problems {
  margin: 1.5rem 0;
}

.problems__name {
  margin: 0 0 0.5rem;
  font-size: var(--font-size-medium, 1rem);
  overflow-wrap: anywhere;
}

.problems__above {
  margin: 0 0 0.5rem;
  padding: 0;
  list-style: none;
}

.problems__box {
  margin-bottom: 0.5rem;
  overflow-x: auto;
}

.problems__box td {
  max-width: 20rem;
}

.problems__box .problems__below td {
  max-width: none;
  padding-top: 0;
  border-top: 0;
}

.problems__box .problems__cell--wrong {
  box-shadow: inset 0 -2px 0 0 var(--border-color-error, #f54739);
}

.problems__message {
  display: flex;
  gap: 0.375rem;
  color: var(--color-error, #bf3c2c);
}

.problems__message--end {
  justify-content: flex-end;
}

.problems__message .problems__icon {
  flex: none;
  color: inherit;
  /* The height of a line, so that it stands at the first one. */
  height: 1lh;
}
</style>
